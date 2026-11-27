package com.ahxin.nuntia.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionHealthStatusTest {

    @Test
    fun `standard rom counts all six verifiable permissions`() {
        val allGranted = PermissionHealthStatus(
            notificationsGranted = true,
            exactAlarmGranted = true,
            overlayGranted = true,
            fullScreenIntentGranted = true,
            batteryUnrestricted = true,
            backgroundPopupStatus = BackgroundPopupStatus.GRANTED
        )
        assertEquals(6, allGranted.totalCount)
        assertEquals(6, allGranted.verifiableTotalCount)
        assertEquals(6, allGranted.readyCount)
        assertEquals(0, allGranted.missingVerifiableCount)
        assertTrue(allGranted.isAllReady)

        val missingOverlay = allGranted.copy(
            overlayGranted = false,
            backgroundPopupStatus = BackgroundPopupStatus.MISSING
        )
        assertEquals(4, missingOverlay.readyCount)
        assertEquals(2, missingOverlay.missingVerifiableCount)
        assertFalse(missingOverlay.isAllReady)
    }

    @Test
    fun `oem rom manual background popup permission does not cause permanent false warning`() {
        val fiveReadyPlusManual = PermissionHealthStatus(
            notificationsGranted = true,
            exactAlarmGranted = true,
            overlayGranted = true,
            fullScreenIntentGranted = true,
            batteryUnrestricted = true,
            backgroundPopupStatus = BackgroundPopupStatus.MANUAL_CHECK
        )
        assertEquals(6, fiveReadyPlusManual.totalCount)
        assertEquals(5, fiveReadyPlusManual.verifiableTotalCount)
        assertEquals(5, fiveReadyPlusManual.readyCount)
        assertEquals(0, fiveReadyPlusManual.missingVerifiableCount)
        assertTrue(fiveReadyPlusManual.isAllReady)

        val missingOne = fiveReadyPlusManual.copy(batteryUnrestricted = false)
        assertEquals(4, missingOne.readyCount)
        assertEquals(1, missingOne.missingVerifiableCount)
        assertFalse(missingOne.isAllReady)
    }
}
