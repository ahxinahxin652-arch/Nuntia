package com.ahxin.nuntia.core.rom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RomDetectorTest {

    @Test
    fun `detects Pixel and Samsung as standard AOSP strategy with zero repost delay`() {
        assertEquals(RomType.AOSP_STANDARD, RomDetector.detect("Google", "google"))
        assertEquals(RomType.AOSP_STANDARD, RomDetector.detect("samsung", "samsung"))

        val aosp = RomStrategyProvider.forRom(RomType.AOSP_STANDARD)
        assertFalse(aosp.isOemCustomized)
        assertEquals(0L, aosp.cancelBeforeRepostDelayMs)
        assertFalse(aosp.needsBackgroundPopupPermissionHint)
    }

    @Test
    fun `detects Chinese OEM ROM families and applies tailored strategy parameters`() {
        assertEquals(RomType.XIAOMI, RomDetector.detect("Xiaomi", "Redmi"))
        assertEquals(RomType.XIAOMI, RomDetector.detect("Xiaomi", "POCO"))
        assertEquals(RomType.HUAWEI_HONOR, RomDetector.detect("HUAWEI", "HONOR"))
        assertEquals(RomType.OPPO_FAMILY, RomDetector.detect("OnePlus", "OnePlus"))
        assertEquals(RomType.OPPO_FAMILY, RomDetector.detect("realme", "realme"))
        assertEquals(RomType.VIVO_FAMILY, RomDetector.detect("vivo", "iQOO"))

        val xiaomi = RomStrategyProvider.forRom(RomType.XIAOMI)
        assertTrue(xiaomi.isOemCustomized)
        assertEquals(80L, xiaomi.cancelBeforeRepostDelayMs)
        assertTrue(xiaomi.needsBackgroundPopupPermissionHint)

        val vivo = RomStrategyProvider.forRom(RomType.VIVO_FAMILY)
        assertTrue(vivo.isOemCustomized)
        assertEquals(80L, vivo.cancelBeforeRepostDelayMs)
        assertTrue(vivo.needsBackgroundPopupPermissionHint)
    }

    @Test
    fun `resolves setAlarmClock preference cleanly across global, task, and fullscreen modes`() {
        val strategy = RomStrategyProvider.forRom(RomType.AOSP_STANDARD)
        assertTrue(strategy.resolveUseAlarmClock(taskUseAlarmClock = false, globalPreferAlarmClock = true, isFullscreenMode = false))
        assertFalse(strategy.resolveUseAlarmClock(taskUseAlarmClock = false, globalPreferAlarmClock = false, isFullscreenMode = false))
        assertTrue(strategy.resolveUseAlarmClock(taskUseAlarmClock = false, globalPreferAlarmClock = false, isFullscreenMode = true))
    }
}
