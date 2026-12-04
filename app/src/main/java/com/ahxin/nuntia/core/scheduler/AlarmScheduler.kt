package com.ahxin.nuntia.core.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.ahxin.nuntia.MainActivity
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.cron.CronTriggerCalculator
import com.ahxin.nuntia.core.database.CronTaskDao
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.ReminderLogResult
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot

/**
 * 全局单一最近闹钟调度器（Single-Next-Alarm Dispatcher）。
 *
 * @description 全局统一强制采用最高优先级 AlarmManager.setAlarmClock() 硬件 RTC 唤醒穿透 Doze 与国产 ROM 后台冻结（仅在用户撤回精确闹钟权限时自动降级 setAndAllowWhileIdle()）；始终只维护全局最早 1 个触发点，彻底消除队头阻塞，重算时自动巡检过期超 5 分钟任务并写入 MISSED 日志不超发，重算完毕后优先通过进程内热刷新同步常驻守护通知摘要。
 * @author Ahxin
 * @date 2026-11-24
 */
class AlarmScheduler(
    private val context: Context,
    private val taskDao: CronTaskDao,
    private val prefsRepo: UserPreferencesRepository,
    private val clock: NuntiaClock,
    private val logRepository: LogRepository
) : AlarmRescheduler {

    companion object {
        const val REQUEST_CODE_NEXT_ALARM = 9001
        const val REQUEST_CODE_TEST_ALARM = 9002
        const val BATCH_WINDOW_MS = 1_000L

        /**
         * 最近一次成功向 AlarmManager 注册主闹钟时实际调用的系统 API 名称（用于导出体检头与巡检日志对照）。
         */
        @Volatile
        var lastRegisteredAlarmApi: String? = null
            internal set
    }

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    override suspend fun rescheduleNext() {
        rescheduleNext(syncDaemonNotification = true)
    }

    suspend fun rescheduleNext(syncDaemonNotification: Boolean) {
        val now = clock.nowMillis()
        val prefs = prefsRepo.getSnapshot()
        val policy = prefs.toScheduleWindowPolicy(now)
        val zone = clock.currentZoneId()

        val enabledTasks = taskDao.getEnabledTasks()
        if (enabledTasks.isEmpty()) {
            cancelPendingAlarm(REQUEST_CODE_NEXT_ALARM)
            if (syncDaemonNotification && prefs.keepAliveServiceEnabled) {
                syncDaemonSafely()
            }
            return
        }

        val candidates = mutableListOf<Long>()
        for (task in enabledTasks) {
            var nextNormal = task.nextTriggerAt
            if (nextNormal == null || nextNormal <= now) {
                if (nextNormal != null && TriggerExpiryPolicy.isExpired(nextNormal, now)) {
                    val delaySec = ((now - nextNormal) / 1000L).coerceAtLeast(0L)
                    logRepository.recordLog(
                        taskId = task.id,
                        taskTitle = task.title,
                        scheduledAt = nextNormal,
                        triggeredAt = now,
                        result = ReminderLogResult.MISSED,
                        detailNote = "排程重算巡检发现已过期超过 5 分钟（+${delaySec}s），按不超发策略跳过补发",
                        dispatchPath = TriggerEnvSnapshot.DISPATCH_RESCHEDULE_AUDIT,
                        actualAlarmApi = lastRegisteredAlarmApi ?: TriggerEnvSnapshot.API_NONE,
                        deliveryApi = TriggerEnvSnapshot.DELIVERY_RESCHEDULE_AUDIT
                    )
                }
                nextNormal = CronTriggerCalculator.computeNextTriggerMillis(
                    cronExpr = task.cronExpr,
                    nowMillis = now,
                    zoneId = zone,
                    bypassDnd = task.bypassDnd,
                    skipNext = task.skipNext,
                    policy = policy
                )
                taskDao.updateScheduleState(task.id, nextNormal, task.skipNext, now)
            }

            val rawSnooze = task.snoozedUntil
            val snoozeAt = if (rawSnooze != null && rawSnooze <= now) {
                if (TriggerExpiryPolicy.isExpired(rawSnooze, now)) {
                    val delaySec = ((now - rawSnooze) / 1000L).coerceAtLeast(0L)
                    logRepository.recordLog(
                        taskId = task.id,
                        taskTitle = task.title,
                        scheduledAt = rawSnooze,
                        triggeredAt = now,
                        result = ReminderLogResult.MISSED,
                        detailNote = "排程重算巡检发现稍后提醒已过期超过 5 分钟（+${delaySec}s），按不超发策略跳过补发",
                        dispatchPath = TriggerEnvSnapshot.DISPATCH_RESCHEDULE_AUDIT,
                        actualAlarmApi = lastRegisteredAlarmApi ?: TriggerEnvSnapshot.API_NONE,
                        deliveryApi = TriggerEnvSnapshot.DELIVERY_RESCHEDULE_AUDIT
                    )
                    taskDao.updateSnoozeState(task.id, null, 0, now)
                }
                null
            } else {
                rawSnooze
            }
            val effective = listOfNotNull(nextNormal, snoozeAt).minOrNull() ?: continue
            candidates.add(effective)
        }

        if (candidates.isEmpty()) {
            cancelPendingAlarm(REQUEST_CODE_NEXT_ALARM)
            if (syncDaemonNotification && prefs.keepAliveServiceEnabled) {
                syncDaemonSafely()
            }
            return
        }

        val minTriggerAt = candidates.min()

        scheduleAt(
            triggerAtMillis = minTriggerAt,
            requestCode = REQUEST_CODE_NEXT_ALARM,
            testTaskId = null
        )

        if (syncDaemonNotification && prefs.keepAliveServiceEnabled) {
            syncDaemonSafely()
        }
    }

    private fun syncDaemonSafely() {
        if (!ReminderForegroundService.syncDaemonInProcess()) {
            ReminderForegroundService.syncDaemon(context)
        }
    }

    override fun scheduleTestTrigger(taskId: Long, delayMs: Long): Boolean {
        val triggerAt = clock.nowMillis() + delayMs.coerceAtLeast(1_000L)
        return scheduleAt(
            triggerAtMillis = triggerAt,
            requestCode = REQUEST_CODE_TEST_ALARM,
            testTaskId = taskId
        )
    }

    private fun scheduleAt(
        triggerAtMillis: Long,
        requestCode: Int,
        testTaskId: Long?
    ): Boolean {
        val exactGranted = canScheduleExactAlarms()
        val invokedApi = if (exactGranted) {
            TriggerEnvSnapshot.API_SET_ALARM_CLOCK
        } else {
            TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE
        }

        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_ALARM_TRIGGERED
            putExtra(AlarmReceiver.EXTRA_SCHEDULED_AT, triggerAtMillis)
            putExtra(AlarmReceiver.EXTRA_ALARM_API, invokedApi)
            if (testTaskId != null) {
                putExtra(AlarmReceiver.EXTRA_TEST_TASK_ID, testTaskId)
            }
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (!exactGranted) {
            val ok = runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }.isSuccess
            if (ok && requestCode == REQUEST_CODE_NEXT_ALARM) {
                lastRegisteredAlarmApi = invokedApi
            }
            return false
        }

        return runCatching {
            val showIntent = PendingIntent.getActivity(
                context,
                requestCode + 100,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent),
                pi
            )
            if (requestCode == REQUEST_CODE_NEXT_ALARM) {
                lastRegisteredAlarmApi = invokedApi
            }
            true
        }.getOrDefault(false)
    }

    private fun cancelPendingAlarm(requestCode: Int) {
        if (requestCode == REQUEST_CODE_NEXT_ALARM) {
            lastRegisteredAlarmApi = null
        }
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_ALARM_TRIGGERED
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }
}
