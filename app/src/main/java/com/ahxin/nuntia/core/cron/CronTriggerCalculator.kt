package com.ahxin.nuntia.core.cron

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 全局调度窗口策略配置。
 *
 * @description 封装全局睡眠免打扰起止分钟（支持跨午夜与日间区间）及全局临时暂停截止时间戳。
 * @author Ahxin
 * @date 2026-11-24
 */
data class ScheduleWindowPolicy(
    val dndEnabled: Boolean = false,
    val dndStartMinute: Int = 23 * 60 + 30,
    val dndEndMinute: Int = 8 * 60 + 30,
    val globalPauseUntilMillis: Long? = null
)

/**
 * 任务下一次合法触发时间计算器。
 *
 * @description 在 5 位 Cron 推演基础上叠加全局临时暂停、自定义睡眠免打扰跳过（零无效唤醒）、单次跳过与防提前唤醒重复触发基准计算。
 * @author Ahxin
 * @date 2026-11-24
 */
object CronTriggerCalculator {

    private const val MAX_DND_SKIP_ITERATIONS = 512

    /**
     * 判断 [time] 是否落在半开区间 `[startMinute, endMinute)` 内，兼容跨午夜（如 23:30–08:30）与日间区间（如 12:30–14:00）。
     */
    fun isInDnd(time: ZonedDateTime, startMinute: Int, endMinute: Int): Boolean {
        if (startMinute == endMinute) return false
        val minuteOfDay = time.hour * 60 + time.minute
        return if (startMinute < endMinute) {
            minuteOfDay in startMinute until endMinute
        } else {
            minuteOfDay >= startMinute || minuteOfDay < endMinute
        }
    }

    /**
     * 将落在免打扰区间内的候选时间快进至免打扰结束时刻前一分钟，避免在漫长睡眠时段内逐分钟空转循环。
     */
    private fun jumpToJustBeforeDndEnd(time: ZonedDateTime, startMinute: Int, endMinute: Int): ZonedDateTime {
        val endHour = endMinute / 60
        val endMin = endMinute % 60
        val minuteOfDay = time.hour * 60 + time.minute
        val dndEndDateTime = if (startMinute > endMinute && minuteOfDay >= startMinute) {
            time.plusDays(1).withHour(endHour).withMinute(endMin).withSecond(0).withNano(0)
        } else {
            time.withHour(endHour).withMinute(endMin).withSecond(0).withNano(0)
        }
        return dndEndDateTime.minusMinutes(1)
    }

    /**
     * 计算下一次真正需要唤醒系统的 UTC 毫秒时间戳，自动跳过全局暂停、免打扰时段（非穿透任务）与单次跳过标记。
     * 当由闹钟续订调用时，可传入 [scheduledAtMillis] 使基准时间取 `maxOf(nowMillis, scheduledAtMillis)`，彻底杜绝提前唤醒导致的同分钟重复触发。
     */
    fun computeNextTriggerMillis(
        cronExpr: String,
        nowMillis: Long,
        zoneId: ZoneId,
        bypassDnd: Boolean,
        skipNext: Boolean,
        policy: ScheduleWindowPolicy,
        scheduledAtMillis: Long? = null
    ): Long? {
        val parsed = CronParser.parseLenient(cronExpr).getOrNull() ?: return null
        val anchorMillis = maxOf(nowMillis, scheduledAtMillis ?: 0L, policy.globalPauseUntilMillis ?: 0L)
        val startZdt = Instant.ofEpochMilli(anchorMillis).atZone(zoneId)

        val firstValid = nextNonDndExecution(parsed, startZdt, bypassDnd, policy) ?: return null
        if (!skipNext) {
            return firstValid.toInstant().toEpochMilli()
        }
        val secondValid = nextNonDndExecution(parsed, firstValid, bypassDnd, policy) ?: return null
        return secondValid.toInstant().toEpochMilli()
    }

    private fun nextNonDndExecution(
        expr: CronExpression,
        after: ZonedDateTime,
        bypassDnd: Boolean,
        policy: ScheduleWindowPolicy
    ): ZonedDateTime? {
        var cursor = after
        repeat(MAX_DND_SKIP_ITERATIONS) {
            val candidate = expr.nextExecutionAfter(cursor) ?: return null
            if (!policy.dndEnabled || bypassDnd || !isInDnd(candidate, policy.dndStartMinute, policy.dndEndMinute)) {
                return candidate
            }
            cursor = jumpToJustBeforeDndEnd(candidate, policy.dndStartMinute, policy.dndEndMinute)
        }
        return null
    }
}
