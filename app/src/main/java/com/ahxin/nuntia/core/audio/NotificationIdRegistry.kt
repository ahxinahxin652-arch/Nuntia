package com.ahxin.nuntia.core.audio

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 任务提醒通知 ID 递增分配与跨重启防碰撞注册表。
 *
 * @description 为每条提醒任务分配跨进程重启不碰撞的全新通知 ID 与恒定任务 Tag（`nuntia_task_<id>`），配合 NotificationManager.activeNotifications 实测清理残留旧通知，彻底解决进程被系统清理重启后 ID 归零引发的横幅被吞与跨任务通知覆盖问题。
 * @author Ahxin
 * @date 2026-11-24
 */
class NotificationIdRegistry(initialSeed: Int = defaultTimeBasedSeed()) {

    companion object {
        private const val MIN_DYNAMIC_SEED = 20_000
        private const val DYNAMIC_SEED_SPAN = 1_800_000_000L

        /**
         * 基于 100ms 时间片生成安全起始种子，确保进程在后台被查杀重启后分配的 ID 区间与重启前自然错开。
         */
        fun defaultTimeBasedSeed(nowMillis: Long = System.currentTimeMillis()): Int {
            val slot = ((nowMillis / 100L).coerceAtLeast(0L) % DYNAMIC_SEED_SPAN).toInt()
            return MIN_DYNAMIC_SEED + slot
        }

        /**
         * 生成与 taskId 一一对应的固定通知 Tag，供跨进程重启后通过 activeNotifications 精确检索并清理旧通知。
         */
        fun notificationTagForTask(taskId: Long): String = "nuntia_task_$taskId"
    }

    private val sequence = AtomicInteger(initialSeed)
    private val lastIdByTask = ConcurrentHashMap<Long, Int>()

    /**
     * 为指定 [taskId] 分配全新通知 ID，并返回 `(进程内记录的上次旧 ID, 本次全新 ID)`。
     */
    fun allocateNextForTask(taskId: Long): Pair<Int?, Int> {
        var nextId = sequence.incrementAndGet()
        if (nextId >= Int.MAX_VALUE - 1_000) {
            sequence.set(MIN_DYNAMIC_SEED)
            nextId = sequence.incrementAndGet()
        }
        val previousId = lastIdByTask.put(taskId, nextId)
        return previousId to nextId
    }

    fun clearTask(taskId: Long): Int? = lastIdByTask.remove(taskId)
}
