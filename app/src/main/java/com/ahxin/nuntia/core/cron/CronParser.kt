package com.ahxin.nuntia.core.cron

/**
 * 标准 5 位 Unix Cron 表达式解析器（分 时 日 月 周）。
 *
 * @description 支持通配符(*)、列表(,)、区间(-)、步长(/)、月份与星期英文别名以及周日 0/7 等价解析；同时提供旧版 6 位表达式自动剥离秒位的向后兼容转换能力，确保老数据平滑升级。
 * @author Ahxin
 * @date 2026-11-24
 */
object CronParser {

    private val MONTH_ALIASES = mapOf(
        "JAN" to 1, "FEB" to 2, "MAR" to 3, "APR" to 4,
        "MAY" to 5, "JUN" to 6, "JUL" to 7, "AUG" to 8,
        "SEP" to 9, "OCT" to 10, "NOV" to 11, "DEC" to 12
    )

    private val DOW_ALIASES = mapOf(
        "SUN" to 0, "MON" to 1, "TUE" to 2, "WED" to 3,
        "THU" to 4, "FRI" to 5, "SAT" to 6
    )

    /**
     * 将历史 6 位表达式（秒 分 时 日 月 周）剥离首段秒位转换为标准 5 位，5 位则原样规整空格返回。
     */
    fun normalizeToFiveField(raw: String): String {
        val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return if (tokens.size == 6) {
            tokens.drop(1).joinToString(" ")
        } else {
            tokens.joinToString(" ")
        }
    }

    /**
     * 宽松解析：用于数据库历史记录或旧版 JSON 备份迁移，兼容自动剥离 6 位表达式中的秒位。
     */
    fun parseLenient(raw: String): Result<CronExpression> = parse(normalizeToFiveField(raw))

    /**
     * 严格解析标准 5 位 Cron（分 时 日 月 周），用于任务编辑器的实时校验。
     */
    fun parse(raw: String): Result<CronExpression> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Cron 表达式不能为空"))
        }
        val tokens = trimmed.split(Regex("\\s+"))
        if (tokens.size != 5) {
            return Result.failure(
                IllegalArgumentException("需填写 5 位表达式（分 时 日 月 周），当前共 ${tokens.size} 位")
            )
        }

        val min = parseField(tokens[0], 0, 59, fieldName = "分")
            .getOrElse { return Result.failure(it) }
        val hr = parseField(tokens[1], 0, 23, fieldName = "时")
            .getOrElse { return Result.failure(it) }
        val dom = parseField(tokens[2], 1, 31, allowQuestion = true, fieldName = "日")
            .getOrElse { return Result.failure(it) }
        val mon = parseField(tokens[3], 1, 12, aliases = MONTH_ALIASES, fieldName = "月")
            .getOrElse { return Result.failure(it) }
        val dow = parseField(tokens[4], 0, 6, allowSunday7 = true, allowQuestion = true, aliases = DOW_ALIASES, fieldName = "周")
            .getOrElse { return Result.failure(it) }

        return Result.success(
            CronExpression(
                rawExpression = tokens.joinToString(" "),
                rawMinute = tokens[0],
                rawHour = tokens[1],
                rawDayOfMonth = tokens[2],
                rawMonth = tokens[3],
                rawDayOfWeek = tokens[4],
                minutes = min,
                hours = hr,
                daysOfMonth = dom,
                months = mon,
                daysOfWeek = dow
            )
        )
    }

    private fun parseField(
        token: String,
        min: Int,
        max: Int,
        allowSunday7: Boolean = false,
        allowQuestion: Boolean = false,
        aliases: Map<String, Int> = emptyMap(),
        fieldName: String
    ): Result<Set<Int>> {
        if (token == "?" && allowQuestion) {
            return Result.success((min..max).toSet())
        }
        if (token == "?") {
            return Result.failure(IllegalArgumentException("「$fieldName」位不支持 ? 占位符"))
        }

        val effectiveMax = if (allowSunday7) 7 else max
        val values = LinkedHashSet<Int>()
        val parts = token.split(',')

        for (rawPart in parts) {
            val part = rawPart.trim()
            if (part.isEmpty()) {
                return Result.failure(IllegalArgumentException("「$fieldName」位存在空项"))
            }

            val stepSplit = part.split('/')
            if (stepSplit.size > 2) {
                return Result.failure(IllegalArgumentException("「$fieldName」位步长语法错误：$part"))
            }

            val rangePart = stepSplit[0]
            val step = if (stepSplit.size == 2) {
                stepSplit[1].toIntOrNull()?.takeIf { it > 0 }
                    ?: return Result.failure(IllegalArgumentException("「$fieldName」位步长必须为正整数：$part"))
            } else {
                1
            }

            val start: Int
            val end: Int
            when {
                rangePart == "*" -> {
                    start = min
                    end = max
                }
                rangePart.contains('-') -> {
                    val bounds = rangePart.split('-')
                    if (bounds.size != 2) {
                        return Result.failure(IllegalArgumentException("「$fieldName」位区间格式错误：$part"))
                    }
                    start = parseAtom(bounds[0], aliases)
                        ?: return Result.failure(IllegalArgumentException("「$fieldName」位数值非法：${bounds[0]}"))
                    end = parseAtom(bounds[1], aliases)
                        ?: return Result.failure(IllegalArgumentException("「$fieldName」位数值非法：${bounds[1]}"))
                }
                else -> {
                    start = parseAtom(rangePart, aliases)
                        ?: return Result.failure(IllegalArgumentException("「$fieldName」位数值非法：$rangePart"))
                    end = if (stepSplit.size == 2) max else start
                }
            }

            if (start < min || end > effectiveMax || start > end) {
                return Result.failure(
                    IllegalArgumentException("「$fieldName」位数值超出范围（允许 $min–$effectiveMax）：$part")
                )
            }

            var current = start
            while (current <= end) {
                val normalized = if (allowSunday7 && current == 7) 0 else current
                values.add(normalized)
                current += step
            }
        }

        if (values.isEmpty()) {
            return Result.failure(IllegalArgumentException("「$fieldName」位未解析出任何有效值"))
        }
        return Result.success(values)
    }

    private fun parseAtom(raw: String, aliases: Map<String, Int>): Int? {
        val upper = raw.trim().uppercase()
        aliases[upper]?.let { return it }
        return upper.toIntOrNull()
    }
}
