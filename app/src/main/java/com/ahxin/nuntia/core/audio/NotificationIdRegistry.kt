package com.ahxin.nuntia.core.audio

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 任务提醒通知 ID 递增分配与旧 ID 追踪注册表。
 *
 * @description 为每条提醒任务记录上一次发出的通知 ID，并在下次触发时返回「待清除的旧 ID + 全新递增 ID」，解决重复复用固定 ID 导致 Android 与国产 ROM 将新提醒误判为静默原地更新而不弹出横幅的问题。
 * @author Ahxin
 * @date 2026-11-24
 */
class NotificationIdRegistry(initialSeed: Int = 10_000) {

    private val sequence = AtomicInteger(initialSeed)
    private val lastIdByTask = ConcurrentHashMap<Long, Int>()

    /**
     * 为指定 [taskId] 分配全新通知 ID，并返回 `(上一次残留旧 ID, 本次全新 ID)`。
     */
    fun allocateNextForTask(taskId: Long): Pair<Int?, Int> {
        var nextId = sequence.incrementAndGet()
        if (nextId >= Int.MAX_VALUE - 1_000) {
            sequence.set(10_000)
            nextId = sequence.incrementAndGet()
        }
        val previousId = lastIdByTask.put(taskId, nextId)
        return previousId to nextId
    }

    fun clearTask(taskId: Long): Int? = lastIdByTask.remove(taskId)
}
