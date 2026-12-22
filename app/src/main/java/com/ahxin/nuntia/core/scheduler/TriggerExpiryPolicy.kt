package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot

/**
 * 过期提醒不超发策略判定器（支持精确态 / 非精确降级态动态阈值）。
 *
 * @description 当系统或国产 ROM 长时间冻结唤醒导致任务实际触发晚于计划时间超过阈值时，判定为已过期不补发并交由上层写入 MISSED 日志；精确闹钟态保持 5 分钟严格阈值，非精确降级态（setAndAllowWhileIdle）放宽至 15 分钟以兼容系统批处理延迟。
 * @author Ahxin
 * @date 2026-11-27
 */
object TriggerExpiryPolicy {

    /** 精确闹钟默认过期不超发阈值：5 分钟（300,000 ms） */
    const val DEFAULT_EXPIRY_THRESHOLD_MS = 5L * 60L * 1000L

    /** 非精确降级闹钟（setAndAllowWhileIdle）过期不超发阈值：15 分钟（900,000 ms） */
    const val INEXACT_FALLBACK_EXPIRY_THRESHOLD_MS = 15L * 60L * 1000L

    /**
     * 结合内存已记录 API 与当前实时精确闹钟权限真值，推断有效调度 API。
     * 解决进程冷重启后 `lastRegisteredAlarmApi == null` 时将非精确降级态误判为 5 分钟精确阈值的问题。
     */
    fun resolveEffectiveAlarmApi(
        actualAlarmApi: String?,
        exactAlarmGranted: Boolean
    ): String {
        if (!actualAlarmApi.isNullOrBlank() && actualAlarmApi != TriggerEnvSnapshot.API_NONE) {
            return actualAlarmApi
        }
        return if (exactAlarmGranted) {
            TriggerEnvSnapshot.API_SET_ALARM_CLOCK
        } else {
            TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE
        }
    }

    /**
     * 根据实际调度 API（缺失时按实时精确闹钟权限兜底）返回匹配的过期不超发阈值：
     * 降级非精确模式放宽至 15 分钟，其余保持 5 分钟。
     */
    fun thresholdFor(
        actualAlarmApi: String?,
        exactAlarmGranted: Boolean
    ): Long = thresholdForAlarmApi(resolveEffectiveAlarmApi(actualAlarmApi, exactAlarmGranted))

    /**
     * 根据实际调度 API 返回匹配的过期不超发阈值：降级非精确模式放宽至 15 分钟，其余保持 5 分钟。
     */
    fun thresholdForAlarmApi(actualAlarmApi: String?): Long =
        if (actualAlarmApi == TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE) {
            INEXACT_FALLBACK_EXPIRY_THRESHOLD_MS
        } else {
            DEFAULT_EXPIRY_THRESHOLD_MS
        }

    /**
     * 将毫秒阈值换算为可读分钟数（用于诊断备注与呈递 API 标签）。
     */
    fun thresholdMinutes(thresholdMs: Long): Long = (thresholdMs / 60_000L).coerceAtLeast(1L)

    /**
     * 判断本次到期任务是否已经超过允许补发的最大延迟窗口。
     */
    fun isExpired(
        scheduledAtMillis: Long,
        nowMillis: Long,
        thresholdMs: Long = DEFAULT_EXPIRY_THRESHOLD_MS
    ): Boolean = (nowMillis - scheduledAtMillis) > thresholdMs
}
