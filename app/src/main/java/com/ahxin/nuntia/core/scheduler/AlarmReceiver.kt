package com.ahxin.nuntia.core.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.ReminderLogResult
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 系统 AlarmManager 准点唤醒广播接收器（支持进程内热分发与异常留痕）。
 *
 * @description 收到闹钟唤醒广播后，若常驻守护服务已在同进程存活则直接进程内热调用分发（彻底绕开后台重复拉起 FGS 限制）；若为冷启动则调用 startForegroundService，并在极端拦截失败时写入诊断日志便于排查。
 * @author Ahxin
 * @date 2026-11-24
 */
class AlarmReceiver : BroadcastReceiver(), KoinComponent {

    companion object {
        const val ACTION_ALARM_TRIGGERED = "com.ahxin.nuntia.action.ALARM_TRIGGERED"
        const val EXTRA_SCHEDULED_AT = "extra_scheduled_at"
        const val EXTRA_TEST_TASK_ID = "extra_test_task_id"
        const val EXTRA_ALARM_API = "extra_alarm_api"
    }

    private val logRepository: LogRepository by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALARM_TRIGGERED) return
        val scheduledAt = intent.getLongExtra(EXTRA_SCHEDULED_AT, System.currentTimeMillis())
        val testTaskId = intent.getLongExtra(EXTRA_TEST_TASK_ID, -1L).takeIf { it > 0L }
        val alarmApi = intent.getStringExtra(EXTRA_ALARM_API)

        // 优先进程内热分发：常驻守护存活时零冷启动延迟、零后台启动 FGS 异常
        if (ReminderForegroundService.dispatchAlarmIfAlive(scheduledAt, testTaskId, alarmApi)) {
            return
        }

        val serviceIntent = Intent(context, ReminderForegroundService::class.java).apply {
            action = ReminderForegroundService.ACTION_TRIGGER_DUE
            putExtra(ReminderForegroundService.EXTRA_SCHEDULED_AT, scheduledAt)
            putExtra(ReminderForegroundService.EXTRA_DISPATCH_PATH, TriggerEnvSnapshot.DISPATCH_COLD)
            if (alarmApi != null) {
                putExtra(ReminderForegroundService.EXTRA_ALARM_API, alarmApi)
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
                    logRepository.recordLog(
                        taskId = testTaskId,
                        taskTitle = "后台唤醒受限",
                        scheduledAt = scheduledAt,
                        triggeredAt = System.currentTimeMillis(),
                        result = ReminderLogResult.FAILED,
                        detailNote = "系统拦截后台启动前台服务：${err.javaClass.simpleName}",
                        dispatchPath = TriggerEnvSnapshot.DISPATCH_FGS_BLOCKED,
                        actualAlarmApi = alarmApi,
                        wakingAlarmAt = scheduledAt,
                        deliveryApi = TriggerEnvSnapshot.DELIVERY_FGS_BLOCKED
                    )
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
