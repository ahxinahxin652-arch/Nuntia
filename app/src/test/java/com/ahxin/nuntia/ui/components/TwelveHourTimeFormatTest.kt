package com.ahxin.nuntia.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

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

    @Test
    fun dialAnglesMatchCardinalClockPositionsAndStayInvariantAcrossAmPmToggle() {
        val eps = 1e-4f
        val halfPi = (PI / 2.0).toFloat()
        val pi = PI.toFloat()

        // 12 点 / 0 点均指向正上方 -π/2，3/15 点指向 0，6/18 点指向 +π/2，9/21 点指向 π
        assertEquals(-halfPi, hourToDialAngle(0), eps)
        assertEquals(-halfPi, hourToDialAngle(12), eps)
        assertEquals(0f, hourToDialAngle(3), eps)
        assertEquals(0f, hourToDialAngle(15), eps)
        assertEquals(halfPi, hourToDialAngle(6), eps)
        assertEquals(halfPi, hourToDialAngle(18), eps)
        assertEquals(pi, hourToDialAngle(9), eps)
        assertEquals(pi, hourToDialAngle(21), eps)

        // 任意小时切换上午/下午后，表盘指针弧度必须保持完全一致，绝不发生跳变
        for (hour in 0..23) {
            val toggled = togglePeriodHour(hour, targetPm = hour < 12)
            assertEquals(hourToDialAngle(hour), hourToDialAngle(toggled), eps)
            assertEquals(hour % 12, toggled % 12)
        }

        // 分钟刻度与表盘坐标映射一致
        assertEquals(-halfPi, minuteToDialAngle(0), eps)
        assertEquals(0f, minuteToDialAngle(15), eps)
        assertEquals(halfPi, minuteToDialAngle(30), eps)
        assertEquals(pi, minuteToDialAngle(45), eps)
    }

    @Test
    fun clockwiseAngleAndShortestArcHandleWrapAroundCorrectly() {
        val eps = 1e-4f
        val halfPi = (PI / 2.0).toFloat()
        val pi = PI.toFloat()

        // 顺时针顶角换算与刻度反解
        assertEquals(0, angleToHour12(clockwiseAngleFromTop(-halfPi)))
        assertEquals(3, angleToHour12(clockwiseAngleFromTop(0f)))
        assertEquals(6, angleToHour12(clockwiseAngleFromTop(halfPi)))
        assertEquals(9, angleToHour12(clockwiseAngleFromTop(pi)))

        assertEquals(0, angleToMinute(clockwiseAngleFromTop(-halfPi), snapToFiveMinutes = false))
        assertEquals(15, angleToMinute(clockwiseAngleFromTop(0f), snapToFiveMinutes = true))
        assertEquals(30, angleToMinute(clockwiseAngleFromTop(halfPi), snapToFiveMinutes = false))

        // 最短弧计算：从 12 点 (-π/2) 转到 9 点 (π) 应逆时针转 -π/2 至 -π，而非顺时针绕 270°
        assertEquals(-pi, shortestArcTarget(-halfPi, pi), eps)
        // 从 3 点 (0) 转到 12 点 (-π/2) 应逆时针转 -π/2
        assertEquals(-halfPi, shortestArcTarget(0f, -halfPi), eps)
        // 保留下午标志解析 24 小时制
        assertEquals(12, resolveHour24(0, isPm = true))
        assertEquals(0, resolveHour24(0, isPm = false))
        assertEquals(15, resolveHour24(3, isPm = true))
        assertEquals(3, resolveHour24(3, isPm = false))
    }
}
