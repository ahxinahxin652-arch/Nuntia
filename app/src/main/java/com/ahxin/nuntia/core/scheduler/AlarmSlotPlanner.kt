package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.cron.CronTriggerCalculator
import com.ahxin.nuntia.core.cron.ScheduleWindowPolicy
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.TodoItemEntity
import java.time.ZoneId
import java.util.PriorityQueue

/**
 * 闹钟槽位归属来源类型。
 */
enum class PlannedSlotSourceType {
    CRON_TASK,
    SNOOZE,
    TODO_ITEM
}

/**
 * 单个闹钟槽位挂载的业务来源条目。
 */
data class PlannedSlotSource(
    val type: PlannedSlotSourceType,
    val title: String,
    val sourceId: Long,
    val uiMode: ReminderUiMode = ReminderUiMode.NONE
)

/**
 * 单个规划闹钟槽位的完整可视化模型（含槽位序、触发时间及同窗口合批来源列表）。
 */
data class PlannedAlarmSlot(
    val slotIndex: Int,
    val triggerAtMillis: Long,
    val sources: List<PlannedSlotSource>
)

/**
 * 多槽滚动预埋闹钟推演器（Multi-Slot Pre-scheduler）。
 *
 * @description 使用最小堆多路归并算法合并所有开启任务的正常周期与有效 Snooze 时间，按升序推演未来最多 4 个去重（1 秒窗口合并）的全局触发时间戳（常规预埋窗口不超过 7 天，且保证低频任务首个触发点始终保留），用于抗偶发广播丢失并消除非精确降级态的跨任务队头阻塞。
 * @author Ahxin
 * @date 2026-12-08
 */
object AlarmSlotPlanner {

    /** 全局滚动预埋闹钟槽位数（兼顾抗断链与国产 ROM 电源管家配额平衡） */
    const val DEFAULT_MAX_SLOTS = 4

    /** 同批次触发合并去重窗口：1 秒 */
    const val DEDUP_WINDOW_MS = 1_000L

    /** 额外预埋槽位的最大前瞻窗口：7 天 */
    const val SPECULATIVE_HORIZON_MS = 7L * 24L * 60L * 60L * 1000L

    private data class SlotCandidate(
        val triggerAt: Long,
        val task: CronTaskEntity?,
        val source: PlannedSlotSource?,
        val isOneShot: Boolean
    ) : Comparable<SlotCandidate> {
        override fun compareTo(other: SlotCandidate): Int = triggerAt.compareTo(other.triggerAt)
    }

    /**
     * 基于当前已更新排程状态的周期任务列表与单次待办提醒列表，推演未来最多 [maxSlots] 个升序去重触发时间戳。
     */
    fun planUpcomingSlots(
        tasks: List<CronTaskEntity>,
        nowMillis: Long,
        zoneId: ZoneId,
        policy: ScheduleWindowPolicy,
        maxSlots: Int = DEFAULT_MAX_SLOTS,
        dedupWindowMs: Long = DEDUP_WINDOW_MS,
        horizonMs: Long = SPECULATIVE_HORIZON_MS,
        oneShotTriggers: List<Long> = emptyList()
    ): List<Long> {
        if (maxSlots <= 0) return emptyList()
        val enabledTasks = tasks.filter { it.isEnabled && !it.isDeleted }
        if (enabledTasks.isEmpty() && oneShotTriggers.isEmpty()) return emptyList()

        val heap = PriorityQueue<SlotCandidate>()
        for (task in enabledTasks) {
            task.nextTriggerAt?.let { nextAt ->
                heap.add(SlotCandidate(triggerAt = nextAt, task = task, source = null, isOneShot = false))
            }
            task.snoozedUntil?.let { snoozeAt ->
                heap.add(SlotCandidate(triggerAt = snoozeAt, task = task, source = null, isOneShot = true))
            }
        }
        for (todoTriggerAt in oneShotTriggers) {
            heap.add(SlotCandidate(triggerAt = todoTriggerAt, task = null, source = null, isOneShot = true))
        }
        if (heap.isEmpty()) return emptyList()

        val horizonEnd = nowMillis + horizonMs
        val selected = mutableListOf<Long>()
        var guardIterations = 0
        val maxIterations = (enabledTasks.size + oneShotTriggers.size + 1) * maxSlots * 8

        while (heap.isNotEmpty() && selected.size < maxSlots && guardIterations++ < maxIterations) {
            val candidate = heap.poll() ?: break
            // 始终保留全局最早触发点（支持月/年低频任务与远期考试待办）；后续额外预埋槽位不超过 7 天前瞻窗口
            if (selected.isNotEmpty() && candidate.triggerAt > horizonEnd) {
                break
            }

            if (selected.isEmpty() || (candidate.triggerAt - selected.last()) > dedupWindowMs) {
                selected.add(candidate.triggerAt)
            }

            val cronTask = candidate.task
            if (!candidate.isOneShot && cronTask != null && selected.size < maxSlots) {
                val anchorNow = maxOf(nowMillis, candidate.triggerAt)
                val nextOccurrence = CronTriggerCalculator.computeNextTriggerMillis(
                    cronExpr = cronTask.cronExpr,
                    nowMillis = anchorNow,
                    zoneId = zoneId,
                    bypassDnd = cronTask.bypassDnd,
                    skipNext = false,
                    policy = policy,
                    scheduledAtMillis = candidate.triggerAt
                )
                if (nextOccurrence != null && nextOccurrence > candidate.triggerAt && nextOccurrence <= horizonEnd) {
                    heap.add(SlotCandidate(triggerAt = nextOccurrence, task = cronTask, source = null, isOneShot = false))
                }
            }
        }

        return selected
    }

    /**
     * 推演未来最多 [maxSlots] 个闹钟槽位的完整归属详情（合并 1 秒去重窗口内同批触发的周期任务、Snooze 与单次待办），供可视化预览使用。
     */
    fun planUpcomingSlotDetails(
        tasks: List<CronTaskEntity>,
        todos: List<TodoItemEntity>,
        nowMillis: Long,
        zoneId: ZoneId,
        policy: ScheduleWindowPolicy,
        maxSlots: Int = DEFAULT_MAX_SLOTS,
        dedupWindowMs: Long = DEDUP_WINDOW_MS,
        horizonMs: Long = SPECULATIVE_HORIZON_MS
    ): List<PlannedAlarmSlot> {
        if (maxSlots <= 0) return emptyList()
        val enabledTasks = tasks.filter { it.isEnabled && !it.isDeleted }
        val activeTodos = todos.filter { !it.isDeleted && !it.isCompleted && !it.reminderFired && it.reminderAt != null }
        if (enabledTasks.isEmpty() && activeTodos.isEmpty()) return emptyList()

        val heap = PriorityQueue<SlotCandidate>()
        for (task in enabledTasks) {
            task.nextTriggerAt?.let { nextAt ->
                heap.add(
                    SlotCandidate(
                        triggerAt = nextAt,
                        task = task,
                        source = PlannedSlotSource(
                            type = PlannedSlotSourceType.CRON_TASK,
                            title = task.title,
                            sourceId = task.id,
                            uiMode = task.uiMode
                        ),
                        isOneShot = false
                    )
                )
            }
            task.snoozedUntil?.let { snoozeAt ->
                heap.add(
                    SlotCandidate(
                        triggerAt = snoozeAt,
                        task = task,
                        source = PlannedSlotSource(
                            type = PlannedSlotSourceType.SNOOZE,
                            title = task.title,
                            sourceId = task.id,
                            uiMode = task.uiMode
                        ),
                        isOneShot = true
                    )
                )
            }
        }
        for (todo in activeTodos) {
            val triggerAt = todo.effectivePendingTriggerAt() ?: continue
            heap.add(
                SlotCandidate(
                    triggerAt = triggerAt,
                    task = null,
                    source = PlannedSlotSource(
                        type = PlannedSlotSourceType.TODO_ITEM,
                        title = todo.title,
                        sourceId = todo.id,
                        uiMode = todo.uiMode
                    ),
                    isOneShot = true
                )
            )
        }
        if (heap.isEmpty()) return emptyList()

        val horizonEnd = nowMillis + horizonMs
        val buckets = mutableListOf<Pair<Long, MutableList<PlannedSlotSource>>>()
        var guardIterations = 0
        val maxIterations = (enabledTasks.size + activeTodos.size + 1) * maxSlots * 8

        while (heap.isNotEmpty() && guardIterations++ < maxIterations) {
            val candidate = heap.poll() ?: break
            val withinLastBucket = buckets.isNotEmpty() &&
                (candidate.triggerAt - buckets.last().first) <= dedupWindowMs

            if (!withinLastBucket) {
                if (buckets.size >= maxSlots) break
                if (buckets.isNotEmpty() && candidate.triggerAt > horizonEnd) break
                val sources = mutableListOf<PlannedSlotSource>()
                candidate.source?.let { sources.add(it) }
                buckets.add(candidate.triggerAt to sources)
            } else {
                val targetList = buckets.last().second
                val src = candidate.source
                if (src != null && targetList.none { it.type == src.type && it.sourceId == src.sourceId }) {
                    targetList.add(src)
                }
            }

            val cronTask = candidate.task
            if (!candidate.isOneShot && cronTask != null && buckets.size <= maxSlots) {
                val anchorNow = maxOf(nowMillis, candidate.triggerAt)
                val nextOccurrence = CronTriggerCalculator.computeNextTriggerMillis(
                    cronExpr = cronTask.cronExpr,
                    nowMillis = anchorNow,
                    zoneId = zoneId,
                    bypassDnd = cronTask.bypassDnd,
                    skipNext = false,
                    policy = policy,
                    scheduledAtMillis = candidate.triggerAt
                )
                if (nextOccurrence != null && nextOccurrence > candidate.triggerAt && nextOccurrence <= horizonEnd) {
                    heap.add(
                        SlotCandidate(
                            triggerAt = nextOccurrence,
                            task = cronTask,
                            source = PlannedSlotSource(
                                type = PlannedSlotSourceType.CRON_TASK,
                                title = cronTask.title,
                                sourceId = cronTask.id,
                                uiMode = cronTask.uiMode
                            ),
                            isOneShot = false
                        )
                    )
                }
            }
        }

        return buckets.mapIndexed { index, (triggerAt, sources) ->
            PlannedAlarmSlot(
                slotIndex = index,
                triggerAtMillis = triggerAt,
                sources = sources.toList()
            )
        }
    }
}
