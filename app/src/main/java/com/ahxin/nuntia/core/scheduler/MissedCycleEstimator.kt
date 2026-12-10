package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.cron.CronTriggerCalculator
import com.ahxin.nuntia.core.cron.ScheduleWindowPolicy
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 断链跨周期漏报估算与诊断备注格式化器。
 *
 * @description 当进程被系统长时间清理或冻结导致任务过期超过不超发阈值时，基于 Cron 表达式与免打扰策略安全估算断链期间错过的触发次数（设上限防高频阻塞），并生成清晰可读的中文 MISSED 诊断备注。
 * @author Ahxin
 * @date 2026-12-08
 */
object MissedCycleEstimator {

    /** 估算错过周期数的安全上限，防止每分钟高频表达式在跨多天断链时耗时过长 */
    const val MAX_ESTIMATED_CYCLES = 999

    private val SAME_DAY_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
    private val CROSS_DAY_TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

    /**
     * 估算 `[firstMissedAtMillis, nowMillis]` 区间内该任务实际错过的有效周期次数（自动尊重免打扰与穿透设置）。
     */
    fun estimateMissedCycles(
        cronExpr: String,
        firstMissedAtMillis: Long,
        nowMillis: Long,
        zoneId: ZoneId,
        bypassDnd: Boolean,
        policy: ScheduleWindowPolicy,
        maxCount: Int = MAX_ESTIMATED_CYCLES
    ): Int {
        if (firstMissedAtMillis > nowMillis || maxCount <= 0) return 0
        // 历史断链统计不受当前时刻的临时暂停影响，仅保留免打扰窗口规则
        val historicalPolicy = policy.copy(globalPauseUntilMillis = null)
        var count = 1
        var cursor = firstMissedAtMillis
        while (count < maxCount) {
            val next = CronTriggerCalculator.computeNextTriggerMillis(
                cronExpr = cronExpr,
                nowMillis = cursor,
                zoneId = zoneId,
                bypassDnd = bypassDnd,
                skipNext = false,
                policy = historicalPolicy,
                scheduledAtMillis = cursor
            ) ?: break
            if (next <= cursor || next > nowMillis) break
            count++
            cursor = next
        }
        return count
    }

    /**
     * 生成包含首个原计划时刻、估算错过次数与可读延迟时长的中文 MISSED 日志备注。
     */
    fun formatMissedDetailNote(
        firstMissedAtMillis: Long,
        nowMillis: Long,
        missedCycles: Int,
        zoneId: ZoneId,
        sourcePrefix: String = "排程巡检发现",
        isSnooze: Boolean = false,
        maxCount: Int = MAX_ESTIMATED_CYCLES
    ): String {
        val originZdt = Instant.ofEpochMilli(firstMissedAtMillis).atZone(zoneId)
        val nowZdt = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val originText = if (originZdt.toLocalDate() == nowZdt.toLocalDate()) {
            originZdt.format(SAME_DAY_TIME_FMT)
        } else {
            originZdt.format(CROSS_DAY_TIME_FMT)
        }
        val delayText = formatHumanDelay((nowMillis - firstMissedAtMillis).coerceAtLeast(0L))
        if (isSnooze) {
            return "${sourcePrefix}自 $originText 起稍后提醒已过期（延迟 $delayText），按不超发策略跳过补发"
        }
        val countText = when {
            missedCycles >= maxCount -> "${maxCount}+ 次"
            missedCycles > 1 -> "约 $missedCycles 次"
            else -> "1 次"
        }
        return "${sourcePrefix}自 $originText 起已错过${countText}提醒（延迟 $delayText），按不超发策略跳过补发"
    }

    private fun formatHumanDelay(delayMs: Long): String {
        val totalSec = delayMs / 1000L
        if (totalSec < 60L) return "+${totalSec}s"
        val totalMin = totalSec / 60L
        val remSec = totalSec % 60L
        if (totalMin < 60L) {
            return if (remSec == 0L) "+${totalMin}m" else "+${totalMin}m${remSec}s"
        }
        val hours = totalMin / 60L
        val remMin = totalMin % 60L
        return if (remMin == 0L) "+${hours}h" else "+${hours}h${remMin}m"
    }
}
