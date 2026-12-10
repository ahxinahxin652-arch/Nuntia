package com.ahxin.nuntia.core.scheduler

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context

/**
 * 原生 JobScheduler 周期巡检看门狗调度器（零第三方依赖）。
 *
 * @description 存在开启任务时注册 30 分钟周期（10 分钟弹性窗口）且支持重启持久化的原生系统 Job；无任何开启任务时立即取消实现空载零唤醒零耗电。
 * @author Ahxin
 * @date 2026-12-08
 */
object ScheduleWatchdogScheduler {

    const val JOB_ID = 9501
    private const val PERIODIC_INTERVAL_MS = 30L * 60L * 1000L
    private const val FLEX_INTERVAL_MS = 10L * 60L * 1000L

    /**
     * 按当前是否存在开启任务同步看门狗状态；若已存在同类周期 Job 则不重复 schedule，避免重置巡检计时器。
     */
    fun sync(context: Context, hasEnabledTasks: Boolean) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        if (!hasEnabledTasks) {
            runCatching { scheduler.cancel(JOB_ID) }
            return
        }
        if (scheduler.getPendingJob(JOB_ID) != null) {
            return
        }
        val component = ComponentName(context, ScheduleWatchdogJobService::class.java)
        val jobInfo = JobInfo.Builder(JOB_ID, component)
            .setPeriodic(PERIODIC_INTERVAL_MS, FLEX_INTERVAL_MS)
            .setPersisted(true)
            .build()
        runCatching { scheduler.schedule(jobInfo) }
    }
}
