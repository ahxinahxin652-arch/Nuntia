package com.ahxin.nuntia.core.cron

import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * 5 位 Cron 中文自然语义与预览时间格式化器。
 *
 * @description 将 CronExpression 转换为清晰无歧义的中文自然语言描述（如准确标出 `9-22` 配合每 20 分钟的末尾时刻 `22:40`），并格式化未来触发时间的预览文本。
 * @author Ahxin
 * @date 2026-11-24
 */
object CronDescriber {

    private val PREVIEW_FORMATTER = DateTimeFormatter.ofPattern("MM-dd HH:mm")

    fun describe(expr: CronExpression): String {
        val datePrefix = buildDatePrefix(expr)
        val timeDesc = buildTimeDescription(expr)
        return "$datePrefix $timeDesc".trim()
    }

    fun formatPreview(time: ZonedDateTime): String {
        val dowLabel = when (time.dayOfWeek) {
            DayOfWeek.MONDAY -> "周一"
            DayOfWeek.TUESDAY -> "周二"
            DayOfWeek.WEDNESDAY -> "周三"
            DayOfWeek.THURSDAY -> "周四"
            DayOfWeek.FRIDAY -> "周五"
            DayOfWeek.SATURDAY -> "周六"
            DayOfWeek.SUNDAY -> "周日"
            else -> ""
        }
        return "${time.format(PREVIEW_FORMATTER)} ($dowLabel)"
    }

    private fun buildDatePrefix(expr: CronExpression): String {
        val parts = mutableListOf<String>()
        if (expr.rawMonth != "*") {
            parts.add("${expr.rawMonth} 月")
        }
        val domWild = expr.rawDayOfMonth == "*" || expr.rawDayOfMonth == "?"
        val dowWild = expr.rawDayOfWeek == "*" || expr.rawDayOfWeek == "?"

        if (!domWild) {
            parts.add("每月 ${expr.rawDayOfMonth} 日")
        }
        if (!dowWild) {
            parts.add(describeDaysOfWeek(expr.daysOfWeek))
        }
        return if (parts.isEmpty()) "每天" else parts.joinToString(" ")
    }

    private fun describeDaysOfWeek(dows: Set<Int>): String {
        val sorted = dows.sorted()
        return when (sorted) {
            listOf(1, 2, 3, 4, 5) -> "周一至周五"
            listOf(0, 6) -> "周末"
            listOf(0, 1, 2, 3, 4, 5, 6) -> "每天"
            else -> sorted.joinToString("、") { dowName(it) }
        }
    }

    private fun dowName(dow: Int): String = when (dow) {
        0 -> "周日"
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        else -> ""
    }

    private fun buildTimeDescription(expr: CronExpression): String {
        val sortedH = expr.hours.sorted()
        val sortedM = expr.minutes.sorted()

        // 固定时刻，例如 0 8 * * * -> 08:00
        if (sortedH.size <= 2 && sortedM.size == 1) {
            return sortedH.joinToString("、") { h -> formatHm(h, sortedM.first()) }
        }

        val firstTime = formatHm(sortedH.first(), sortedM.first())
        val lastTime = formatHm(sortedH.last(), sortedM.last())
        val rangeText = if (expr.rawHour == "*") "全天" else "$firstTime 至 $lastTime"

        val minStep = extractStep(expr.rawMinute)
        val hrStep = extractStep(expr.rawHour)

        return when {
            expr.rawMinute == "*" -> "$rangeText，每分钟"
            minStep != null -> "$rangeText，每 $minStep 分钟"
            sortedM == listOf(0) -> {
                if (hrStep != null) "$rangeText，每 $hrStep 小时整点" else "$rangeText，每整点"
            }
            sortedM.size == 1 -> "$rangeText，每小时第 ${sortedM.first()} 分"
            else -> "$rangeText（分:${expr.rawMinute}）"
        }
    }

    private fun extractStep(raw: String): Int? {
        if (!raw.contains('/')) return null
        val parts = raw.split('/')
        if (parts.size != 2) return null
        return parts[1].toIntOrNull()
    }

    private fun formatHm(h: Int, m: Int): String =
        "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
}
