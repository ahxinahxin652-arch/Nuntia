package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.cron.ScheduleWindowPolicy
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmRescheduleSelfHealTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = ZonedDateTime.of(2026, 12, 5, 23, 13, 29, 0, zone).toInstant().toEpochMilli()

    private fun task(
        id: Long = 1L,
        title: String = "20-20-20 护眼提醒",
        cronExpr: String = "*/20 * * * *",
        isEnabled: Boolean = true,
        nextTriggerAt: Long? = now + 600_000L,
        snoozedUntil: Long? = null
    ): CronTaskEntity = CronTaskEntity(
        id = id,
        title = title,
        cronExpr = cronExpr,
        isEnabled = isEnabled,
        nextTriggerAt = nextTriggerAt,
        snoozedUntil = snoozedUntil
    )

    @Test
    fun `no enabled tasks requires no self heal`() {
        val reason = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = emptyList(),
            nowMillis = now,
            lastRegisteredAlarmApi = null,
            exactAlarmGranted = true
        )
        assertNull(reason)
    }

    @Test
    fun `unregistered alarm api after cold restart triggers self heal`() {
        val reason = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = now + 600_000L)),
            nowMillis = now,
            lastRegisteredAlarmApi = null,
            exactAlarmGranted = true
        )
        assertEquals(SelfHealReason.UNREGISTERED_ALARM_API, reason)

        val noneReason = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = now + 600_000L)),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_NONE,
            exactAlarmGranted = true
        )
        assertEquals(SelfHealReason.UNREGISTERED_ALARM_API, noneReason)
    }

    @Test
    fun `exact alarm permission mismatch triggers self heal immediately`() {
        val grantedAgain = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = now + 600_000L)),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE,
            exactAlarmGranted = true
        )
        assertEquals(SelfHealReason.EXACT_PERMISSION_API_MISMATCH, grantedAgain)

        val revoked = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = now + 600_000L)),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            exactAlarmGranted = false
        )
        assertEquals(SelfHealReason.EXACT_PERMISSION_API_MISMATCH, revoked)
    }

    @Test
    fun `missing nextTriggerAt or expired task triggers self heal`() {
        val missing = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = null)),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            exactAlarmGranted = true
        )
        assertEquals(SelfHealReason.TASK_MISSING_NEXT_TRIGGER, missing)

        val expiredNormal = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = now - 6 * 60_000L)),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            exactAlarmGranted = true
        )
        assertEquals(SelfHealReason.TASK_EXPIRED_PAST_THRESHOLD, expiredNormal)

        val expiredSnooze = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = now + 600_000L, snoozedUntil = now - 6 * 60_000L)),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            exactAlarmGranted = true
        )
        assertEquals(SelfHealReason.TASK_EXPIRED_PAST_THRESHOLD, expiredSnooze)
    }

    @Test
    fun `in-flight alarm within grace window does not trigger self heal`() {
        val reason = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = now - 2_000L)),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            exactAlarmGranted = true,
            graceMs = 5_000L
        )
        assertNull(reason)
    }

    @Test
    fun `exact mode overdue past grace window triggers self heal, but inexact mode waits until expiry`() {
        val exactStale = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = now - 10_000L)),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            exactAlarmGranted = true,
            graceMs = 5_000L
        )
        assertEquals(SelfHealReason.TASK_STALE_EXACT_GRACE_EXCEEDED, exactStale)

        // Inexact fallback legitimately delays up to expiry threshold; do not churn PendingIntent!
        val inexactWaiting = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = now - 90_000L)),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE,
            exactAlarmGranted = false,
            graceMs = 5_000L
        )
        assertNull(inexactWaiting)
    }

    @Test
    fun `healthy registered schedule short-circuits cleanly`() {
        val reason = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = listOf(task(nextTriggerAt = now + 120_000L)),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            exactAlarmGranted = true
        )
        assertNull(reason)
    }

    @Test
    fun `classifyTriggerTimestamp preserves 0-to-5m due window instead of silently swallowing`() {
        assertEquals(
            TaskScheduleAction.INITIALIZE_MISSING,
            ScheduleSelfHealPolicy.classifyTriggerTimestamp(null, now)
        )
        assertEquals(
            TaskScheduleAction.KEEP_FUTURE,
            ScheduleSelfHealPolicy.classifyTriggerTimestamp(now + 1_000L, now)
        )
        assertEquals(
            TaskScheduleAction.KEEP_IN_FLIGHT_OR_DUE,
            ScheduleSelfHealPolicy.classifyTriggerTimestamp(now, now)
        )
        assertEquals(
            TaskScheduleAction.KEEP_IN_FLIGHT_OR_DUE,
            ScheduleSelfHealPolicy.classifyTriggerTimestamp(now - 90_000L, now)
        )
        assertEquals(
            TaskScheduleAction.KEEP_IN_FLIGHT_OR_DUE,
            ScheduleSelfHealPolicy.classifyTriggerTimestamp(now - TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS, now)
        )
        assertEquals(
            TaskScheduleAction.EXPIRE_AND_ADVANCE,
            ScheduleSelfHealPolicy.classifyTriggerTimestamp(now - TriggerExpiryPolicy.DEFAULT_EXPIRY_THRESHOLD_MS - 1L, now)
        )
    }

    @Test
    fun `buildPendingMissedAudits captures expired normal and snooze before manual disable overwrites them`() {
        val missedNormal = ZonedDateTime.of(2026, 12, 5, 20, 40, 0, 0, zone).toInstant().toEpochMilli()
        val missedSnooze = ZonedDateTime.of(2026, 12, 5, 22, 50, 0, 0, zone).toInstant().toEpochMilli()

        val audits = ScheduleSelfHealPolicy.buildPendingMissedAudits(
            task = task(nextTriggerAt = missedNormal, snoozedUntil = missedSnooze),
            nowMillis = now,
            zoneId = zone,
            policy = ScheduleWindowPolicy(),
            sourcePrefix = "手动停用任务前巡检发现"
        )
        assertEquals(2, audits.size)
        assertEquals(missedNormal, audits[0].scheduledAt)
        assertTrue(audits[0].detailNote.contains("手动停用任务前巡检发现"))
        assertTrue(audits[0].detailNote.contains("约 8 次"))
        assertEquals(missedSnooze, audits[1].scheduledAt)
        assertTrue(audits[1].detailNote.contains("稍后提醒"))

        // Disabled task or non-expired task produces zero audits
        assertTrue(
            ScheduleSelfHealPolicy.buildPendingMissedAudits(
                task = task(isEnabled = false, nextTriggerAt = missedNormal),
                nowMillis = now,
                zoneId = zone,
                policy = ScheduleWindowPolicy()
            ).isEmpty()
        )
        assertTrue(
            ScheduleSelfHealPolicy.buildPendingMissedAudits(
                task = task(nextTriggerAt = now - 60_000L),
                nowMillis = now,
                zoneId = zone,
                policy = ScheduleWindowPolicy()
            ).isEmpty()
        )
    }

    @Test
    fun `shouldBypassSlotDiffSkip forces AlarmManager registration on self heal, force flag, or overdue primary slot`() {
        val futureSlots = listOf(now + 60_000L, now + 120_000L)
        val overdueInFlightSlots = listOf(now - 6_000L, now + 1_194_000L)

        // Healthy steady-state with future slots can use diff skip
        assertFalse(
            ScheduleSelfHealPolicy.shouldBypassSlotDiffSkip(
                forceReregister = false,
                selfHealReason = null,
                plannedSlots = futureSlots,
                nowMillis = now
            )
        )

        // P0-1 regression: stale exact alarm self-heal must NEVER diff-skip even when plannedSlots match cache
        assertTrue(
            ScheduleSelfHealPolicy.shouldBypassSlotDiffSkip(
                forceReregister = false,
                selfHealReason = SelfHealReason.TASK_STALE_EXACT_GRACE_EXCEEDED,
                plannedSlots = overdueInFlightSlots,
                nowMillis = now
            )
        )

        // Overdue / due primary slot always bypasses diff-skip
        assertTrue(
            ScheduleSelfHealPolicy.shouldBypassSlotDiffSkip(
                forceReregister = false,
                selfHealReason = null,
                plannedSlots = overdueInFlightSlots,
                nowMillis = now
            )
        )

        // Explicit forceReregister (SystemBootReceiver / alarm fired re-arm) always bypasses diff-skip
        assertTrue(
            ScheduleSelfHealPolicy.shouldBypassSlotDiffSkip(
                forceReregister = true,
                selfHealReason = null,
                plannedSlots = futureSlots,
                nowMillis = now
            )
        )
    }

    @Test
    fun `pending one-shot Todo triggers self-heal and generates expired MISSED audit`() {
        // Cold restart with 0 Cron tasks and 1 pending Todo must self-heal
        val coldRestartTodo = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = emptyList(),
            nowMillis = now,
            lastRegisteredAlarmApi = null,
            exactAlarmGranted = true,
            pendingOneShotTriggers = listOf(now + 300_000L)
        )
        assertEquals(SelfHealReason.UNREGISTERED_ALARM_API, coldRestartTodo)

        // Overdue exact Todo past 5s grace triggers stale self-heal
        val staleTodo = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
            enabledTasks = emptyList(),
            nowMillis = now,
            lastRegisteredAlarmApi = TriggerEnvSnapshot.API_SET_ALARM_CLOCK,
            exactAlarmGranted = true,
            graceMs = 5_000L,
            pendingOneShotTriggers = listOf(now - 12_000L)
        )
        assertEquals(SelfHealReason.TASK_STALE_EXACT_GRACE_EXCEEDED, staleTodo)

        // Expired Todo (>5m) generates MISSED audit
        val expiredTodo = com.ahxin.nuntia.core.database.TodoItemEntity(
            id = 7L,
            title = "取身份证",
            reminderAt = now - 8 * 60_000L,
            reminderFired = false,
            isCompleted = false
        )
        val audit = ScheduleSelfHealPolicy.buildPendingTodoMissedAudit(
            todo = expiredTodo,
            nowMillis = now,
            zoneId = zone,
            sourcePrefix = "看门狗巡检发现"
        )
        org.junit.Assert.assertNotNull(audit)
        assertEquals("[待办] 取身份证", audit!!.taskTitle)
        assertEquals(expiredTodo.reminderAt, audit.scheduledAt)
        assertTrue(audit.detailNote.contains("看门狗巡检发现"))
        assertTrue(audit.detailNote.contains("已错过1 次提醒"))
    }
}
