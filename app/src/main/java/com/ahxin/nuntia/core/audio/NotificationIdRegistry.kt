package com.ahxin.nuntia.core.audio

import com.ahxin.nuntia.core.database.ReminderSourceType
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 任务与待办提醒通知 ID 递增分配与跨重启防碰撞注册表。
 *
 * @description 为周期任务与单次待办分别维护命名空间隔离的恒定通知 Tag（`nuntia_task_<id>` / `nuntia_todo_<id>`）与跨进程重启不碰撞的递增通知 ID，配合 NotificationManager.activeNotifications 实测清旧。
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
         * 生成与周期任务 taskId 一一对应的固定通知 Tag。
         */
        fun notificationTagForTask(taskId: Long): String = "nuntia_task_$taskId"

        /**
         * 按提醒来源与业务 ID 生成命名空间隔离的固定通知 Tag，防止 cronId=1 与 todoId=1 互相误清通知。
         */
        fun notificationTag(sourceType: ReminderSourceType, itemId: Long): String = when (sourceType) {
            ReminderSourceType.CRON_TASK -> notificationTagForTask(itemId)
            ReminderSourceType.TODO_ITEM -> "nuntia_todo_$itemId"
        }
    }

    private val sequence = AtomicInteger(initialSeed)
    private val lastIdByCompositeKey = ConcurrentHashMap<String, Int>()

    /**
     * 为指定周期任务 [taskId] 分配全新通知 ID，并返回 `(进程内记录的上次旧 ID, 本次全新 ID)`。
     */
    fun allocateNextForTask(taskId: Long): Pair<Int?, Int> =
        allocateNext(ReminderSourceType.CRON_TASK, taskId)

    /**
     * 按来源 [sourceType] 与业务主键 [itemId] 分配全新通知 ID。
     */
    fun allocateNext(sourceType: ReminderSourceType, itemId: Long): Pair<Int?, Int> {
        var nextId = sequence.incrementAndGet()
        if (nextId >= Int.MAX_VALUE - 1_000) {
            sequence.set(MIN_DYNAMIC_SEED)
            nextId = sequence.incrementAndGet()
        }
        val key = "${sourceType.name}_$itemId"
        val previousId = lastIdByCompositeKey.put(key, nextId)
        return previousId to nextId
    }

    fun clearTask(taskId: Long): Int? =
        lastIdByCompositeKey.remove("${ReminderSourceType.CRON_TASK.name}_$taskId")
}
