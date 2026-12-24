package com.ahxin.nuntia.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 12 小时制（上午 / 下午）时间格式化单元测试。
 *
 * @description 校验零点、上午、正午、下午与越界夹断等边界时刻与 Material 3 / Google Keep 12 小时制表盘完全一致。
 * @author Ahxin
 * @date 2026-12-24
 */
class TwelveHourTimeFormatTest {

    @Test
    fun midnightMapsToAmTwelve() {
        val t = formatTwelveHourTime(0, 0)
        assertFalse(t.isPm)
        assertEquals("上午", t.periodLabel)
        assertEquals(12, t.hour12)
        assertEquals("12:00", t.clockDigits)
        assertEquals("上午 12:00", t.fullLabel)
    }

    @Test
    fun earlyMorningMapsToAmTwelveWithMinutes() {
        val t = formatTwelveHourTime(0, 5)
        assertFalse(t.isPm)
        assertEquals("上午 12:05", t.fullLabel)
    }

    @Test
    fun morningHoursZeroPadded() {
        val t = formatTwelveHourTime(9, 30)
        assertFalse(t.isPm)
        assertEquals("上午", t.periodLabel)
        assertEquals(9, t.hour12)
        assertEquals("09:30", t.clockDigits)
        assertEquals("上午 09:30", t.fullLabel)
    }

    @Test
    fun beforeNoonRemainsAmEleven() {
        val t = formatTwelveHourTime(11, 59)
        assertFalse(t.isPm)
        assertEquals("上午 11:59", t.fullLabel)
    }

    @Test
    fun noonMapsToPmTwelve() {
        val t = formatTwelveHourTime(12, 0)
        assertTrue(t.isPm)
        assertEquals("下午", t.periodLabel)
        assertEquals(12, t.hour12)
        assertEquals("12:00", t.clockDigits)
        assertEquals("下午 12:00", t.fullLabel)
    }

    @Test
    fun afternoonAndLateNightMapToPmOneThroughEleven() {
        assertEquals("下午 01:05", formatTwelveHourTime(13, 5).fullLabel)
        assertEquals("下午 03:30", formatTwelveHourTime(15, 30).fullLabel)
        assertEquals("下午 11:59", formatTwelveHourTime(23, 59).fullLabel)
    }

    @Test
    fun outOfRangeInputsAreClampedSafely() {
        assertEquals("上午 12:00", formatTwelveHourTime(-5, -10).fullLabel)
        assertEquals("下午 11:59", formatTwelveHourTime(99, 99).fullLabel)
    }
}
