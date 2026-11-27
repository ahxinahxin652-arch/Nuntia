package com.ahxin.nuntia.core.cron

import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * 标准 5 位 Cron 表达式不可变模型（精确到分钟：`分 时 日 月 周`）。
 *
 * @description 封装解析后的各时间位有效取值集合，并基于 java.time.ZonedDateTime 提供跨月、跨年与闰年 2 月 29 日的未来触发点推演能力。星期位统一规范化为 0=周日、1=周一..6=周六。
 * @author Ahxin
 * @date 2026-11-24
 */
data class CronExpression(
    val rawExpression: String,
    val rawMinute: String,
    val rawHour: String,
    val rawDayOfMonth: String,
    val rawMonth: String,
    val rawDayOfWeek: String,
    val minutes: Set<Int>,
    val hours: Set<Int>,
    val daysOfMonth: Set<Int>,
    val months: Set<Int>,
    val daysOfWeek: Set<Int>
) {
    private val sortedMinutes = minutes.sorted()
    private val sortedHours = hours.sorted()
    private val sortedMonths = months.sorted()

    private val isDomWildcard = rawDayOfMonth == "*" || rawDayOfMonth == "?"
    private val isDowWildcard = rawDayOfWeek == "*" || rawDayOfWeek == "?"

    /**
     * 计算严格晚于 [after] 的最近一次触发时刻（秒与纳秒固定对齐为 00）。
     * 最多向前搜索 4 年以覆盖闰年 2 月 29 日。
     */
    fun nextExecutionAfter(after: ZonedDateTime): ZonedDateTime? {
        var candidate = after.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
        val maxYear = candidate.year + 4

        while (candidate.year <= maxYear) {
            // 1. 月份跃迁
            if (candidate.monthValue !in months) {
                val nextMonth = sortedMonths.firstOrNull { it > candidate.monthValue }
                candidate = if (nextMonth != null) {
                    candidate.withDayOfMonth(1).withMonth(nextMonth)
                        .withHour(0).withMinute(0)
                } else {
                    candidate.withDayOfMonth(1).plusYears(1).withMonth(sortedMonths.first())
                        .withHour(0).withMinute(0)
                }
                continue
            }

            // 2. 日与星期校验
            if (!matchesDay(candidate)) {
                candidate = candidate.plusDays(1).withHour(0).withMinute(0)
                continue
            }

            // 3. 小时跃迁
            if (candidate.hour !in hours) {
                val nextHour = sortedHours.firstOrNull { it > candidate.hour }
                candidate = if (nextHour != null) {
                    candidate.withHour(nextHour).withMinute(0)
                } else {
                    candidate.plusDays(1).withHour(0).withMinute(0)
                }
                continue
            }

            // 4. 分钟跃迁
            if (candidate.minute !in minutes) {
                val nextMinute = sortedMinutes.firstOrNull { it > candidate.minute }
                candidate = if (nextMinute != null) {
                    candidate.withMinute(nextMinute)
                } else {
                    candidate.plusHours(1).withMinute(0)
                }
                continue
            }

            return candidate
        }
        return null
    }

    fun nextExecutions(after: ZonedDateTime, count: Int): List<ZonedDateTime> {
        if (count <= 0) return emptyList()
        val result = ArrayList<ZonedDateTime>(count)
        var cursor = after
        repeat(count) {
            val next = nextExecutionAfter(cursor) ?: return result
            result.add(next)
            cursor = next
        }
        return result
    }

    private fun matchesDay(dt: ZonedDateTime): Boolean {
        val domOk = dt.dayOfMonth in daysOfMonth
        val cronDow = if (dt.dayOfWeek == DayOfWeek.SUNDAY) 0 else dt.dayOfWeek.value
        val dowOk = cronDow in daysOfWeek
        return when {
            isDomWildcard && isDowWildcard -> true
            isDomWildcard -> dowOk
            isDowWildcard -> domOk
            else -> domOk && dowOk
        }
    }
}
