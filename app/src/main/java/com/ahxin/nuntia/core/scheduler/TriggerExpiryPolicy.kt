package com.ahxin.nuntia.core.scheduler

/**
 * 过期提醒不超发策略判定器。
 *
 * @description 当系统或国产 ROM 长时间冻结唤醒导致任务实际触发晚于计划时间超过阈值（默认 5 分钟）时，判定为已过期不补发，避免昨晚或数小时前的提醒突然弹出打扰用户，同时交由上层写入 MISSED 日志并续订下一合法周期。
 * @author Ahxin
 * @date 2026-11-27
 */
object TriggerExpiryPolicy {

    /** 默认过期不超发阈值：5 分钟（300,000 ms） */
    const val DEFAULT_EXPIRY_THRESHOLD_MS = 5L * 60L * 1000L

    /**
     * 判断本次到期任务是否已经超过允许补发的最大延迟窗口。
     */
    fun isExpired(
        scheduledAtMillis: Long,
        nowMillis: Long,
        thresholdMs: Long = DEFAULT_EXPIRY_THRESHOLD_MS
    ): Boolean = (nowMillis - scheduledAtMillis) > thresholdMs
}
