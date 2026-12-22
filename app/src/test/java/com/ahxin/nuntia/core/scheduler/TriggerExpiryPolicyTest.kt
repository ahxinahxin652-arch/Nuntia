package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import org.junit.Assert.assertEquals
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

    @Test
    fun `thresholdForAlarmApi adapts to 15 minutes in inexact fallback mode and 5 minutes otherwise`() {
        assertEquals(
            TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS,
            TriggerExpiryPolicy.thresholdForAlarmApi(TriggerEnvSnapshot.API_SET_ALARM_CLOCK)
        )
        assertEquals(
            TriggerExpiryPolicy.INEXACT_FALLBACK_EXPIRY_THRESHOLD_MS,
            TriggerExpiryPolicy.thresholdForAlarmApi(TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE)
        )
        assertEquals(
            TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS,
            TriggerExpiryPolicy.thresholdForAlarmApi(null)
        )

        // Real HyperOS log #221 case: +13m26s (806,179ms) delay
        val scheduled = 1_700_000_000_000L
        val delayed13m26s = scheduled + 806_179L
        assertTrue(
            TriggerExpiryPolicy.isExpired(
                scheduled,
                delayed13m26s,
                TriggerExpiryPolicy.thresholdForAlarmApi(TriggerEnvSnapshot.API_SET_ALARM_CLOCK)
            )
        )
        assertFalse(
            TriggerExpiryPolicy.isExpired(
                scheduled,
                delayed13m26s,
                TriggerExpiryPolicy.thresholdForAlarmApi(TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE)
            )
        )
        assertTrue(
            TriggerExpiryPolicy.isExpired(
                scheduled,
                scheduled + TriggerExpiryPolicy.INEXACT_FALLBACK_EXPIRY_THRESHOLD_MS + 1L,
                TriggerExpiryPolicy.thresholdForAlarmApi(TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE)
            )
        )
    }

    @Test
    fun `resolveEffectiveAlarmApi and thresholdFor preserve 15m window after cold restart when exact alarm is revoked`() {
        // Cold restart: lastRegisteredAlarmApi is null, exactAlarmGranted is false -> must NOT shrink to 5m!
        assertEquals(
            TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE,
            TriggerExpiryPolicy.resolveEffectiveAlarmApi(actualAlarmApi = null, exactAlarmGranted = false)
        )
        assertEquals(
            TriggerExpiryPolicy.INEXACT_FALLBACK_EXPIRY_THRESHOLD_MS,
            TriggerExpiryPolicy.thresholdFor(actualAlarmApi = null, exactAlarmGranted = false)
        )
        assertEquals(
            TriggerExpiryPolicy.INEXACT_FALLBACK_EXPIRY_THRESHOLD_MS,
            TriggerExpiryPolicy.thresholdFor(actualAlarmApi = TriggerEnvSnapshot.API_NONE, exactAlarmGranted = false)
        )

        val scheduled = 1_700_000_000_000L
        val delayed8mAfterColdKill = scheduled + 8 * 60_000L
        assertFalse(
            TriggerExpiryPolicy.isExpired(
                scheduled,
                delayed8mAfterColdKill,
                TriggerExpiryPolicy.thresholdFor(actualAlarmApi = null, exactAlarmGranted = false)
            )
        )

        // Cold restart with exact alarm granted keeps strict 5m threshold
        assertEquals(
            TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            TriggerExpiryPolicy.resolveEffectiveAlarmApi(actualAlarmApi = null, exactAlarmGranted = true)
        )
        assertEquals(
            TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS,
            TriggerExpiryPolicy.thresholdFor(actualAlarmApi = null, exactAlarmGranted = true)
        )
    }

    @Test
    fun `deliveryApiForExpiredThreshold formats 5m and 15m accurately`() {
        assertEquals(
            TriggerEnvSnapshot.DELIVERY_SKIPPED_EXPIRED,
            TriggerEnvSnapshot.deliveryApiForExpiredThreshold(TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS)
        )
        assertEquals(
            "Skipped(Expired>15m)",
            TriggerEnvSnapshot.deliveryApiForExpiredThreshold(TriggerExpiryPolicy.INEXACT_FALLBACK_EXPIRY_THRESHOLD_MS)
        )
    }
}
