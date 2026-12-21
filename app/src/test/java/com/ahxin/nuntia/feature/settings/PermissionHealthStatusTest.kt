package com.ahxin.nuntia.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 权限体检状态计数与分组模型单元测试。
 *
 * @description 验证原生 Android（无私有手动项）与国产定制 ROM（含自启动、后台弹出界面手动核验）在未核验、部分核验及全部就绪下的计数与提示逻辑。
 * @author Ahxin
 * @date 2026-12-21
 */
class PermissionHealthStatusTest {

    @Test
    fun `oem rom counts 5 system items and 2 manual items accurately`() {
        val unverified = PermissionHealthStatus(
            notificationsGranted = true,
            exactAlarmGranted = true,
            overlayGranted = true,
            fullScreenIntentGranted = true,
            batteryUnrestricted = true,
            backgroundPopupStatus = BackgroundPopupStatus.MANUAL_CHECK,
            autoStartStatus = AutoStartStatus.UNVERIFIED,
            isOemCustomized = true
        )
        assertEquals(5, unverified.systemTotalCount)
        assertEquals(5, unverified.systemReadyCount)
        assertEquals(2, unverified.manualTotalCount)
        assertEquals(0, unverified.manualVerifiedCount)
        assertEquals(7, unverified.totalCount)
        assertEquals(5, unverified.readyCount)
        assertEquals(0, unverified.missingVerifiableCount)
        assertEquals(2, unverified.missingCount)
        assertTrue(unverified.needsAutoStartAttention)
        assertFalse(unverified.isAllReady)

        val fullyReady = unverified.copy(
            backgroundPopupStatus = BackgroundPopupStatus.VERIFIED,
            autoStartStatus = AutoStartStatus.VERIFIED
        )
        assertEquals(7, fullyReady.readyCount)
        assertEquals(0, fullyReady.missingCount)
        assertEquals(2, fullyReady.manualVerifiedCount)
        assertFalse(fullyReady.needsAutoStartAttention)
        assertTrue(fullyReady.isAllReady)
    }

    @Test
    fun `aosp standard counts 6 system items and 0 manual items`() {
        val status = PermissionHealthStatus(
            notificationsGranted = true,
            exactAlarmGranted = true,
            overlayGranted = true,
            fullScreenIntentGranted = true,
            batteryUnrestricted = false,
            backgroundPopupStatus = BackgroundPopupStatus.GRANTED,
            autoStartStatus = AutoStartStatus.NOT_REQUIRED,
            isOemCustomized = false
        )
        assertEquals(6, status.systemTotalCount)
        assertEquals(5, status.systemReadyCount)
        assertEquals(0, status.manualTotalCount)
        assertEquals(6, status.totalCount)
        assertEquals(5, status.readyCount)
        assertEquals(1, status.missingVerifiableCount)
        assertFalse(status.needsAutoStartAttention)
        assertFalse(status.isAllReady)
    }
}
