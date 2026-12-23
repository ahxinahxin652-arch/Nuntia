package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.cron.ScheduleWindowPolicy
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import java.time.ZoneId

/**
 * 触发自愈重排的原因分类。
 */
enum class SelfHealReason {
    UNREGISTERED_ALARM_API,
    EXACT_PERMISSION_API_MISMATCH,
    TASK_MISSING_NEXT_TRIGGER,
    TASK_EXPIRED_PAST_THRESHOLD,
    TASK_STALE_EXACT_GRACE_EXCEEDED
}

/**
 * 重排巡检时对单个计划时间戳的处置动作。
 */
enum class TaskScheduleAction {
    INITIALIZE_MISSING,
    KEEP_FUTURE,
    KEEP_IN_FLIGHT_OR_DUE,
    EXPIRE_AND_ADVANCE
}

/**
 * 待落库的过期 MISSED 审计记录描述。
 */
data class PendingMissedAudit(
    val taskId: Long,
    val taskTitle: String,
    val scheduledAt: Long,
    val detailNote: String,
    val isSnooze: Boolean
)

/**
 * 调度自愈与过期处置纯策略判定器。
 *
 * @description 统一收口「何时需要触发自愈重排」「重排时如何区分在途/可补发窗口与超阈值过期（杜绝静默吞提醒）」「停用/重算前如何提取待留存的 MISSED 审计项」，无 Android Framework 依赖，便于纯 JVM 单元测试全覆盖。
 * @author Ahxin
 * @date 2026-12-08
 */
object ScheduleSelfHealPolicy {

    /** 准点闹钟正常在途宽限期：5 秒 */
    const val DEFAULT_GRACE_MS = 5_000L

    /**
     * 判断当前调度状态是否需要触发一次自愈重排；若全部健康则返回 `null` 快速短路。
     */
    fun evaluateSelfHealNeeded(
        enabledTasks: List<CronTaskEntity>,
        nowMillis: Long,
        lastRegisteredAlarmApi: String?,
        exactAlarmGranted: Boolean,
        expiryThresholdMs: Long = TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS,
        graceMs: Long = DEFAULT_GRACE_MS,
        pendingOneShotTriggers: List<Long> = emptyList()
    ): SelfHealReason? {
        if (enabledTasks.isEmpty() && pendingOneShotTriggers.isEmpty()) return null

        if (lastRegisteredAlarmApi.isNullOrBlank() || lastRegisteredAlarmApi == TriggerEnvSnapshot.API_NONE) {
            return SelfHealReason.UNREGISTERED_ALARM_API
        }

        val expectedApi = if (exactAlarmGranted) {
            TriggerEnvSnapshot.API_SET_ALARM_CLOCK
        } else {
            TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE
        }
        if (lastRegisteredAlarmApi != expectedApi) {
            return SelfHealReason.EXACT_PERMISSION_API_MISMATCH
        }

        for (task in enabledTasks) {
            if (task.nextTriggerAt == null) {
                return SelfHealReason.TASK_MISSING_NEXT_TRIGGER
            }
            if (TriggerExpiryPolicy.isExpired(task.nextTriggerAt, nowMillis, expiryThresholdMs)) {
                return SelfHealReason.TASK_EXPIRED_PAST_THRESHOLD
            }
            val snooze = task.snoozedUntil
            if (snooze != null && TriggerExpiryPolicy.isExpired(snooze, nowMillis, expiryThresholdMs)) {
                return SelfHealReason.TASK_EXPIRED_PAST_THRESHOLD
            }
        }

        for (oneShotAt in pendingOneShotTriggers) {
            if (TriggerExpiryPolicy.isExpired(oneShotAt, nowMillis, expiryThresholdMs)) {
                return SelfHealReason.TASK_EXPIRED_PAST_THRESHOLD
            }
        }

        // 仅在精确闹钟授权态下，超过宽限期仍未推进才疑似丢棒并自愈；非精确降级态允许在过期阈值内等待系统批处理，避免反复覆盖 PendingIntent
        if (exactAlarmGranted) {
            val staleCutoff = nowMillis - graceMs.coerceAtLeast(0L)
            for (task in enabledTasks) {
                val next = task.nextTriggerAt
                val snooze = task.snoozedUntil
                if ((next != null && next <= staleCutoff) || (snooze != null && snooze <= staleCutoff)) {
                    return SelfHealReason.TASK_STALE_EXACT_GRACE_EXCEEDED
                }
            }
            for (oneShotAt in pendingOneShotTriggers) {
                if (oneShotAt <= staleCutoff) {
                    return SelfHealReason.TASK_STALE_EXACT_GRACE_EXCEEDED
                }
            }
        }

        return null
    }

    /**
     * 判断本次槽位重排是否必须强制绕过内存差量跳过缓存、直接向系统 AlarmManager 重新注册。
     * 当处于自愈恢复、系统事件强制重排，或首槽已到达/落入在途补发窗口（`<= nowMillis`）时，绝不信任旧内存缓存。
     */
    fun shouldBypassSlotDiffSkip(
        forceReregister: Boolean,
        selfHealReason: SelfHealReason?,
        plannedSlots: List<Long>,
        nowMillis: Long
    ): Boolean {
        if (forceReregister || selfHealReason != null) return true
        val earliest = plannedSlots.firstOrNull() ?: return false
        return earliest <= nowMillis
    }

    /**
     * 对单个计划时间戳进行处置分类：确保 0~过期阈值内的在途/可补发任务绝不被重排静默跳过吞掉。
     */
    fun classifyTriggerTimestamp(
        triggerAtMillis: Long?,
        nowMillis: Long,
        expiryThresholdMs: Long = TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS
    ): TaskScheduleAction = when {
        triggerAtMillis == null -> TaskScheduleAction.INITIALIZE_MISSING
        triggerAtMillis > nowMillis -> TaskScheduleAction.KEEP_FUTURE
        TriggerExpiryPolicy.isExpired(triggerAtMillis, nowMillis, expiryThresholdMs) -> TaskScheduleAction.EXPIRE_AND_ADVANCE
        else -> TaskScheduleAction.KEEP_IN_FLIGHT_OR_DUE
    }

    /**
     * 在停用、重算或系统恢复覆写任务排程之前，提取该任务所有已超过不超发阈值的过期审计项（同时覆盖正常计划与 Snooze）。
     */
    fun buildPendingMissedAudits(
        task: CronTaskEntity,
        nowMillis: Long,
        zoneId: ZoneId,
        policy: ScheduleWindowPolicy,
        expiryThresholdMs: Long = TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS,
        sourcePrefix: String = "排程巡检发现"
    ): List<PendingMissedAudit> {
        if (!task.isEnabled || task.isDeleted) return emptyList()
        val audits = mutableListOf<PendingMissedAudit>()

        val nextNormal = task.nextTriggerAt
        if (nextNormal != null && TriggerExpiryPolicy.isExpired(nextNormal, nowMillis, expiryThresholdMs)) {
            val missedCycles = MissedCycleEstimator.estimateMissedCycles(
                cronExpr = task.cronExpr,
                firstMissedAtMillis = nextNormal,
                nowMillis = nowMillis,
                zoneId = zoneId,
                bypassDnd = task.bypassDnd,
                policy = policy
            )
            val note = MissedCycleEstimator.formatMissedDetailNote(
                firstMissedAtMillis = nextNormal,
                nowMillis = nowMillis,
                missedCycles = missedCycles,
                zoneId = zoneId,
                sourcePrefix = sourcePrefix,
                isSnooze = false
            )
            audits.add(
                PendingMissedAudit(
                    taskId = task.id,
                    taskTitle = task.title,
                    scheduledAt = nextNormal,
                    detailNote = note,
                    isSnooze = false
                )
            )
        }

        val snooze = task.snoozedUntil
        if (snooze != null && TriggerExpiryPolicy.isExpired(snooze, nowMillis, expiryThresholdMs)) {
            val note = MissedCycleEstimator.formatMissedDetailNote(
                firstMissedAtMillis = snooze,
                nowMillis = nowMillis,
                missedCycles = 1,
                zoneId = zoneId,
                sourcePrefix = sourcePrefix,
                isSnooze = true
            )
            audits.add(
                PendingMissedAudit(
                    taskId = task.id,
                    taskTitle = task.title,
                    scheduledAt = snooze,
                    detailNote = note,
                    isSnooze = true
                )
            )
        }

        return audits
    }

    /**
     * 为已超过动态不超发阈值的单次待办提醒构建 MISSED 审计记录描述。
     */
    fun buildPendingTodoMissedAudit(
        todo: TodoItemEntity,
        nowMillis: Long,
        zoneId: ZoneId,
        expiryThresholdMs: Long = TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS,
        sourcePrefix: String = "排程巡检发现"
    ): PendingMissedAudit? {
        val scheduled = todo.effectivePendingTriggerAt() ?: return null
        if (!TriggerExpiryPolicy.isExpired(scheduled, nowMillis, expiryThresholdMs)) return null
        val note = MissedCycleEstimator.formatMissedDetailNote(
            firstMissedAtMillis = scheduled,
            nowMillis = nowMillis,
            missedCycles = 1,
            zoneId = zoneId,
            sourcePrefix = sourcePrefix,
            isSnooze = false
        )
        return PendingMissedAudit(
            taskId = todo.id,
            taskTitle = "[待办] ${todo.title}",
            scheduledAt = scheduled,
            detailNote = note,
            isSnooze = false
        )
    }
}
