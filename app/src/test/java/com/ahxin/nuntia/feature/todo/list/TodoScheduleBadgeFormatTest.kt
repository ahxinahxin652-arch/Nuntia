package com.ahxin.nuntia.feature.todo.list

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 待办提醒时间徽章格式化（方案 T2）单元测试。
 *
 * @description 校验当前年份内显示相对日/月日 + 中文 12 小时制（上午/下午），以及非当前年份（过去或未来跨年）精简显示 `yyyy年MM月dd日`。
 * @author Ahxin
 * @date 2026-12-25
 */
class TodoScheduleBadgeFormatTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 25)

    private fun ms(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun sameYearUsesRelativeLabelsAndTwelveHourTime() {
        assertEquals("今天 上午 09:30", formatTodoScheduleBadge(ms(2026, 12, 25, 9, 30), zone, today))
        assertEquals("今天 下午 03:00", formatTodoScheduleBadge(ms(2026, 12, 25, 15, 0), zone, today))
        assertEquals("昨天 下午 06:15", formatTodoScheduleBadge(ms(2026, 12, 24, 18, 15), zone, today))
        assertEquals("明天 上午 08:00", formatTodoScheduleBadge(ms(2026, 12, 26, 8, 0), zone, today))
        assertEquals("后天 下午 02:30", formatTodoScheduleBadge(ms(2026, 12, 27, 14, 30), zone, today))
        assertEquals("12月31日 下午 11:59", formatTodoScheduleBadge(ms(2026, 12, 31, 23, 59), zone, today))
        assertEquals("05月18日 上午 12:05", formatTodoScheduleBadge(ms(2026, 5, 18, 0, 5), zone, today))
    }

    @Test
    fun crossYearShowsCompactYearMonthDayOnly() {
        assertEquals("2013年05月08日", formatTodoScheduleBadge(ms(2013, 5, 8, 9, 30), zone, today))
        assertEquals("2033年05月18日", formatTodoScheduleBadge(ms(2033, 5, 18, 15, 30), zone, today))
        assertEquals("2027年01月01日", formatTodoScheduleBadge(ms(2027, 1, 1, 8, 0), zone, LocalDate.of(2026, 12, 31)))
        assertEquals("2025年12月31日", formatTodoScheduleBadge(ms(2025, 12, 31, 22, 0), zone, LocalDate.of(2026, 1, 1)))
    }
}
