package com.ahxin.nuntia.core.scheduler

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ahxin.nuntia.core.audio.NotificationHelper
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.database.CronTaskDao
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.ReminderLogResult
import com.ahxin.nuntia.core.database.TodoRepository
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 模式 C 强提醒通知栏操作广播接收器（防僵尸常驻通知与跨进程重启 Snooze 保底）。
 *
 * @description 替代 Android 8+ 后台易被拦截静默失效的 PendingIntent.getService()：收到通知栏「关闭提醒」或「稍后提醒」点击后，第一时间清理 NOTIF_ID_FULLSCREEN_ALERT (1002) 防止常驻通知卡死；服务存活时直接热分发，服务曾异常退出时在 goAsync() 内完成状态重置或 Snooze 重排。
 * @author Ahxin
 * @date 2026-12-22
 */
class ReminderActionReceiver : BroadcastReceiver(), KoinComponent {

    companion object {
        const val ACTION_NOTIFICATION_DISMISS = "com.ahxin.nuntia.action.NOTIFICATION_DISMISS"
        const val ACTION_NOTIFICATION_SNOOZE = "com.ahxin.nuntia.action.NOTIFICATION_SNOOZE"
        const val ACTION_TODO_COMPLETE = "com.ahxin.nuntia.action.TODO_COMPLETE"
        const val EXTRA_NOTIF_TAG = "extra_notif_tag"
        const val EXTRA_NOTIF_ID = "extra_notif_id"
    }

    private val notificationHelper: NotificationHelper by inject()
    private val taskDao: CronTaskDao by inject()
    private val todoRepository: TodoRepository by inject()
    private val alarmScheduler: AlarmScheduler by inject()
    private val logRepository: LogRepository by inject()
    private val clock: NuntiaClock by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == ACTION_TODO_COMPLETE) {
            val todoId = intent.getLongExtra(ReminderForegroundService.EXTRA_TODO_ID, -1L).takeIf { it > 0L }
            val notifTag = intent.getStringExtra(EXTRA_NOTIF_TAG)
            val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (notifId > 0) {
                runCatching { nm?.cancel(notifTag, notifId) }
            }
            if (todoId != null) {
                notificationHelper.cancelTodoNotifications(todoId)
            }

            // 若当前前台服务正响铃该条待办，优先热调用服务停铃并级联完成
            if (todoId != null && ReminderForegroundService.dispatchCompleteTodoIfAlive(todoId)) {
                return
            }

            // 若为已播报结束滞留在通知栏的横幅或进程曾重启，异步执行一键完成该待办及全部子任务
            if (todoId != null) {
                notificationHelper.cancelFullscreenAlertNotification()
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        runCatching { todoRepository.completeTodoAndAllSubtasks(todoId) }
                    } finally {
                        pending.finish()
                    }
                }
            }
            return
        }

        if (action != ACTION_NOTIFICATION_DISMISS && action != ACTION_NOTIFICATION_SNOOZE) return

        val taskId = intent.getLongExtra(ReminderForegroundService.EXTRA_TASK_ID, -1L).takeIf { it > 0L }

        // 第一时间撤除常驻强提醒通知，确保即便进程曾异常重启也绝不残留无法划掉的僵尸通知
        notificationHelper.cancelFullscreenAlertNotification()

        when (action) {
            ACTION_NOTIFICATION_DISMISS -> {
                if (ReminderForegroundService.dispatchDismissIfAlive()) return
                if (taskId != null) {
                    val pending = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            val now = clock.nowMillis()
                            runCatching { taskDao.updateSnoozeState(taskId, null, 0, now) }
                            runCatching { alarmScheduler.rescheduleIfStaleOrUnregistered(syncDaemonNotification = false) }
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
            ACTION_NOTIFICATION_SNOOZE -> {
                if (ReminderForegroundService.dispatchSnoozeIfAlive()) return
                if (taskId != null) {
                    val pending = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            handleColdSnoozeRecovery(taskId)
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
        }
    }

    private suspend fun handleColdSnoozeRecovery(taskId: Long) {
        val now = clock.nowMillis()
        val task = runCatching { taskDao.getById(taskId) }.getOrNull() ?: return
        val decision = SnoozePolicy.evaluateSnooze(
            nowMillis = now,
            snoozeDurationMs = task.snoozeDurationMs,
            currentSnoozeCount = task.snoozeCount,
            maxSnoozeCount = task.maxSnoozeCount,
            nextNormalTriggerAt = task.nextTriggerAt
        )
        if (!decision.blockedByLimit) {
            runCatching {
                taskDao.updateSnoozeState(
                    id = task.id,
                    snoozedUntil = decision.snoozedUntilMillis,
                    snoozeCount = decision.nextSnoozeCount,
                    updatedAt = now
                )
            }
            runCatching {
                alarmScheduler.rescheduleNext(syncDaemonNotification = false, forceReregister = true)
            }
            val note = if (decision.absorbedByNormalSchedule) {
                "进程重建后稍后提醒 (${decision.nextSnoozeCount}/${task.maxSnoozeCount})，因 60s 内已有正常周期已自动合并"
            } else {
                "进程重建后稍后提醒 ${task.snoozeDurationMs / 60_000L} 分钟 (${decision.nextSnoozeCount}/${task.maxSnoozeCount})"
            }
            runCatching {
                logRepository.recordLog(
                    taskId = task.id,
                    taskTitle = task.title,
                    scheduledAt = now,
                    triggeredAt = now,
                    result = ReminderLogResult.SNOOZED,
                    detailNote = note,
                    dispatchPath = TriggerEnvSnapshot.DISPATCH_COLD,
                    actualAlarmApi = AlarmScheduler.lastRegisteredAlarmApi,
                    deliveryApi = TriggerEnvSnapshot.DELIVERY_FULLSCREEN_INTENT
                )
            }
        } else {
            runCatching { taskDao.updateSnoozeState(task.id, null, 0, now) }
            runCatching { alarmScheduler.rescheduleIfStaleOrUnregistered(syncDaemonNotification = false) }
        }
    }
}
