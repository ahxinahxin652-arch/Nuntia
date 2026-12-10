package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.cron.ScheduleWindowPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MissedCycleEstimatorTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun `single missed cycle returns 1`() {
        val firstMissed = ZonedDateTime.of(2026, 12, 5, 20, 40, 0, 0, zone).toInstant().toEpochMilli()
        val now = ZonedDateTime.of(2026, 12, 5, 20, 46, 12, 0, zone).toInstant().toEpochMilli()

        val count = MissedCycleEstimator.estimateMissedCycles(
            cronExpr = "*/20 * * * *",
            firstMissedAtMillis = firstMissed,
            nowMillis = now,
            zoneId = zone,
            bypassDnd = false,
            policy = ScheduleWindowPolicy()
        )
        assertEquals(1, count)
    }

    @Test
    fun `multi-cycle outage counts exact missed occurrences`() {
        // 20:40, 21:00, 21:20, 21:40, 22:00, 22:20, 22:40, 23:00 => 8 occurrences before 23:13
        val firstMissed = ZonedDateTime.of(2026, 12, 5, 20, 40, 0, 0, zone).toInstant().toEpochMilli()
        val now = ZonedDateTime.of(2026, 12, 5, 23, 13, 29, 0, zone).toInstant().toEpochMilli()

        val count = MissedCycleEstimator.estimateMissedCycles(
            cronExpr = "*/20 * * * *",
            firstMissedAtMillis = firstMissed,
            nowMillis = now,
            zoneId = zone,
            bypassDnd = false,
            policy = ScheduleWindowPolicy()
        )
        assertEquals(8, count)
    }

    @Test
    fun `respects DND window during outage unless bypassDnd is enabled`() {
        // DND 23:30 - 08:30; hourly cron starting 23:00 until next day 09:10
        // Non-bypass should miss only 23:00 and 09:00 => 2
        // Bypass should miss 23:00, 00:00, ..., 09:00 => 11
        val policy = ScheduleWindowPolicy(
            dndEnabled = true,
            dndStartMinute = 23 * 60 + 30,
            dndEndMinute = 8 * 60 + 30
        )
        val firstMissed = ZonedDateTime.of(2026, 12, 5, 23, 0, 0, 0, zone).toInstant().toEpochMilli()
        val now = ZonedDateTime.of(2026, 12, 6, 9, 10, 0, 0, zone).toInstant().toEpochMilli()

        val nonBypassCount = MissedCycleEstimator.estimateMissedCycles(
            cronExpr = "0 * * * *",
            firstMissedAtMillis = firstMissed,
            nowMillis = now,
            zoneId = zone,
            bypassDnd = false,
            policy = policy
        )
        val bypassCount = MissedCycleEstimator.estimateMissedCycles(
            cronExpr = "0 * * * *",
            firstMissedAtMillis = firstMissed,
            nowMillis = now,
            zoneId = zone,
            bypassDnd = true,
            policy = policy
        )
        assertEquals(2, nonBypassCount)
        assertEquals(11, bypassCount)
    }

    @Test
    fun `caps high frequency long outage at maxCount to protect performance`() {
        val firstMissed = ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli()
        val now = ZonedDateTime.of(2026, 12, 3, 0, 0, 0, 0, zone).toInstant().toEpochMilli()

        val count = MissedCycleEstimator.estimateMissedCycles(
            cronExpr = "* * * * *",
            firstMissedAtMillis = firstMissed,
            nowMillis = now,
            zoneId = zone,
            bypassDnd = true,
            policy = ScheduleWindowPolicy()
        )
        assertEquals(MissedCycleEstimator.MAX_ESTIMATED_CYCLES, count)
    }

    @Test
    fun `future scheduled timestamp returns zero missed cycles`() {
        val firstMissed = ZonedDateTime.of(2026, 12, 5, 21, 0, 0, 0, zone).toInstant().toEpochMilli()
        val now = ZonedDateTime.of(2026, 12, 5, 20, 50, 0, 0, zone).toInstant().toEpochMilli()

        val count = MissedCycleEstimator.estimateMissedCycles(
            cronExpr = "*/20 * * * *",
            firstMissedAtMillis = firstMissed,
            nowMillis = now,
            zoneId = zone,
            bypassDnd = false,
            policy = ScheduleWindowPolicy()
        )
        assertEquals(0, count)
    }

    @Test
    fun `formatMissedDetailNote includes original time, count and human readable delay`() {
        val firstMissed = ZonedDateTime.of(2026, 12, 5, 20, 40, 0, 0, zone).toInstant().toEpochMilli()
        val now = ZonedDateTime.of(2026, 12, 5, 23, 13, 0, 0, zone).toInstant().toEpochMilli()

        val note = MissedCycleEstimator.formatMissedDetailNote(
            firstMissedAtMillis = firstMissed,
            nowMillis = now,
            missedCycles = 8,
            zoneId = zone
        )
        assertTrue(note.contains("20:40"))
        assertTrue(note.contains("约 8 次"))
        assertTrue(note.contains("+2h33m"))
        assertTrue(note.contains("跳过补发"))

        val cappedNote = MissedCycleEstimator.formatMissedDetailNote(
            firstMissedAtMillis = firstMissed,
            nowMillis = now,
            missedCycles = MissedCycleEstimator.MAX_ESTIMATED_CYCLES,
            zoneId = zone
        )
        assertTrue(cappedNote.contains("999+ 次"))

        val snoozeNote = MissedCycleEstimator.formatMissedDetailNote(
            firstMissedAtMillis = firstMissed,
            nowMillis = firstMissed + 6 * 60_000L + 12_000L,
            missedCycles = 1,
            zoneId = zone,
            isSnooze = true
        )
        assertTrue(snoozeNote.contains("稍后提醒"))
        assertTrue(snoozeNote.contains("+6m12s"))
    }
}
