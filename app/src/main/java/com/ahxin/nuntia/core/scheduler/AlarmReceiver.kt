package com.ahxin.nuntia.core.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.ahxin.nuntia.core.audio.CallStateDetector
import com.ahxin.nuntia.core.audio.NotificationHelper
import com.ahxin.nuntia.core.audio.VibratorCompat
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.cron.CronTriggerCalculator
import com.ahxin.nuntia.core.database.CallConflictPolicy
import com.ahxin.nuntia.core.database.CronTaskDao
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.ReminderLogResult
import com.ahxin.nuntia.core.database.VibrationPattern
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 系统 AlarmManager 准点唤醒广播接收器（支持进程内热分发、多槽位透传与 FGS 被拦截通知保底续链）。
 *
 * @description 收到闹钟唤醒广播后，若常驻守护服务已在同进程存活则直接进程内热调用分发；若冷启动调用 startForegroundService 被系统拦截，则在 goAsync() 10 秒窗口内先推进到期周期、直接发送高优保底横幅通知（不受 FGS 限制），并立即重挂 4 槽闹钟防断链。
 * @author Ahxin
 * @date 2026-11-24
 */
class AlarmReceiver : BroadcastReceiver(), KoinComponent {

    companion object {
        const val ACTION_ALARM_TRIGGERED = "com.ahxin.nuntia.action.ALARM_TRIGGERED"
        const val EXTRA_SCHEDULED_AT = "extra_scheduled_at"
        const val EXTRA_TEST_TASK_ID = "extra_test_task_id"
        const val EXTRA_ALARM_API = "extra_alarm_api"
        const val EXTRA_ALARM_SLOT_INDEX = "extra_alarm_slot_index"
        private const val DUE_TOLERANCE_MS = 1_500L
    }

    private val taskDao: CronTaskDao by inject()
    private val prefsRepo: UserPreferencesRepository by inject()
    private val logRepository: LogRepository by inject()
    private val notificationHelper: NotificationHelper by inject()
    private val vibratorCompat: VibratorCompat by inject()
    private val callStateDetector: CallStateDetector by inject()
    private val alarmScheduler: AlarmScheduler by inject()
    private val clock: NuntiaClock by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALARM_TRIGGERED) return
        val scheduledAt = intent.getLongExtra(EXTRA_SCHEDULED_AT, System.currentTimeMillis())
        val testTaskId = intent.getLongExtra(EXTRA_TEST_TASK_ID, -1L).takeIf { it > 0L }
        val alarmApi = intent.getStringExtra(EXTRA_ALARM_API)
        val alarmSlotIndex = intent.getIntExtra(EXTRA_ALARM_SLOT_INDEX, -1).takeIf { it >= 0 }

        // 系统 AlarmManager 已消费本次槽位 PendingIntent，立即失效内存差量缓存防止后续重排误跳过
        if (testTaskId == null) {
            alarmScheduler.onAlarmSlotConsumed()
        }

        // 优先进程内热分发：常驻守护存活时零冷启动延迟、零后台启动 FGS 异常
        if (ReminderForegroundService.dispatchAlarmIfAlive(scheduledAt, testTaskId, alarmApi, alarmSlotIndex)) {
            return
        }

        val serviceIntent = Intent(context, ReminderForegroundService::class.java).apply {
            action = ReminderForegroundService.ACTION_TRIGGER_DUE
            putExtra(ReminderForegroundService.EXTRA_SCHEDULED_AT, scheduledAt)
            putExtra(ReminderForegroundService.EXTRA_DISPATCH_PATH, TriggerEnvSnapshot.DISPATCH_COLD)
            if (alarmApi != null) {
                putExtra(ReminderForegroundService.EXTRA_ALARM_API, alarmApi)
            }
            if (alarmSlotIndex != null) {
                putExtra(ReminderForegroundService.EXTRA_ALARM_SLOT_INDEX, alarmSlotIndex)
            }
            if (testTaskId != null) {
                putExtra(ReminderForegroundService.EXTRA_TEST_TASK_ID, testTaskId)
            }
        }
        val startResult = runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
        }
        startResult.onFailure { err ->
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    handleFgsBlockedFallback(
                        scheduledAt = scheduledAt,
                        testTaskId = testTaskId,
                        alarmApi = alarmApi,
                        alarmSlotIndex = alarmSlotIndex,
                        err = err
                    )
                } finally {
                    pending.finish()
                }
            }
        }
    }

    private suspend fun handleFgsBlockedFallback(
        scheduledAt: Long,
        testTaskId: Long?,
        alarmApi: String?,
        alarmSlotIndex: Int?,
        err: Throwable
    ) {
        val now = clock.nowMillis()
        val errName = err.javaClass.simpleName
        val exactGranted = alarmScheduler.canScheduleExactAlarms()
        val effectiveApi = TriggerExpiryPolicy.resolveEffectiveAlarmApi(alarmApi, exactGranted)
        val expiryThresholdMs = TriggerExpiryPolicy.thresholdFor(alarmApi, exactGranted)
        val thresholdMins = TriggerExpiryPolicy.thresholdMinutes(expiryThresholdMs)

        if (testTaskId != null) {
            val testTask = runCatching { taskDao.getById(testTaskId) }.getOrNull()
            if (testTask != null) {
                if (testTask.vibrateEnabled) {
                    runCatching { vibratorCompat.vibrateOnce(testTask.vibrationPattern) }
                }
                runCatching {
                    notificationHelper.postFallbackAlertBanner(
                        taskId = testTask.id,
                        title = testTask.title,
                        content = testTask.content.ifBlank { "测试提醒（后台服务受限已降级有声横幅）" }
                    )
                }
            }
            runCatching {
                logRepository.recordLog(
                    taskId = testTaskId,
                    taskTitle = testTask?.title ?: "后台唤醒受限",
                    scheduledAt = scheduledAt,
                    triggeredAt = now,
                    result = ReminderLogResult.FAILED,
                    detailNote = "系统拦截后台启动前台服务（$errName），测试触发已降级为有声震动保底横幅提醒",
                    dispatchPath = TriggerEnvSnapshot.DISPATCH_FGS_BLOCKED,
                    actualAlarmApi = alarmApi ?: effectiveApi,
                    wakingAlarmAt = scheduledAt,
                    deliveryApi = TriggerEnvSnapshot.DELIVERY_FGS_BLOCKED_BANNER,
                    alarmSlotIndex = alarmSlotIndex
                )
            }
            return
        }

        val prefs = runCatching { prefsRepo.getSnapshot() }.getOrNull()
        val policy = prefs?.toScheduleWindowPolicy(now) ?: com.ahxin.nuntia.core.cron.ScheduleWindowPolicy()
        val callPolicy = prefs?.callConflictPolicy ?: CallConflictPolicy.VIBRATE_ONLY
        val inCall = runCatching { callStateDetector.isInCallOrCommunication() }.getOrDefault(false)
        val zone = clock.currentZoneId()
        val enabledTasks = runCatching { taskDao.getEnabledTasks() }.getOrDefault(emptyList())

        var handledAnyDue = false
        for (task in enabledTasks) {
            val isSnoozeDue = task.snoozedUntil != null && task.snoozedUntil <= now + DUE_TOLERANCE_MS
            val isNormalDue = task.nextTriggerAt != null && task.nextTriggerAt <= now + DUE_TOLERANCE_MS
            if (!isSnoozeDue && !isNormalDue) continue
            handledAnyDue = true

            val taskScheduled = if (isSnoozeDue) task.snoozedUntil!! else task.nextTriggerAt!!

            // 先推进到期周期，防止紧接着的 rescheduleNext() 把过去时间戳重新挂入造成死循环
            if (isSnoozeDue) {
                runCatching { taskDao.updateSnoozeState(task.id, null, task.snoozeCount, now) }
            }
            if (isNormalDue) {
                val nextTrigger = CronTriggerCalculator.computeNextTriggerMillis(
                    cronExpr = task.cronExpr,
                    nowMillis = now,
                    zoneId = zone,
                    bypassDnd = task.bypassDnd,
                    skipNext = false,
                    policy = policy,
                    scheduledAtMillis = task.nextTriggerAt
                )
                runCatching { taskDao.updateScheduleState(task.id, nextTrigger, false, now) }
            }

            if (TriggerExpiryPolicy.isExpired(taskScheduled, now, expiryThresholdMs)) {
                val delaySec = ((now - taskScheduled) / 1000L).coerceAtLeast(0L)
                runCatching {
                    logRepository.recordLog(
                        taskId = task.id,
                        taskTitle = task.title,
                        scheduledAt = taskScheduled,
                        triggeredAt = now,
                        result = ReminderLogResult.MISSED,
                        detailNote = "后台服务受限（$errName）且延迟超过 ${thresholdMins} 分钟（+${delaySec}s），按不超发策略跳过并已续订下一周期",
                        dispatchPath = TriggerEnvSnapshot.DISPATCH_FGS_BLOCKED,
                        actualAlarmApi = alarmApi ?: effectiveApi,
                        wakingAlarmAt = scheduledAt,
                        deliveryApi = TriggerEnvSnapshot.deliveryApiForExpiredThreshold(expiryThresholdMs),
                        alarmSlotIndex = alarmSlotIndex
                    )
                }
            } else if (inCall && callPolicy == CallConflictPolicy.SKIP) {
                runCatching {
                    logRepository.recordLog(
                        taskId = task.id,
                        taskTitle = task.title,
                        scheduledAt = taskScheduled,
                        triggeredAt = now,
                        result = ReminderLogResult.SKIPPED,
                        detailNote = "后台服务受限（$errName）且当前处于通话/语音会议中，按设置静默跳过",
                        dispatchPath = TriggerEnvSnapshot.DISPATCH_FGS_BLOCKED,
                        actualAlarmApi = alarmApi ?: effectiveApi,
                        wakingAlarmAt = scheduledAt,
                        deliveryApi = TriggerEnvSnapshot.DELIVERY_SKIPPED_IN_CALL,
                        alarmSlotIndex = alarmSlotIndex
                    )
                }
            } else if (inCall) {
                runCatching { vibratorCompat.vibrateOnce(VibrationPattern.SHORT) }
                runCatching {
                    notificationHelper.postReminderBanner(
                        taskId = task.id,
                        title = task.title,
                        content = "通话中降级轻震：${task.content}"
                    )
                }
                runCatching {
                    logRepository.recordLog(
                        taskId = task.id,
                        taskTitle = task.title,
                        scheduledAt = taskScheduled,
                        triggeredAt = now,
                        result = ReminderLogResult.DEGRADED,
                        detailNote = "后台服务受限（$errName）且通话/会议中，已降级为轻震 + 静音横幅并续订后续闹钟",
                        dispatchPath = TriggerEnvSnapshot.DISPATCH_FGS_BLOCKED,
                        actualAlarmApi = alarmApi ?: effectiveApi,
                        wakingAlarmAt = scheduledAt,
                        deliveryApi = TriggerEnvSnapshot.DELIVERY_CALL_VIBRATE_BANNER,
                        alarmSlotIndex = alarmSlotIndex
                    )
                }
            } else {
                // BroadcastReceiver 直接触发任务震动并发送带提示音的独立保底渠道横幅，防止静音零震动导致漏感知
                if (task.vibrateEnabled) {
                    runCatching { vibratorCompat.vibrateOnce(task.vibrationPattern) }
                }
                runCatching {
                    notificationHelper.postFallbackAlertBanner(
                        taskId = task.id,
                        title = task.title,
                        content = task.content
                    )
                }
                runCatching {
                    logRepository.recordLog(
                        taskId = task.id,
                        taskTitle = task.title,
                        scheduledAt = taskScheduled,
                        triggeredAt = now,
                        result = ReminderLogResult.DEGRADED,
                        detailNote = "系统拦截后台启动前台服务（$errName），已自动降级为有声震动保底横幅提醒并续订后续闹钟",
                        dispatchPath = TriggerEnvSnapshot.DISPATCH_FGS_BLOCKED,
                        actualAlarmApi = alarmApi ?: effectiveApi,
                        wakingAlarmAt = scheduledAt,
                        deliveryApi = TriggerEnvSnapshot.DELIVERY_FGS_BLOCKED_BANNER,
                        alarmSlotIndex = alarmSlotIndex
                    )
                }
            }
        }

        if (!handledAnyDue) {
            runCatching {
                logRepository.recordLog(
                    taskId = null,
                    taskTitle = "后台唤醒受限",
                    scheduledAt = scheduledAt,
                    triggeredAt = now,
                    result = ReminderLogResult.FAILED,
                    detailNote = "系统拦截后台启动前台服务（$errName），已立即触发多槽续链",
                    dispatchPath = TriggerEnvSnapshot.DISPATCH_FGS_BLOCKED,
                    actualAlarmApi = alarmApi ?: effectiveApi,
                    wakingAlarmAt = scheduledAt,
                    deliveryApi = TriggerEnvSnapshot.DELIVERY_FGS_BLOCKED,
                    alarmSlotIndex = alarmSlotIndex
                )
            }
        }

        // 在广播 10 秒窗口内立即强制重挂下一轮 4 槽闹钟，杜绝单次拦截导致全链死亡
        runCatching { alarmScheduler.rescheduleNext(syncDaemonNotification = false, forceReregister = true) }
    }
}
