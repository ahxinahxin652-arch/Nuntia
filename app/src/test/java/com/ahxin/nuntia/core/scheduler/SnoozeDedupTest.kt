package com.ahxin.nuntia.core.scheduler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnoozeDedupTest {

    @Test
    fun `schedules normal snooze when far from next cron cycle`() {
        val now = 1_000_000L
        val decision = SnoozePolicy.evaluateSnooze(
            nowMillis = now,
            snoozeDurationMs = 300_000L, // +5m
            currentSnoozeCount = 0,
            maxSnoozeCount = 3,
            nextNormalTriggerAt = now + 1_200_000L // +20m
        )
        assertFalse(decision.blockedByLimit)
        assertFalse(decision.absorbedByNormalSchedule)
        assertEquals(now + 300_000L, decision.snoozedUntilMillis)
        assertEquals(1, decision.nextSnoozeCount)
    }

    @Test
    fun `absorbs snooze when next normal cycle falls within 60s window`() {
        val now = 1_000_000L
        val decision = SnoozePolicy.evaluateSnooze(
            nowMillis = now,
            snoozeDurationMs = 300_000L,
            currentSnoozeCount = 1,
            maxSnoozeCount = 3,
            nextNormalTriggerAt = now + 330_000L // within +30s of snooze target
        )
        assertFalse(decision.blockedByLimit)
        assertTrue(decision.absorbedByNormalSchedule)
        assertNull(decision.snoozedUntilMillis)
        assertEquals(2, decision.nextSnoozeCount)
    }

    @Test
    fun `blocks snooze once max count reached`() {
        val decision = SnoozePolicy.evaluateSnooze(
            nowMillis = 1_000_000L,
            snoozeDurationMs = 300_000L,
            currentSnoozeCount = 3,
            maxSnoozeCount = 3,
            nextNormalTriggerAt = 5_000_000L
        )
        assertTrue(decision.blockedByLimit)
        assertNull(decision.snoozedUntilMillis)
        assertEquals(3, decision.nextSnoozeCount)
    }
}
