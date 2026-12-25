package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.cron.ScheduleWindowPolicy
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.TodoItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmSlotPlannerTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun zdt(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, minute, second, 0, zone).toInstant().toEpochMilli()

    private fun task(
        id: Long,
        cronExpr: String,
        nextTriggerAt: Long?,
        snoozedUntil: Long? = null,
        bypassDnd: Boolean = false,
        skipNext: Boolean = false,
        isEnabled: Boolean = true
    ): CronTaskEntity = CronTaskEntity(
        id = id,
        title = "Task #$id",
        cronExpr = cronExpr,
        isEnabled = isEnabled,
        nextTriggerAt = nextTriggerAt,
        snoozedUntil = snoozedUntil,
        bypassDnd = bypassDnd,
        skipNext = skipNext
    )

    @Test
    fun `empty or disabled tasks return empty slot list`() {
        val now = zdt(2026, 12, 8, 10, 0)
        assertTrue(
            AlarmSlotPlanner.planUpcomingSlots(
                tasks = emptyList(),
                nowMillis = now,
                zoneId = zone,
                policy = ScheduleWindowPolicy()
            ).isEmpty()
        )
        assertTrue(
            AlarmSlotPlanner.planUpcomingSlots(
                tasks = listOf(task(1, "*/20 * * * *", zdt(2026, 12, 8, 10, 20), isEnabled = false)),
                nowMillis = now,
                zoneId = zone,
                policy = ScheduleWindowPolicy()
            ).isEmpty()
        )
    }

    @Test
    fun `merges multi-task triggers within 1s window into single slot and fills up to 4 slots`() {
        val now = zdt(2026, 12, 8, 9, 50)
        val t1000 = zdt(2026, 12, 8, 10, 0)
        val tasks = listOf(
            task(1, "*/20 * * * *", t1000),              // 10:00, 10:20, 10:40, 11:00
            task(2, "*/30 * * * *", t1000 + 400L),       // ~10:00 (deduped!), 10:30, 11:00
            task(3, "0 * * * *", t1000)                  // 10:00 (deduped!), 11:00
        )

        val slots = AlarmSlotPlanner.planUpcomingSlots(
            tasks = tasks,
            nowMillis = now,
            zoneId = zone,
            policy = ScheduleWindowPolicy(),
            maxSlots = AlarmSlotPlanner.DEFAULT_MAX_SLOTS
        )

        assertEquals(4, slots.size)
        assertEquals(
            listOf(
                zdt(2026, 12, 8, 10, 0),
                zdt(2026, 12, 8, 10, 20),
                zdt(2026, 12, 8, 10, 30),
                zdt(2026, 12, 8, 10, 40)
            ),
            slots
        )
    }

    @Test
    fun `high frequency single task plans exact 4 ascending slots`() {
        val now = zdt(2026, 12, 8, 10, 5)
        val slots = AlarmSlotPlanner.planUpcomingSlots(
            tasks = listOf(task(1, "*/20 * * * *", zdt(2026, 12, 8, 10, 20))),
            nowMillis = now,
            zoneId = zone,
            policy = ScheduleWindowPolicy(),
            maxSlots = 4
        )
        assertEquals(
            listOf(
                zdt(2026, 12, 8, 10, 20),
                zdt(2026, 12, 8, 10, 40),
                zdt(2026, 12, 8, 11, 0),
                zdt(2026, 12, 8, 11, 20)
            ),
            slots
        )
    }

    @Test
    fun `inserts snooze timestamp in sorted order and skips DND for non-bypass tasks`() {
        val now = zdt(2026, 12, 8, 23, 10)
        val policy = ScheduleWindowPolicy(
            dndEnabled = true,
            dndStartMinute = 23 * 60 + 30,
            dndEndMinute = 8 * 60 + 30
        )
        val snoozeAt = zdt(2026, 12, 8, 23, 15)
        val tasks = listOf(
            // Non-bypass: 23:20 -> skips DND -> next day 08:40, 09:00
            task(1, "*/20 * * * *", zdt(2026, 12, 8, 23, 20), snoozedUntil = snoozeAt, bypassDnd = false),
            // Bypass DND: fires at 00:00 inside DND
            task(2, "0 0 * * *", zdt(2026, 12, 9, 0, 0), bypassDnd = true)
        )

        val slots = AlarmSlotPlanner.planUpcomingSlots(
            tasks = tasks,
            nowMillis = now,
            zoneId = zone,
            policy = policy,
            maxSlots = 4
        )

        assertEquals(
            listOf(
                zdt(2026, 12, 8, 23, 15),
                zdt(2026, 12, 8, 23, 20),
                zdt(2026, 12, 9, 0, 0),
                zdt(2026, 12, 9, 8, 40)
            ),
            slots
        )
    }

    @Test
    fun `preserves earliest trigger even beyond 7-day horizon while capping speculative extra slots`() {
        val now = zdt(2026, 12, 1, 10, 0)
        // Monthly task on 20th at 09:00 (19 days ahead > 7 days)
        val dec20 = zdt(2026, 12, 20, 9, 0)
        val slots = AlarmSlotPlanner.planUpcomingSlots(
            tasks = listOf(task(1, "0 9 20 * *", dec20)),
            nowMillis = now,
            zoneId = zone,
            policy = ScheduleWindowPolicy(),
            maxSlots = 4
        )
        // Must still schedule dec20 so monthly reminder works, but should not speculate months ahead
        assertEquals(listOf(dec20), slots)
    }

    @Test
    fun `preserves in-flight due timestamp as slot 0 and plans future slots cleanly`() {
        val now = zdt(2026, 12, 8, 10, 0, 30)
        val dueAt = zdt(2026, 12, 8, 10, 0, 0)
        val slots = AlarmSlotPlanner.planUpcomingSlots(
            tasks = listOf(task(1, "*/20 * * * *", dueAt)),
            nowMillis = now,
            zoneId = zone,
            policy = ScheduleWindowPolicy(),
            maxSlots = 4
        )
        assertEquals(
            listOf(
                dueAt,
                zdt(2026, 12, 8, 10, 20),
                zdt(2026, 12, 8, 10, 40),
                zdt(2026, 12, 8, 11, 0)
            ),
            slots
        )
        assertTrue(slots.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun `plans one-shot Todo triggers cleanly when zero Cron tasks exist and merges with Cron slots`() {
        val now = zdt(2026, 12, 8, 9, 0)
        val todoExam = zdt(2026, 12, 8, 9, 30)
        val todoErrand = zdt(2026, 12, 8, 10, 0, 0) + 300L // within 1s of 10:00 Cron trigger -> deduped!

        // Case 1: Only Todo reminders, 0 Cron tasks
        val todoOnlySlots = AlarmSlotPlanner.planUpcomingSlots(
            tasks = emptyList(),
            nowMillis = now,
            zoneId = zone,
            policy = ScheduleWindowPolicy(),
            oneShotTriggers = listOf(todoErrand, todoExam)
        )
        assertEquals(listOf(todoExam, todoErrand), todoOnlySlots)

        // Case 2: Cron task (10:00, 11:00, 12:00...) + Todo reminders (09:30, 10:00.300)
        val mergedSlots = AlarmSlotPlanner.planUpcomingSlots(
            tasks = listOf(task(1, "0 * * * *", zdt(2026, 12, 8, 10, 0))),
            nowMillis = now,
            zoneId = zone,
            policy = ScheduleWindowPolicy(),
            oneShotTriggers = listOf(todoErrand, todoExam),
            maxSlots = 4
        )
        assertEquals(
            listOf(
                todoExam,
                zdt(2026, 12, 8, 10, 0),
                zdt(2026, 12, 8, 11, 0),
                zdt(2026, 12, 8, 12, 0)
            ),
            mergedSlots
        )
    }

    @Test
    fun `planUpcomingSlotDetails preserves source attribution and merges same-second triggers`() {
        val now = zdt(2026, 12, 8, 9, 0)
        val t0930 = zdt(2026, 12, 8, 9, 30)
        val t1000 = zdt(2026, 12, 8, 10, 0)
        val snoozeAt = zdt(2026, 12, 8, 9, 45)

        val cronTask = task(1, "0 * * * *", t1000, snoozedUntil = snoozeAt).copy(title = "护眼提醒")
        val todoSameWindow = TodoItemEntity(
            id = 10L,
            title = "出门办证",
            reminderAt = t1000 + 400L,
            reminderFired = false,
            isCompleted = false
        )
        val todoEarlier = TodoItemEntity(
            id = 11L,
            title = "上午开会",
            reminderAt = t0930,
            reminderFired = false,
            isCompleted = false
        )

        val details = AlarmSlotPlanner.planUpcomingSlotDetails(
            tasks = listOf(cronTask),
            todos = listOf(todoSameWindow, todoEarlier),
            nowMillis = now,
            zoneId = zone,
            policy = ScheduleWindowPolicy(),
            maxSlots = 4
        )

        assertEquals(4, details.size)
        // Slot 0: 09:30 待办（默认强闹钟 FULLSCREEN_FLASH）
        assertEquals(t0930, details[0].triggerAtMillis)
        assertEquals(
            listOf(PlannedSlotSource(PlannedSlotSourceType.TODO_ITEM, "上午开会", 11L, ReminderUiMode.FULLSCREEN_FLASH)),
            details[0].sources
        )
        // Slot 1: 09:45 Snooze（沿用周期任务默认轻弹窗 TRANSIENT_OVERLAY）
        assertEquals(snoozeAt, details[1].triggerAtMillis)
        assertEquals(
            listOf(PlannedSlotSource(PlannedSlotSourceType.SNOOZE, "护眼提醒", 1L, ReminderUiMode.TRANSIENT_OVERLAY)),
            details[1].sources
        )
        // Slot 2: 10:00 合并周期任务 + 1 秒内待办
        assertEquals(t1000, details[2].triggerAtMillis)
        assertEquals(2, details[2].sources.size)
        assertEquals(PlannedSlotSourceType.CRON_TASK, details[2].sources[0].type)
        assertEquals(ReminderUiMode.TRANSIENT_OVERLAY, details[2].sources[0].uiMode)
        assertEquals(PlannedSlotSourceType.TODO_ITEM, details[2].sources[1].type)
        assertEquals(ReminderUiMode.FULLSCREEN_FLASH, details[2].sources[1].uiMode)
        assertEquals("出门办证", details[2].sources[1].title)
        // Slot 3: 11:00 周期任务下一次
        assertEquals(zdt(2026, 12, 8, 11, 0), details[3].triggerAtMillis)
    }
}
