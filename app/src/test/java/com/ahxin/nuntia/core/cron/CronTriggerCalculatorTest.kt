package com.ahxin.nuntia.core.cron

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class CronTriggerCalculatorTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun `skips cross-midnight sleep DND cleanly with zero intermediate wakeups`() {
        val policy = ScheduleWindowPolicy(
            dndEnabled = true,
            dndStartMinute = 23 * 60 + 30,
            dndEndMinute = 8 * 60 + 30
        )
        val now = ZonedDateTime.of(2026, 11, 23, 23, 20, 0, 0, zone)
        val nextMillis = CronTriggerCalculator.computeNextTriggerMillis(
            cronExpr = "*/30 * * * *",
            nowMillis = now.toInstant().toEpochMilli(),
            zoneId = zone,
            bypassDnd = false,
            skipNext = false,
            policy = policy
        )!!
        val nextZdt = Instant.ofEpochMilli(nextMillis).atZone(zone)
        assertEquals(ZonedDateTime.of(2026, 11, 24, 8, 30, 0, 0, zone), nextZdt)
    }

    @Test
    fun `supports custom same-day DND range such as midday nap`() {
        val policy = ScheduleWindowPolicy(
            dndEnabled = true,
            dndStartMinute = 12 * 60 + 30,
            dndEndMinute = 14 * 60
        )
        assertTrue(CronTriggerCalculator.isInDnd(ZonedDateTime.of(2026, 11, 23, 13, 0, 0, 0, zone), policy.dndStartMinute, policy.dndEndMinute))
        assertFalse(CronTriggerCalculator.isInDnd(ZonedDateTime.of(2026, 11, 23, 14, 0, 0, 0, zone), policy.dndStartMinute, policy.dndEndMinute))

        val now = ZonedDateTime.of(2026, 11, 23, 12, 25, 0, 0, zone)
        val nextMillis = CronTriggerCalculator.computeNextTriggerMillis(
            cronExpr = "*/20 * * * *",
            nowMillis = now.toInstant().toEpochMilli(),
            zoneId = zone,
            bypassDnd = false,
            skipNext = false,
            policy = policy
        )!!
        val nextZdt = Instant.ofEpochMilli(nextMillis).atZone(zone)
        assertEquals(ZonedDateTime.of(2026, 11, 23, 14, 0, 0, 0, zone), nextZdt)
    }

    @Test
    fun `bypassDnd fires normally inside DND window`() {
        val policy = ScheduleWindowPolicy(
            dndEnabled = true,
            dndStartMinute = 23 * 60 + 30,
            dndEndMinute = 8 * 60 + 30
        )
        val now = ZonedDateTime.of(2026, 11, 24, 7, 50, 0, 0, zone)
        val nextMillis = CronTriggerCalculator.computeNextTriggerMillis(
            cronExpr = "0 8 * * *",
            nowMillis = now.toInstant().toEpochMilli(),
            zoneId = zone,
            bypassDnd = true,
            skipNext = false,
            policy = policy
        )!!
        val nextZdt = Instant.ofEpochMilli(nextMillis).atZone(zone)
        assertEquals(ZonedDateTime.of(2026, 11, 24, 8, 0, 0, 0, zone), nextZdt)
    }

    @Test
    fun `respects global temporary pause and skipNext`() {
        val now = ZonedDateTime.of(2026, 11, 23, 10, 0, 0, 0, zone)
        val pauseUntil = ZonedDateTime.of(2026, 11, 23, 11, 0, 0, 0, zone)
        val policy = ScheduleWindowPolicy(globalPauseUntilMillis = pauseUntil.toInstant().toEpochMilli())

        val first = CronTriggerCalculator.computeNextTriggerMillis(
            cronExpr = "*/20 9-22 * * *",
            nowMillis = now.toInstant().toEpochMilli(),
            zoneId = zone,
            bypassDnd = false,
            skipNext = false,
            policy = policy
        )!!
        assertEquals(ZonedDateTime.of(2026, 11, 23, 11, 20, 0, 0, zone), Instant.ofEpochMilli(first).atZone(zone))

        val second = CronTriggerCalculator.computeNextTriggerMillis(
            cronExpr = "*/20 9-22 * * *",
            nowMillis = now.toInstant().toEpochMilli(),
            zoneId = zone,
            bypassDnd = false,
            skipNext = true,
            policy = policy
        )!!
        assertEquals(ZonedDateTime.of(2026, 11, 23, 11, 40, 0, 0, zone), Instant.ofEpochMilli(second).atZone(zone))
    }

    @Test
    fun `prevents duplicate fire when AlarmManager wakes slightly early`() {
        val scheduled = ZonedDateTime.of(2026, 11, 24, 19, 20, 0, 0, zone).toInstant().toEpochMilli()
        val earlyNow = scheduled - 800L // 19:19:59.200 (800ms early)

        val nextMillis = CronTriggerCalculator.computeNextTriggerMillis(
            cronExpr = "*/20 9-22 * * *",
            nowMillis = earlyNow,
            zoneId = zone,
            bypassDnd = false,
            skipNext = false,
            policy = ScheduleWindowPolicy(),
            scheduledAtMillis = scheduled
        )!!
        // Must advance to 19:40:00, NOT repeat 19:20:00!
        assertEquals(ZonedDateTime.of(2026, 11, 24, 19, 40, 0, 0, zone), Instant.ofEpochMilli(nextMillis).atZone(zone))
    }
}
