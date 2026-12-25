package com.ahxin.nuntia.feature.cron.list

import com.ahxin.nuntia.core.database.CronTaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCountdownFormatTest {

    private val now = 1_765_000_000_000L

    @Test
    fun `disabled or unscheduled tasks show expected status labels`() {
        assertEquals("已停用", HomeViewModel.formatCountdown(now + 60_000L, now, enabled = false))
        assertEquals("未排程", HomeViewModel.formatCountdown(null, now, enabled = true))
    }

    @Test
    fun `future countdown omits seconds and rounds sub-minute durations to 1 minute`() {
        assertEquals("1 分钟后", HomeViewModel.formatCountdown(now + 500L, now, enabled = true))
        assertEquals("1 分钟后", HomeViewModel.formatCountdown(now + 1_000L, now, enabled = true))
        assertEquals("1 分钟后", HomeViewModel.formatCountdown(now + 45_000L, now, enabled = true))
        assertEquals("1 分钟后", HomeViewModel.formatCountdown(now + 60_000L, now, enabled = true))
        assertEquals("4 分钟后", HomeViewModel.formatCountdown(now + 195_000L, now, enabled = true))
        assertEquals("12 分钟后", HomeViewModel.formatCountdown(now + 12 * 60_000L, now, enabled = true))
        assertEquals("2 小时后", HomeViewModel.formatCountdown(now + 2 * 3_600_000L, now, enabled = true))
        assertEquals("2 小时 15 分后", HomeViewModel.formatCountdown(now + (2 * 60 + 15) * 60_000L, now, enabled = true))
        assertEquals("1 天后", HomeViewModel.formatCountdown(now + 24 * 3_600_000L, now, enabled = true))
        assertEquals("1 天 3 小时后", HomeViewModel.formatCountdown(now + 27 * 3_600_000L, now, enabled = true))
    }

    @Test
    fun `grace window at or just past trigger time shows imminent`() {
        assertEquals("即将触发", HomeViewModel.formatCountdown(now, now, enabled = true))
        assertEquals("即将触发", HomeViewModel.formatCountdown(now - 3_000L, now, enabled = true))
        assertEquals("即将触发", HomeViewModel.formatCountdown(now - 5_000L, now, enabled = true))
    }

    @Test
    fun `overdue past grace window shows syncing in exact mode and waiting in inexact fallback mode`() {
        assertEquals(
            "同步排程中…",
            HomeViewModel.formatCountdown(now - 5_001L, now, enabled = true, isInexactFallback = false)
        )
        assertEquals(
            "同步排程中…",
            HomeViewModel.formatCountdown(now - 3_600_000L, now, enabled = true, isInexactFallback = false)
        )
        assertEquals(
            "等待系统唤醒…",
            HomeViewModel.formatCountdown(now - 10_000L, now, enabled = true, isInexactFallback = true)
        )
    }

    @Test
    fun `minute aligned tick delay avoids per-second polling when idle`() {
        val minuteAlignedNow = 1_765_000_020_000L // xx:xx:00
        val task = CronTaskEntity(
            id = 1L,
            title = "护眼",
            cronExpr = "*/20 9-22 * * *",
            isEnabled = true,
            nextTriggerAt = minuteAlignedNow + 10 * 60_000L
        )
        val delayMs = HomeViewModel.computeNextTickDelayMs(minuteAlignedNow, listOf(task))
        assertTrue("Expected ~60s tick interval, got $delayMs", delayMs in 59_000L..60_500L)
    }

    @Test
    fun `frequency summary splits on chinese or ascii comma into two clean lines`() {
        val (firstCn, secondCn) = splitFrequencySummaryLines("周一至周五 09:30 至 18:30，每小时第 30 分")
        assertEquals("周一至周五 09:30 至 18:30", firstCn)
        assertEquals("每小时第 30 分", secondCn)

        val (firstAscii, secondAscii) = splitFrequencySummaryLines("每天 08:00 至 22:00, 每 20 分钟")
        assertEquals("每天 08:00 至 22:00", firstAscii)
        assertEquals("每 20 分钟", secondAscii)

        val (singleLine, none) = splitFrequencySummaryLines("每周五 10:00")
        assertEquals("每周五 10:00", singleLine)
        assertNull(none)
    }
}
