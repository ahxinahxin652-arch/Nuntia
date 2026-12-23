package com.ahxin.nuntia.core.scheduler

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.cron.CronTriggerCalculator
import com.ahxin.nuntia.core.database.CronTaskDao
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.ReminderLogResult
import com.ahxin.nuntia.core.database.ReminderSourceType
import com.ahxin.nuntia.core.database.TodoDao
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 系统异常恢复广播接收器（抗重启、抗改时区、抗应用覆盖更新）。
 *
 * @description 监听开机完成、修改时间/时区、应用覆盖安装及精确闹钟授权恢复广播，基于当前时间重算未来触发点并重新注册闹钟（绝不补发历史错过提醒），若开启常驻守护则同步拉起守护通知。
 * @author Ahxin
 * @date 2026-11-24
 */
class SystemBootReceiver : BroadcastReceiver(), KoinComponent {

    private val taskDao: CronTaskDao by inject()
    private val todoDao: TodoDao by inject()
    private val logRepository: LogRepository by inject()
    private val prefsRepo: UserPreferencesRepository by inject()
    private val alarmScheduler: AlarmScheduler by inject()
    private val clock: NuntiaClock by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val validActions = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
        if (action !in validActions) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = clock.nowMillis()
                val zone = clock.currentZoneId()
                val policy = prefsRepo.getSnapshot().toScheduleWindowPolicy(now)
                val tasks = taskDao.getEnabledTasks()
                val pendingTodos = todoDao.getPendingReminderTodos()

                val exactGranted = alarmScheduler.canScheduleExactAlarms()
                val effectiveApi = TriggerExpiryPolicy.resolveEffectiveAlarmApi(
                    actualAlarmApi = AlarmScheduler.lastRegisteredAlarmApi,
                    exactAlarmGranted = exactGranted
                )
                val expiryThresholdMs = TriggerExpiryPolicy.thresholdFor(
                    actualAlarmApi = AlarmScheduler.lastRegisteredAlarmApi,
                    exactAlarmGranted = exactGranted
                )
                for (task in tasks) {
                    val audits = ScheduleSelfHealPolicy.buildPendingMissedAudits(
                        task = task,
                        nowMillis = now,
                        zoneId = zone,
                        policy = policy,
                        expiryThresholdMs = expiryThresholdMs,
                        sourcePrefix = "系统事件恢复 ($action) 时发现"
                    )
                    for (audit in audits) {
                        logRepository.recordLog(
                            taskId = audit.taskId,
                            taskTitle = audit.taskTitle,
                            scheduledAt = audit.scheduledAt,
                            triggeredAt = now,
                            result = ReminderLogResult.MISSED,
                            detailNote = audit.detailNote,
                            dispatchPath = TriggerEnvSnapshot.DISPATCH_SYSTEM_RECOVERY,
                            actualAlarmApi = AlarmScheduler.lastRegisteredAlarmApi ?: effectiveApi,
                            deliveryApi = TriggerEnvSnapshot.DELIVERY_SYSTEM_RECOVERY
                        )
                    }
                    val recomputed = CronTriggerCalculator.computeNextTriggerMillis(
                        cronExpr = task.cronExpr,
                        nowMillis = now,
                        zoneId = zone,
                        bypassDnd = task.bypassDnd,
                        skipNext = task.skipNext,
                        policy = policy
                    )
                    taskDao.updateScheduleState(task.id, recomputed, task.skipNext, now)
                    if (task.snoozedUntil != null && TriggerExpiryPolicy.isExpired(task.snoozedUntil, now, expiryThresholdMs)) {
                        taskDao.updateSnoozeState(task.id, null, 0, now)
                    }
                }
                for (todo in pendingTodos) {
                    val todoAudit = ScheduleSelfHealPolicy.buildPendingTodoMissedAudit(
                        todo = todo,
                        nowMillis = now,
                        zoneId = zone,
                        expiryThresholdMs = expiryThresholdMs,
                        sourcePrefix = "系统事件恢复 ($action) 时发现"
                    )
                    if (todoAudit != null) {
                        logRepository.recordLog(
                            taskId = null,
                            todoId = todo.id,
                            sourceType = ReminderSourceType.TODO_ITEM,
                            taskTitle = todoAudit.taskTitle,
                            scheduledAt = todoAudit.scheduledAt,
                            triggeredAt = now,
                            result = ReminderLogResult.MISSED,
                            detailNote = todoAudit.detailNote,
                            dispatchPath = TriggerEnvSnapshot.DISPATCH_SYSTEM_RECOVERY,
                            actualAlarmApi = AlarmScheduler.lastRegisteredAlarmApi ?: effectiveApi,
                            deliveryApi = TriggerEnvSnapshot.DELIVERY_SYSTEM_RECOVERY
                        )
                        todoDao.updateReminderFired(todo.id, true, now)
                    }
                }
                alarmScheduler.rescheduleNext(syncDaemonNotification = true, forceReregister = true)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
