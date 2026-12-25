package com.ahxin.nuntia.core.scheduler

/**
 * 全局闹钟重排与自愈抽象接口。
 *
 * @description 供 Repository、Activity、ViewModel 依赖注入使用，支持全量重排、轻量过期/冷重启自愈检测、非精确降级态查询及 5 秒测试触发。
 * @author Ahxin
 * @date 2026-11-24
 */
interface AlarmRescheduler {
    suspend fun rescheduleNext()
    suspend fun rescheduleIfStaleOrUnregistered(
        graceMs: Long = ScheduleSelfHealPolicy.DEFAULT_GRACE_MS
    ): Boolean
    fun isInexactFallbackActive(): Boolean = false
    fun scheduleTestTrigger(taskId: Long, delayMs: Long = 5_000L): Boolean
    fun scheduleTodoTestTrigger(todoId: Long, delayMs: Long = 5_000L): Boolean = false
    suspend fun inspectUpcomingSlots(): List<PlannedAlarmSlot> = emptyList()
    suspend fun forceRescheduleAndInspectSlots(): List<PlannedAlarmSlot> = emptyList()
}
