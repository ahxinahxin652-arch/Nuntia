package com.ahxin.nuntia.core.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 系统 AlarmManager 准点唤醒广播接收器（支持进程内热分发、零空窗 WakeLock 接力与 FGS 被拦截有声保底续链）。
 *
 * @description 收到闹钟唤醒广播后，若常驻守护服务已在同进程存活则直接进程内热调用分发；冷启动时通过 AlarmWakeLockBridge 先持有 15s 交接唤醒锁消除异步拉起 FGS 的休眠空窗；若冷启动调用 startForegroundService 被系统拦截，则在 goAsync() 10 秒窗口内委托 FallbackReminderDeliverer 推进周期、触发有声震动保底横幅并强制重挂 4 槽闹钟。
 * @author Ahxin
 * @date 2026-11-24
 */
class AlarmReceiver : BroadcastReceiver(), KoinComponent {

    companion object {
        const val ACTION_ALARM_TRIGGERED = "com.ahxin.nuntia.action.ALARM_TRIGGERED"
        const val EXTRA_SCHEDULED_AT = "extra_scheduled_at"
        const val EXTRA_TEST_TASK_ID = "extra_test_task_id"
        const val EXTRA_TEST_TODO_ID = "extra_test_todo_id"
        const val EXTRA_ALARM_API = "extra_alarm_api"
        const val EXTRA_ALARM_SLOT_INDEX = "extra_alarm_slot_index"
    }

    private val alarmScheduler: AlarmScheduler by inject()
    private val fallbackDeliverer: FallbackReminderDeliverer by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALARM_TRIGGERED) return
        val scheduledAt = intent.getLongExtra(EXTRA_SCHEDULED_AT, System.currentTimeMillis())
        val testTaskId = intent.getLongExtra(EXTRA_TEST_TASK_ID, -1L).takeIf { it > 0L }
        val testTodoId = intent.getLongExtra(EXTRA_TEST_TODO_ID, -1L).takeIf { it > 0L }
        val alarmApi = intent.getStringExtra(EXTRA_ALARM_API)
        val alarmSlotIndex = intent.getIntExtra(EXTRA_ALARM_SLOT_INDEX, -1).takeIf { it >= 0 }

        // 系统 AlarmManager 已消费本次槽位 PendingIntent，立即失效内存差量缓存防止后续重排误跳过
        if (testTaskId == null && testTodoId == null) {
            alarmScheduler.onAlarmSlotConsumed()
        }

        // 优先进程内热分发：常驻守护存活时零冷启动延迟、零后台启动 FGS 异常
        if (ReminderForegroundService.dispatchAlarmIfAlive(scheduledAt, testTaskId, alarmApi, alarmSlotIndex, testTodoId)) {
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
            if (testTodoId != null) {
                putExtra(ReminderForegroundService.EXTRA_TEST_TODO_ID, testTodoId)
            }
        }

        // 在异步 startForegroundService 返回导致系统释放广播锁前，先持 15s 过渡唤醒锁实现零空窗接力
        AlarmWakeLockBridge.acquireForColdStart(context)
        val startResult = runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
        }
        startResult.onFailure { err ->
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    fallbackDeliverer.deliverWhenFgsUnavailable(
                        scheduledAt = scheduledAt,
                        testTaskId = testTaskId,
                        alarmApi = alarmApi,
                        alarmSlotIndex = alarmSlotIndex,
                        reasonSummary = err.javaClass.simpleName,
                        testTodoId = testTodoId
                    )
                } finally {
                    AlarmWakeLockBridge.release()
                    pending.finish()
                }
            }
        }
    }
}
