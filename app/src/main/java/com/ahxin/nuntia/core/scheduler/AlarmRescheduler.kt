package com.ahxin.nuntia.core.scheduler

interface AlarmRescheduler {
    suspend fun rescheduleNext()
    fun scheduleTestTrigger(taskId: Long, delayMs: Long = 5_000L): Boolean
}
