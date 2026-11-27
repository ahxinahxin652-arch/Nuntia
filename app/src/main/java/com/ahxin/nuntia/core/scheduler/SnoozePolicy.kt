package com.ahxin.nuntia.core.scheduler

data class SnoozeDecision(
    val snoozedUntilMillis: Long?,
    val nextSnoozeCount: Int,
    val absorbedByNormalSchedule: Boolean,
    val blockedByLimit: Boolean
)

/**
 * 稍后提醒（Snooze）策略与 60 秒周期去重计算器。
 *
 * @description 校验连续 Snooze 次数上限，并在稍后触发点与正常 Cron 周期落于 ±60 秒重叠窗口时自动合并，避免短时间内重复响铃。
 * @author Ahxin
 * @date 2026-11-24
 */
object SnoozePolicy {
    const val DEDUP_WINDOW_MS = 60_000L

    fun evaluateSnooze(
        nowMillis: Long,
        snoozeDurationMs: Long,
        currentSnoozeCount: Int,
        maxSnoozeCount: Int,
        nextNormalTriggerAt: Long?
    ): SnoozeDecision {
        if (currentSnoozeCount >= maxSnoozeCount) {
            return SnoozeDecision(
                snoozedUntilMillis = null,
                nextSnoozeCount = currentSnoozeCount,
                absorbedByNormalSchedule = false,
                blockedByLimit = true
            )
        }

        val target = nowMillis + snoozeDurationMs
        val absorbed = nextNormalTriggerAt != null &&
            kotlin.math.abs(nextNormalTriggerAt - target) <= DEDUP_WINDOW_MS

        return SnoozeDecision(
            snoozedUntilMillis = if (absorbed) null else target,
            nextSnoozeCount = currentSnoozeCount + 1,
            absorbedByNormalSchedule = absorbed,
            blockedByLimit = false
        )
    }
}
