package com.ahxin.nuntia.feature.cron.list

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeCountdownFormatTest {

    private val now = 1_765_000_000_000L

    @Test
    fun `disabled or unscheduled tasks show expected status labels`() {
        assertEquals("已停用", HomeViewModel.formatCountdown(now + 60_000L, now, enabled = false))
        assertEquals("未排程", HomeViewModel.formatCountdown(null, now, enabled = true))
    }

    @Test
    fun `future countdown formats seconds, minutes, hours and days accurately`() {
        assertEquals("1 秒后", HomeViewModel.formatCountdown(now + 1_000L, now, enabled = true))
        assertEquals("45 秒后", HomeViewModel.formatCountdown(now + 45_000L, now, enabled = true))
        assertEquals("3 分 15 秒后", HomeViewModel.formatCountdown(now + 195_000L, now, enabled = true))
        assertEquals("12 分钟后", HomeViewModel.formatCountdown(now + 12 * 60_000L, now, enabled = true))
        assertEquals("2 小时后", HomeViewModel.formatCountdown(now + 2 * 3_600_000L, now, enabled = true))
        assertEquals("2 小时 15 分后", HomeViewModel.formatCountdown(now + (2 * 60 + 15) * 60_000L, now, enabled = true))
        assertEquals("1 天 3 小时后", HomeViewModel.formatCountdown(now + 27 * 3_600_000L, now, enabled = true))
    }

    @Test
    fun `grace window around trigger time shows imminent instead of stuck zero seconds`() {
        assertEquals("即将触发", HomeViewModel.formatCountdown(now + 500L, now, enabled = true))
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
}
