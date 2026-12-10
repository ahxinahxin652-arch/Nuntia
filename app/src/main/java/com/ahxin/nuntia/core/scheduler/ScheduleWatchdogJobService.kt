package com.ahxin.nuntia.core.scheduler

import android.app.job.JobParameters
import android.app.job.JobService
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * 系统原生 JobScheduler 周期排程巡检看门狗服务。
 *
 * @description 当进程曾被系统清理或后台闹钟链条意外断裂时，在系统调度窗口内于进程内直接执行轻量自愈补挂 4 槽闹钟并补记 WATCHDOG_RECOVERY 审计日志（完全合规，不强依赖后台拉起 FGS），若用户开启常驻守护则顺带尽力同步守护状态。
 * @author Ahxin
 * @date 2026-12-08
 */
class ScheduleWatchdogJobService : JobService(), KoinComponent {

    private val alarmScheduler: AlarmScheduler by inject()
    private val prefsRepo: UserPreferencesRepository by inject()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        activeJob?.cancel()
        activeJob = scope.launch {
            try {
                runCatching {
                    alarmScheduler.rescheduleIfStaleOrUnregistered(
                        syncDaemonNotification = false,
                        auditDispatchPath = TriggerEnvSnapshot.DISPATCH_WATCHDOG_RECOVERY,
                        auditDeliveryApi = TriggerEnvSnapshot.DELIVERY_WATCHDOG_AUDIT
                    )
                }
                val keepAlive = runCatching { prefsRepo.getSnapshot().keepAliveServiceEnabled }.getOrDefault(false)
                if (keepAlive) {
                    // Android 14+ 在未开启电池无限制时可能拦截 JobService 拉起 FGS，此处仅作为尽力同步
                    runCatching { ReminderForegroundService.syncDaemon(applicationContext) }
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        activeJob?.cancel()
        activeJob = null
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
