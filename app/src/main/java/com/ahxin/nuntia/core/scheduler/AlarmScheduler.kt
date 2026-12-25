package com.ahxin.nuntia.core.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.ahxin.nuntia.MainActivity
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.cron.CronTriggerCalculator
import com.ahxin.nuntia.core.database.CronTaskDao
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.ReminderLogResult
import com.ahxin.nuntia.core.database.ReminderSourceType
import com.ahxin.nuntia.core.database.TodoDao
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 全局 4 槽滚动预埋闹钟调度器与自愈审计引擎（Multi-Slot Rolling Dispatcher）。
 *
 * @description 全局统一采用最高优先级 AlarmManager.setAlarmClock() 硬件 RTC 唤醒穿透 Doze 与国产 ROM 后台冻结（仅在撤回精确闹钟权限时自动降级 setAndAllowWhileIdle()）；通过 AlarmSlotPlanner 滚动预埋未来最多 4 个去重触发槽位（含差量跳过减少 IPC 频率），内部以协程 Mutex 串行化重排并同步原生 JobScheduler 周期巡检看门狗，严格保护在途任务不被静默吞掉。
 * @author Ahxin
 * @date 2026-11-24
 */
class AlarmScheduler(
    private val context: Context,
    private val taskDao: CronTaskDao,
    private val todoDao: TodoDao,
    private val prefsRepo: UserPreferencesRepository,
    private val clock: NuntiaClock,
    private val logRepository: LogRepository
) : AlarmRescheduler {

    companion object {
        const val REQUEST_CODE_TEST_ALARM = 9000
        const val REQUEST_CODE_ALARM_SLOT_BASE = 9001
        const val REQUEST_CODE_NEXT_ALARM = REQUEST_CODE_ALARM_SLOT_BASE
        const val MAX_ALARM_SLOTS = AlarmSlotPlanner.DEFAULT_MAX_SLOTS
        private const val REQUEST_CODE_SHOW_INTENT = 9100
        const val BATCH_WINDOW_MS = 1_000L
        /** 在途逾期任务重挂系统 AlarmManager 时的最小未来触发偏移，确保各厂商 ROM 立即唤醒交付 */
        private const val MIN_FUTURE_TRIGGER_OFFSET_MS = 250L

        /**
         * 最近一次成功向 AlarmManager 注册主闹钟时实际调用的系统 API 名称（用于导出体检头与巡检日志对照）。
         */
        @Volatile
        var lastRegisteredAlarmApi: String? = null
            internal set
    }

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val rescheduleMutex = Mutex()

    @Volatile
    private var lastRegisteredSlots: List<Long> = emptyList()

    @Volatile
    private var lastRegisteredExactGranted: Boolean? = null

    /**
     * 当 AlarmReceiver 收到任意系统闹钟广播时立即调用，标记系统已消费槽位，防止后续重排误走差量跳过。
     */
    fun onAlarmSlotConsumed() {
        lastRegisteredSlots = emptyList()
    }

    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    override fun isInexactFallbackActive(): Boolean = !canScheduleExactAlarms()

    override suspend fun rescheduleNext() {
        rescheduleNext(syncDaemonNotification = true, forceReregister = false)
    }

    override suspend fun inspectUpcomingSlots(): List<PlannedAlarmSlot> {
        return rescheduleMutex.withLock {
            computeUpcomingSlotDetailsUnlocked()
        }
    }

    override suspend fun forceRescheduleAndInspectSlots(): List<PlannedAlarmSlot> {
        rescheduleNext(syncDaemonNotification = true, forceReregister = true)
        return rescheduleMutex.withLock {
            computeUpcomingSlotDetailsUnlocked()
        }
    }

    private suspend fun computeUpcomingSlotDetailsUnlocked(): List<PlannedAlarmSlot> {
        val now = clock.nowMillis()
        val prefs = prefsRepo.getSnapshot()
        val policy = prefs.toScheduleWindowPolicy(now)
        val zone = clock.currentZoneId()
        val enabledTasks = taskDao.getEnabledTasks()
        val pendingTodos = todoDao.getPendingReminderTodos()
        return AlarmSlotPlanner.planUpcomingSlotDetails(
            tasks = enabledTasks,
            todos = pendingTodos,
            nowMillis = now,
            zoneId = zone,
            policy = policy,
            maxSlots = MAX_ALARM_SLOTS
        )
    }

    override suspend fun rescheduleIfStaleOrUnregistered(graceMs: Long): Boolean {
        return rescheduleIfStaleOrUnregistered(
            graceMs = graceMs,
            syncDaemonNotification = true
        )
    }

    suspend fun rescheduleIfStaleOrUnregistered(
        graceMs: Long = ScheduleSelfHealPolicy.DEFAULT_GRACE_MS,
        syncDaemonNotification: Boolean = true,
        auditDispatchPath: String = TriggerEnvSnapshot.DISPATCH_RESCHEDULE_AUDIT,
        auditDeliveryApi: String = TriggerEnvSnapshot.DELIVERY_RESCHEDULE_AUDIT
    ): Boolean {
        var shouldSyncDaemon = false
        val healed = rescheduleMutex.withLock {
            val enabledTasks = taskDao.getEnabledTasks()
            val pendingTodos = todoDao.getPendingReminderTodos()
            if (enabledTasks.isEmpty() && pendingTodos.isEmpty()) {
                if (lastRegisteredAlarmApi != null || lastRegisteredSlots.isNotEmpty()) {
                    cancelAllAlarmSlots()
                }
                ScheduleWatchdogScheduler.sync(context, hasEnabledTasks = false)
                return@withLock false
            }

            val now = clock.nowMillis()
            val exactGranted = canScheduleExactAlarms()
            val expiryThresholdMs = TriggerExpiryPolicy.thresholdFor(
                actualAlarmApi = lastRegisteredAlarmApi,
                exactAlarmGranted = exactGranted
            )
            val pendingTodoTimes = pendingTodos.mapNotNull { it.effectivePendingTriggerAt() }
            val selfHealReason = ScheduleSelfHealPolicy.evaluateSelfHealNeeded(
                enabledTasks = enabledTasks,
                nowMillis = now,
                lastRegisteredAlarmApi = lastRegisteredAlarmApi,
                exactAlarmGranted = exactGranted,
                expiryThresholdMs = expiryThresholdMs,
                graceMs = graceMs,
                pendingOneShotTriggers = pendingTodoTimes
            )
            if (selfHealReason == null) {
                ScheduleWatchdogScheduler.sync(context, hasEnabledTasks = true)
                return@withLock false
            }

            shouldSyncDaemon = rescheduleNextUnlocked(
                syncDaemonNotification = syncDaemonNotification,
                auditDispatchPath = auditDispatchPath,
                auditDeliveryApi = auditDeliveryApi,
                preloadedEnabledTasks = enabledTasks,
                preloadedPendingTodos = pendingTodos,
                forceReregister = true,
                selfHealReason = selfHealReason
            )
            true
        }

        if (shouldSyncDaemon) {
            syncDaemonSafely()
        }
        return healed
    }

    suspend fun rescheduleNext(
        syncDaemonNotification: Boolean,
        auditDispatchPath: String = TriggerEnvSnapshot.DISPATCH_RESCHEDULE_AUDIT,
        auditDeliveryApi: String = TriggerEnvSnapshot.DELIVERY_RESCHEDULE_AUDIT,
        forceReregister: Boolean = false
    ) {
        val shouldSyncDaemon = rescheduleMutex.withLock {
            rescheduleNextUnlocked(
                syncDaemonNotification = syncDaemonNotification,
                auditDispatchPath = auditDispatchPath,
                auditDeliveryApi = auditDeliveryApi,
                forceReregister = forceReregister
            )
        }
        if (shouldSyncDaemon) {
            syncDaemonSafely()
        }
    }

    private suspend fun rescheduleNextUnlocked(
        syncDaemonNotification: Boolean,
        auditDispatchPath: String,
        auditDeliveryApi: String,
        preloadedEnabledTasks: List<CronTaskEntity>? = null,
        preloadedPendingTodos: List<TodoItemEntity>? = null,
        forceReregister: Boolean = false,
        selfHealReason: SelfHealReason? = null
    ): Boolean {
        val now = clock.nowMillis()
        val prefs = prefsRepo.getSnapshot()
        val policy = prefs.toScheduleWindowPolicy(now)
        val zone = clock.currentZoneId()
        val exactGranted = canScheduleExactAlarms()
        val effectiveAuditApi = TriggerExpiryPolicy.resolveEffectiveAlarmApi(
            actualAlarmApi = lastRegisteredAlarmApi,
            exactAlarmGranted = exactGranted
        )
        val expiryThresholdMs = TriggerExpiryPolicy.thresholdFor(
            actualAlarmApi = lastRegisteredAlarmApi,
            exactAlarmGranted = exactGranted
        )

        val enabledTasks = preloadedEnabledTasks ?: taskDao.getEnabledTasks()
        val pendingTodos = preloadedPendingTodos ?: todoDao.getPendingReminderTodos()
        if (enabledTasks.isEmpty() && pendingTodos.isEmpty()) {
            cancelAllAlarmSlots()
            ScheduleWatchdogScheduler.sync(context, hasEnabledTasks = false)
            return syncDaemonNotification && prefs.keepAliveServiceEnabled
        }

        val updatedTasks = mutableListOf<CronTaskEntity>()
        for (task in enabledTasks) {
            var nextNormal = task.nextTriggerAt
            when (ScheduleSelfHealPolicy.classifyTriggerTimestamp(nextNormal, now, expiryThresholdMs)) {
                TaskScheduleAction.INITIALIZE_MISSING -> {
                    nextNormal = CronTriggerCalculator.computeNextTriggerMillis(
                        cronExpr = task.cronExpr,
                        nowMillis = now,
                        zoneId = zone,
                        bypassDnd = task.bypassDnd,
                        skipNext = task.skipNext,
                        policy = policy
                    )
                    taskDao.updateScheduleState(task.id, nextNormal, task.skipNext, now)
                }
                TaskScheduleAction.EXPIRE_AND_ADVANCE -> {
                    val missedAt = nextNormal!!
                    val missedCycles = MissedCycleEstimator.estimateMissedCycles(
                        cronExpr = task.cronExpr,
                        firstMissedAtMillis = missedAt,
                        nowMillis = now,
                        zoneId = zone,
                        bypassDnd = task.bypassDnd,
                        policy = policy
                    )
                    val detailNote = MissedCycleEstimator.formatMissedDetailNote(
                        firstMissedAtMillis = missedAt,
                        nowMillis = now,
                        missedCycles = missedCycles,
                        zoneId = zone
                    )
                    logRepository.recordLog(
                        taskId = task.id,
                        taskTitle = task.title,
                        scheduledAt = missedAt,
                        triggeredAt = now,
                        result = ReminderLogResult.MISSED,
                        detailNote = detailNote,
                        dispatchPath = auditDispatchPath,
                        actualAlarmApi = lastRegisteredAlarmApi ?: effectiveAuditApi,
                        deliveryApi = auditDeliveryApi
                    )
                    nextNormal = CronTriggerCalculator.computeNextTriggerMillis(
                        cronExpr = task.cronExpr,
                        nowMillis = now,
                        zoneId = zone,
                        bypassDnd = task.bypassDnd,
                        skipNext = task.skipNext,
                        policy = policy
                    )
                    taskDao.updateScheduleState(task.id, nextNormal, task.skipNext, now)
                }
                TaskScheduleAction.KEEP_FUTURE,
                TaskScheduleAction.KEEP_IN_FLIGHT_OR_DUE -> Unit
            }

            val rawSnooze = task.snoozedUntil
            val snoozeAt = when (ScheduleSelfHealPolicy.classifyTriggerTimestamp(rawSnooze, now, expiryThresholdMs)) {
                TaskScheduleAction.INITIALIZE_MISSING -> null
                TaskScheduleAction.EXPIRE_AND_ADVANCE -> {
                    val missedSnooze = rawSnooze!!
                    val detailNote = MissedCycleEstimator.formatMissedDetailNote(
                        firstMissedAtMillis = missedSnooze,
                        nowMillis = now,
                        missedCycles = 1,
                        zoneId = zone,
                        isSnooze = true
                    )
                    logRepository.recordLog(
                        taskId = task.id,
                        taskTitle = task.title,
                        scheduledAt = missedSnooze,
                        triggeredAt = now,
                        result = ReminderLogResult.MISSED,
                        detailNote = detailNote,
                        dispatchPath = auditDispatchPath,
                        actualAlarmApi = lastRegisteredAlarmApi ?: effectiveAuditApi,
                        deliveryApi = auditDeliveryApi
                    )
                    taskDao.updateSnoozeState(task.id, null, 0, now)
                    null
                }
                TaskScheduleAction.KEEP_FUTURE,
                TaskScheduleAction.KEEP_IN_FLIGHT_OR_DUE -> rawSnooze
            }

            updatedTasks.add(
                task.copy(
                    nextTriggerAt = nextNormal,
                    snoozedUntil = snoozeAt
                )
            )
        }

        val activeOneShotTriggers = mutableListOf<Long>()
        for (todo in pendingTodos) {
            val remindAt = todo.effectivePendingTriggerAt() ?: continue
            when (ScheduleSelfHealPolicy.classifyTriggerTimestamp(remindAt, now, expiryThresholdMs)) {
                TaskScheduleAction.INITIALIZE_MISSING -> Unit
                TaskScheduleAction.EXPIRE_AND_ADVANCE -> {
                    val audit = ScheduleSelfHealPolicy.buildPendingTodoMissedAudit(
                        todo = todo,
                        nowMillis = now,
                        zoneId = zone,
                        expiryThresholdMs = expiryThresholdMs
                    )
                    if (audit != null) {
                        logRepository.recordLog(
                            taskId = null,
                            todoId = todo.id,
                            sourceType = ReminderSourceType.TODO_ITEM,
                            taskTitle = audit.taskTitle,
                            scheduledAt = audit.scheduledAt,
                            triggeredAt = now,
                            result = ReminderLogResult.MISSED,
                            detailNote = audit.detailNote,
                            dispatchPath = auditDispatchPath,
                            actualAlarmApi = lastRegisteredAlarmApi ?: effectiveAuditApi,
                            deliveryApi = auditDeliveryApi
                        )
                    }
                    // 标记已过触发点不再重复挂闹钟，但保留 isCompleted=false 使待办在列表中醒目呈现为「已逾期」
                    todoDao.updateReminderFired(todo.id, true, now)
                }
                TaskScheduleAction.KEEP_FUTURE,
                TaskScheduleAction.KEEP_IN_FLIGHT_OR_DUE -> {
                    activeOneShotTriggers.add(remindAt)
                }
            }
        }

        val plannedSlots = AlarmSlotPlanner.planUpcomingSlots(
            tasks = updatedTasks,
            nowMillis = now,
            zoneId = zone,
            policy = policy,
            maxSlots = MAX_ALARM_SLOTS,
            oneShotTriggers = activeOneShotTriggers
        )

        if (plannedSlots.isEmpty()) {
            cancelAllAlarmSlots()
            ScheduleWatchdogScheduler.sync(context, hasEnabledTasks = false)
            return syncDaemonNotification && prefs.keepAliveServiceEnabled
        }

        val bypassDiffSkip = ScheduleSelfHealPolicy.shouldBypassSlotDiffSkip(
            forceReregister = forceReregister,
            selfHealReason = selfHealReason,
            plannedSlots = plannedSlots,
            nowMillis = now
        )
        val slotsUnchanged = !bypassDiffSkip &&
            plannedSlots == lastRegisteredSlots &&
            lastRegisteredExactGranted == exactGranted &&
            lastRegisteredAlarmApi != null

        if (!slotsUnchanged) {
            var primaryRegistered = false
            var allSlotsRegistered = true
            plannedSlots.forEachIndexed { slotIndex, triggerAt ->
                val ok = scheduleSlotInternal(
                    triggerAtMillis = triggerAt,
                    requestCode = REQUEST_CODE_ALARM_SLOT_BASE + slotIndex,
                    exactGranted = exactGranted,
                    slotIndex = slotIndex,
                    testTaskId = null,
                    testTodoId = null
                )
                if (slotIndex == 0) {
                    primaryRegistered = ok
                }
                if (!ok) {
                    allSlotsRegistered = false
                }
            }
            for (unusedIdx in plannedSlots.size until MAX_ALARM_SLOTS) {
                cancelPendingAlarm(REQUEST_CODE_ALARM_SLOT_BASE + unusedIdx)
            }
            // 仅当主槽与所有规划兜底槽全部注册成功时才写入差量缓存，防止副槽失败后永远跳过补挂
            if (primaryRegistered && allSlotsRegistered) {
                lastRegisteredSlots = plannedSlots
                lastRegisteredExactGranted = exactGranted
            } else {
                lastRegisteredSlots = emptyList()
                lastRegisteredExactGranted = null
            }
        }

        ScheduleWatchdogScheduler.sync(context, hasEnabledTasks = true)
        return syncDaemonNotification && prefs.keepAliveServiceEnabled
    }

    private fun syncDaemonSafely() {
        if (!ReminderForegroundService.syncDaemonInProcess()) {
            ReminderForegroundService.syncDaemon(context)
        }
    }

    override fun scheduleTestTrigger(taskId: Long, delayMs: Long): Boolean {
        val triggerAt = clock.nowMillis() + delayMs.coerceAtLeast(1_000L)
        val exactGranted = canScheduleExactAlarms()
        val ok = scheduleSlotInternal(
            triggerAtMillis = triggerAt,
            requestCode = REQUEST_CODE_TEST_ALARM,
            exactGranted = exactGranted,
            slotIndex = null,
            testTaskId = taskId,
            testTodoId = null
        )
        // 测试触发返回值沿用「是否走了精确闹钟」语义，供首页 Snackbar 提示用户是否可能略有延迟
        return ok && exactGranted
    }

    override fun scheduleTodoTestTrigger(todoId: Long, delayMs: Long): Boolean {
        val triggerAt = clock.nowMillis() + delayMs.coerceAtLeast(1_000L)
        val exactGranted = canScheduleExactAlarms()
        val ok = scheduleSlotInternal(
            triggerAtMillis = triggerAt,
            requestCode = REQUEST_CODE_TEST_ALARM,
            exactGranted = exactGranted,
            slotIndex = null,
            testTaskId = null,
            testTodoId = todoId
        )
        return ok && exactGranted
    }

    private fun scheduleSlotInternal(
        triggerAtMillis: Long,
        requestCode: Int,
        exactGranted: Boolean,
        slotIndex: Int?,
        testTaskId: Long?,
        testTodoId: Long?
    ): Boolean {
        val invokedApi = if (exactGranted) {
            TriggerEnvSnapshot.API_SET_ALARM_CLOCK
        } else {
            TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE
        }

        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_ALARM_TRIGGERED
            putExtra(AlarmReceiver.EXTRA_SCHEDULED_AT, triggerAtMillis)
            putExtra(AlarmReceiver.EXTRA_ALARM_API, invokedApi)
            if (slotIndex != null) {
                putExtra(AlarmReceiver.EXTRA_ALARM_SLOT_INDEX, slotIndex)
            }
            if (testTaskId != null) {
                putExtra(AlarmReceiver.EXTRA_TEST_TASK_ID, testTaskId)
            }
            if (testTodoId != null) {
                putExtra(AlarmReceiver.EXTRA_TEST_TODO_ID, testTodoId)
            }
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val osTriggerAt = maxOf(triggerAtMillis, clock.nowMillis() + MIN_FUTURE_TRIGGER_OFFSET_MS)

        if (!exactGranted) {
            val ok = runCatching {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, osTriggerAt, pi)
            }.isSuccess
            if (ok && slotIndex == 0) {
                lastRegisteredAlarmApi = invokedApi
            }
            return ok
        }

        return runCatching {
            val showIntent = PendingIntent.getActivity(
                context,
                REQUEST_CODE_SHOW_INTENT,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(osTriggerAt, showIntent),
                pi
            )
            if (slotIndex == 0) {
                lastRegisteredAlarmApi = invokedApi
            }
            true
        }.getOrDefault(false)
    }

    private fun cancelAllAlarmSlots() {
        lastRegisteredAlarmApi = null
        lastRegisteredSlots = emptyList()
        lastRegisteredExactGranted = null
        for (slotIndex in 0 until MAX_ALARM_SLOTS) {
            cancelPendingAlarm(REQUEST_CODE_ALARM_SLOT_BASE + slotIndex)
        }
    }

    private fun cancelPendingAlarm(requestCode: Int) {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_ALARM_TRIGGERED
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }
}
