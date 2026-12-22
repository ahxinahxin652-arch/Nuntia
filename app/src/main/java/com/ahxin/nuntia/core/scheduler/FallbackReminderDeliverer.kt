package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.audio.CallStateDetector
import com.ahxin.nuntia.core.audio.NotificationHelper
import com.ahxin.nuntia.core.audio.VibratorCompat
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.cron.CronTriggerCalculator
import com.ahxin.nuntia.core.cron.ScheduleWindowPolicy
import com.ahxin.nuntia.core.database.CallConflictPolicy
import com.ahxin.nuntia.core.database.CronTaskDao
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.ReminderLogResult
import com.ahxin.nuntia.core.database.VibrationPattern
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot

/**
 * 前台服务不可用时的应急保底触达与续链执行器。
 *
 * @description 统一收口 AlarmReceiver 冷启动 startForegroundService() 被拦截、或 ReminderForegroundService 首次绑定 startForeground() 被系统拒绝时的保底逻辑：先推进到期周期防死循环，再联动通话避让触发震动与独立有声保底横幅，并强制重挂后续 4 槽闹钟防断链。
 * @author Ahxin
 * @date 2026-12-22
 */
class FallbackReminderDeliverer(
    private val taskDao: CronTaskDao,
    private val prefsRepo: UserPreferencesRepository,
    private val logRepository: LogRepository,
    private val notificationHelper: NotificationHelper,
    private val vibratorCompat: VibratorCompat,
    private val callStateDetector: CallStateDetector,
    private val alarmScheduler: AlarmScheduler,
    private val clock: NuntiaClock
) {
    companion object {
        private const val DUE_TOLERANCE_MS = 1_500L
    }

    suspend fun deliverWhenFgsUnavailable(
        scheduledAt: Long,
        testTaskId: Long?,
        alarmApi: String?,
        alarmSlotIndex: Int?,
        reasonSummary: String
    ) {
        val now = clock.nowMillis()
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
                    detailNote = "系统限制前台服务（$reasonSummary），测试触发已降级为有声震动保底横幅提醒",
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
        val policy = prefs?.toScheduleWindowPolicy(now) ?: ScheduleWindowPolicy()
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
                        detailNote = "后台服务受限（$reasonSummary）且延迟超过 ${thresholdMins} 分钟（+${delaySec}s），按不超发策略跳过并已续订下一周期",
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
                        detailNote = "后台服务受限（$reasonSummary）且当前处于通话/语音会议中，按设置静默跳过",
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
                        detailNote = "后台服务受限（$reasonSummary）且通话/会议中，已降级为轻震 + 静音横幅并续订后续闹钟",
                        dispatchPath = TriggerEnvSnapshot.DISPATCH_FGS_BLOCKED,
                        actualAlarmApi = alarmApi ?: effectiveApi,
                        wakingAlarmAt = scheduledAt,
                        deliveryApi = TriggerEnvSnapshot.DELIVERY_CALL_VIBRATE_BANNER,
                        alarmSlotIndex = alarmSlotIndex
                    )
                }
            } else {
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
                        detailNote = "系统限制前台服务（$reasonSummary），已自动降级为有声震动保底横幅提醒并续订后续闹钟",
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
                    detailNote = "系统限制前台服务（$reasonSummary），已立即触发多槽续链",
                    dispatchPath = TriggerEnvSnapshot.DISPATCH_FGS_BLOCKED,
                    actualAlarmApi = alarmApi ?: effectiveApi,
                    wakingAlarmAt = scheduledAt,
                    deliveryApi = TriggerEnvSnapshot.DELIVERY_FGS_BLOCKED,
                    alarmSlotIndex = alarmSlotIndex
                )
            }
        }

        runCatching { alarmScheduler.rescheduleNext(syncDaemonNotification = false, forceReregister = true) }
    }
}
