package com.ahxin.nuntia.core.scheduler

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerExpiryPolicyTest {

    @Test
    fun `on time or early trigger is not expired`() {
        val scheduled = 1_700_000_000_000L
        assertFalse(TriggerExpiryPolicy.isExpired(scheduled, scheduled - 500L))
        assertFalse(TriggerExpiryPolicy.isExpired(scheduled, scheduled))
        assertFalse(TriggerExpiryPolicy.isExpired(scheduled, scheduled + 60_000L))
    }

    @Test
    fun `exactly five minutes delay is still allowed`() {
        val scheduled = 1_700_000_000_000L
        val atThreshold = scheduled + TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS
        assertFalse(TriggerExpiryPolicy.isExpired(scheduled, atThreshold))
    }

    @Test
    fun `over five minutes delay is expired and must not fire`() {
        val scheduled = 1_700_000_000_000L
        val justOver = scheduled + TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS + 1L
        val hoursLate = scheduled + 41_504_299L
        assertTrue(TriggerExpiryPolicy.isExpired(scheduled, justOver))
        assertTrue(TriggerExpiryPolicy.isExpired(scheduled, hoursLate))
    }
}
