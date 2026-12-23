package com.ahxin.nuntia.core.scheduler

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ahxin.nuntia.core.audio.AudioVibrationEngine
import com.ahxin.nuntia.core.audio.CallStateDetector
import com.ahxin.nuntia.core.audio.NotificationHelper
import com.ahxin.nuntia.core.audio.VibratorCompat
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.cron.CronTriggerCalculator
import com.ahxin.nuntia.core.database.CallConflictPolicy
import com.ahxin.nuntia.core.database.CronTaskDao
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.PopupDismissMode
import com.ahxin.nuntia.core.database.ReminderLogResult
import com.ahxin.nuntia.core.database.ReminderSourceType
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.TodoDao
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.database.TodoRepository
import com.ahxin.nuntia.core.database.VibrationPattern
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshotCollector
import com.ahxin.nuntia.feature.cron.reminder.OverlayPopupManager
import com.ahxin.nuntia.feature.cron.reminder.OverlayShowResult
import com.ahxin.nuntia.feature.cron.reminder.ReminderAlertActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.inject
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Nuntia 常驻后台守护与定时提醒执行前台服务（支持进程内热分发）。
 *
 * @description 采用「同进程常驻守护（START_STICKY + 稳定 specialUse 前台类型）+ AlarmManager setAlarmClock() 硬件唤醒 + 进程内热分发」架构：
 * 1. 待机态：通知栏常驻展示「Nuntia 后台运行中 / 下次：XX」，空闲 0% CPU 且不持 WakeLock；
 * 2. 触发态：AlarmReceiver 优先通过进程内引用热调用，避免后台重复拉起 FGS 或切换前台类型触发 Android 14–17 拦截；
 * 3. 执行态：严格遵循先续订（maxOf(now, scheduled) 防重发）、后执行，并具备 45s 看门狗与异常恢复兜底，结束后立即释放 WakeLock 并恢复常驻通知。
 * @author Ahxin
 * @date 2026-11-24
 */
class ReminderForegroundService : Service() {

    companion object {
        const val ACTION_SYNC_DAEMON = "com.ahxin.nuntia.service.SYNC_DAEMON"
        const val ACTION_STOP_DAEMON = "com.ahxin.nuntia.service.STOP_DAEMON"
        const val ACTION_TRIGGER_DUE = "com.ahxin.nuntia.service.TRIGGER_DUE"
        const val ACTION_DISMISS = "com.ahxin.nuntia.service.DISMISS"
        const val ACTION_SNOOZE = "com.ahxin.nuntia.service.SNOOZE"
        const val ACTION_MUTE_AUDIO = "com.ahxin.nuntia.service.MUTE_AUDIO"
        const val ACTION_OVERLAY_EARLY_DISMISS = "com.ahxin.nuntia.service.OVERLAY_EARLY_DISMISS"
        const val ACTION_COMPLETE_TODO = "com.ahxin.nuntia.service.COMPLETE_TODO"

        const val EXTRA_SCHEDULED_AT = "extra_scheduled_at"
        const val EXTRA_TEST_TASK_ID = "extra_test_task_id"
        const val EXTRA_TEST_TODO_ID = "extra_test_todo_id"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_TODO_ID = "extra_todo_id"
        const val EXTRA_DISPATCH_PATH = "extra_dispatch_path"
        const val EXTRA_ALARM_API = "extra_alarm_api"
        const val EXTRA_ALARM_SLOT_INDEX = "extra_alarm_slot_index"

        private const val DUE_TOLERANCE_MS = 1_500L
        private const val WAKE_LOCK_TIMEOUT_MS = 10L * 60L * 1000L
        private const val FINITE_EXECUTION_WATCHDOG_MS = 45_000L
        private const val QUEUE_GAP_MS = 1_000L

        private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
        private val DATE_TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm")

        @Volatile
        private var activeInstance: ReminderForegroundService? = null

        /**
         * 若守护服务已在进程中运行，直接进程内热分发闹钟触发，规避 AMS 后台启动前台服务拦截。
         */
        fun dispatchAlarmIfAlive(
            scheduledAt: Long,
            testTaskId: Long?,
            alarmApi: String? = null,
            alarmSlotIndex: Int? = null,
            testTodoId: Long? = null
        ): Boolean {
            val instance = activeInstance ?: return false
            instance.onHotAlarmTrigger(scheduledAt, testTaskId, TriggerEnvSnapshot.DISPATCH_HOT, alarmApi, alarmSlotIndex, testTodoId)
            return true
        }

        fun dispatchDismissIfAlive(): Boolean {
            val instance = activeInstance ?: return false
            instance.requestDismissActiveAlert()
            return true
        }

        fun dispatchSnoozeIfAlive(): Boolean {
            val instance = activeInstance ?: return false
            instance.requestSnoozeActiveAlert()
            return true
        }

        fun dispatchMuteIfAlive(): Boolean {
            val instance = activeInstance ?: return false
            instance.requestMuteActiveAudio()
            return true
        }

        fun dispatchCompleteActiveTodoIfAlive(): Boolean {
            val instance = activeInstance ?: return false
            instance.requestCompleteActiveTodo(targetTodoId = null)
            return true
        }

        fun dispatchCompleteTodoIfAlive(todoId: Long): Boolean {
            val instance = activeInstance ?: return false
            return instance.requestCompleteActiveTodoIfMatching(todoId)
        }

        /**
         * 若守护服务已在进程中运行，直接刷新常驻通知文案，不重复调用 startForegroundService。
         */
        fun syncDaemonInProcess(): Boolean {
            val instance = activeInstance ?: return false
            instance.onHotSyncDaemon()
            return true
        }

        fun syncDaemon(context: Context) {
            if (syncDaemonInProcess()) return
            val intent = Intent(context, ReminderForegroundService::class.java).apply {
                action = ACTION_SYNC_DAEMON
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stopDaemon(context: Context) {
            val intent = Intent(context, ReminderForegroundService::class.java).apply {
                action = ACTION_STOP_DAEMON
            }
            runCatching { context.startService(intent) }
        }
    }

    private val taskDao: CronTaskDao by inject()
    private val todoDao: TodoDao by inject()
    private val todoRepository: TodoRepository by inject()
    private val logRepository: LogRepository by inject()
    private val prefsRepo: UserPreferencesRepository by inject()
    private val alarmScheduler: AlarmScheduler by inject()
    private val queueManager: ReminderQueueManager by inject()
    private val audioEngine: AudioVibrationEngine by inject()
    private val vibratorCompat: VibratorCompat by inject()
    private val callStateDetector: CallStateDetector by inject()
    private val notificationHelper: NotificationHelper by inject()
    private val alertStateHolder: ReminderAlertStateHolder by inject()
    private val overlayPopupManager: OverlayPopupManager by inject()
    private val snapshotCollector: TriggerEnvSnapshotCollector by inject()
    private val fallbackDeliverer: FallbackReminderDeliverer by inject()
    private val clock: NuntiaClock by inject()

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val triggerMutex = Mutex()
    private val jobLock = Any()
    private var wakeLock: PowerManager.WakeLock? = null
    private var currentExecutionToken: Long = 0L
    private var currentExecutionJob: Job? = null
    @Volatile
    private var activeTaskEntity: CronTaskEntity? = null
    @Volatile
    private var activeQueuedItem: QueuedReminder? = null
    @Volatile
    private var activeFullscreenDeliveryApi: String? = null
    @Volatile
    private var activeFullscreenDegradedNote: String? = null

    @Volatile
    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 仅在首次冷启动时调用 startForeground 绑定稳定单一前台类型，后续一律只用 notify() 更新文本，杜绝后台类型变更异常
        if (!foregroundStarted) {
            val standingNotif = notificationHelper.buildDaemonNotification("正在同步定时任务状态…")
            if (!startForegroundOnce(standingNotif)) {
                handleStartForegroundRejected(intent)
                return START_NOT_STICKY
            }
        }

        when (intent?.action) {
            null -> {
                AlarmWakeLockBridge.release()
                serviceScope.launch(Dispatchers.IO) {
                    runCatching { alarmScheduler.rescheduleNext(syncDaemonNotification = false) }
                    settleIfIdle()
                }
            }
            ACTION_SYNC_DAEMON -> {
                AlarmWakeLockBridge.release()
                onColdSyncDaemon()
            }
            ACTION_STOP_DAEMON -> {
                AlarmWakeLockBridge.release()
                serviceScope.launch(Dispatchers.IO) {
                    if (queueManager.isIdle()) {
                        releaseWakeLock()
                        foregroundStarted = false
                        ServiceCompat.stopForeground(this@ReminderForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
            ACTION_TRIGGER_DUE -> {
                val scheduledAt = intent.getLongExtra(EXTRA_SCHEDULED_AT, clock.nowMillis())
                val testTaskId = intent.getLongExtra(EXTRA_TEST_TASK_ID, -1L).takeIf { it > 0L }
                val testTodoId = intent.getLongExtra(EXTRA_TEST_TODO_ID, -1L).takeIf { it > 0L }
                val dispatchPath = intent.getStringExtra(EXTRA_DISPATCH_PATH) ?: TriggerEnvSnapshot.DISPATCH_COLD
                val alarmApi = intent.getStringExtra(EXTRA_ALARM_API)
                val alarmSlotIndex = intent.getIntExtra(EXTRA_ALARM_SLOT_INDEX, -1).takeIf { it >= 0 }
                // onHotAlarmTrigger 内部同步获取服务自身 WakeLock 后再释放广播交接锁，确保零空窗
                onHotAlarmTrigger(scheduledAt, testTaskId, dispatchPath, alarmApi, alarmSlotIndex, testTodoId)
                AlarmWakeLockBridge.release()
            }
            ACTION_COMPLETE_TODO -> {
                AlarmWakeLockBridge.release()
                val todoId = intent.getLongExtra(EXTRA_TODO_ID, -1L).takeIf { it > 0L }
                requestCompleteActiveTodo(targetTodoId = todoId)
            }
            ACTION_DISMISS -> {
                AlarmWakeLockBridge.release()
                requestDismissActiveAlert()
            }
            ACTION_SNOOZE -> {
                AlarmWakeLockBridge.release()
                requestSnoozeActiveAlert()
            }
            ACTION_MUTE_AUDIO -> {
                AlarmWakeLockBridge.release()
                requestMuteActiveAudio()
            }
            ACTION_OVERLAY_EARLY_DISMISS -> {
                AlarmWakeLockBridge.release()
                serviceScope.launch(Dispatchers.Main.immediate) {
                    handleOverlayEarlyDismiss(expectedToken = null)
                }
            }
            else -> {
                AlarmWakeLockBridge.release()
                serviceScope.launch(Dispatchers.IO) { settleIfIdle() }
            }
        }
        return START_STICKY
    }

    private fun handleStartForegroundRejected(intent: Intent?) {
        if (intent?.action == ACTION_TRIGGER_DUE) {
            acquireWakeLock()
            AlarmWakeLockBridge.release()
            val scheduledAt = intent.getLongExtra(EXTRA_SCHEDULED_AT, clock.nowMillis())
            val testTaskId = intent.getLongExtra(EXTRA_TEST_TASK_ID, -1L).takeIf { it > 0L }
            val testTodoId = intent.getLongExtra(EXTRA_TEST_TODO_ID, -1L).takeIf { it > 0L }
            val alarmApi = intent.getStringExtra(EXTRA_ALARM_API)
            val alarmSlotIndex = intent.getIntExtra(EXTRA_ALARM_SLOT_INDEX, -1).takeIf { it >= 0 }
            serviceScope.launch(Dispatchers.IO) {
                try {
                    fallbackDeliverer.deliverWhenFgsUnavailable(
                        scheduledAt = scheduledAt,
                        testTaskId = testTaskId,
                        alarmApi = alarmApi,
                        alarmSlotIndex = alarmSlotIndex,
                        reasonSummary = "startForegroundRejected",
                        testTodoId = testTodoId
                    )
                } finally {
                    releaseWakeLock()
                    stopSelf()
                }
            }
        } else {
            AlarmWakeLockBridge.release()
            stopSelf()
        }
    }

    private fun requestDismissActiveAlert() {
        serviceScope.launch(Dispatchers.IO) {
            finishFullscreenAlert(ReminderLogResult.USER_DISMISSED, "用户手动关闭提醒")
        }
    }

    private fun requestSnoozeActiveAlert() {
        serviceScope.launch(Dispatchers.IO) {
            handleSnoozeAction()
        }
    }

    private fun requestMuteActiveAudio() {
        audioEngine.muteAudioOnly()
        alertStateHolder.markMuted()
    }

    private fun requestCompleteActiveTodoIfMatching(todoId: Long): Boolean {
        val current = queueManager.currentActive()
        if (current == null || current.sourceType != ReminderSourceType.TODO_ITEM || current.taskId != todoId) {
            return false
        }
        requestCompleteActiveTodo(targetTodoId = todoId)
        return true
    }

    private fun requestCompleteActiveTodo(targetTodoId: Long?) {
        serviceScope.launch(Dispatchers.IO) {
            handleCompleteTodoAction(targetTodoId = targetTodoId, expectedToken = null)
        }
    }

    private fun onColdSyncDaemon() {
        serviceScope.launch(Dispatchers.IO) {
            if (queueManager.isIdle()) {
                runCatching {
                    alarmScheduler.rescheduleIfStaleOrUnregistered(syncDaemonNotification = false)
                }
                settleIfIdle()
            }
        }
    }

    private fun onHotSyncDaemon() {
        serviceScope.launch(Dispatchers.IO) {
            if (queueManager.isIdle()) {
                settleIfIdle()
            }
        }
    }

    private fun onHotAlarmTrigger(
        scheduledAt: Long,
        testTaskId: Long?,
        dispatchPath: String,
        alarmApi: String?,
        alarmSlotIndex: Int?,
        testTodoId: Long? = null
    ) {
        acquireWakeLock()
        serviceScope.launch(Dispatchers.IO) {
            try {
                triggerMutex.withLock {
                    handleDueTrigger(scheduledAt, testTaskId, dispatchPath, alarmApi, alarmSlotIndex, testTodoId)
                }
            } catch (_: Throwable) {
                settleIfIdle()
            }
        }
    }

    private fun startForegroundOnce(notification: Notification): Boolean {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        return runCatching {
            ServiceCompat.startForeground(this, NotificationHelper.NOTIF_ID_FOREGROUND, notification, type)
            foregroundStarted = true
            true
        }.getOrDefault(false)
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nuntia:ReminderWakeLock").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private data class DueDispatchCandidate(
        val carrierTask: CronTaskEntity,
        val scheduledAt: Long,
        val snapshotJson: String?,
        val sourceType: ReminderSourceType
    )

    private fun logDisplayTitle(rawTitle: String, sourceType: ReminderSourceType): String =
        if (sourceType == ReminderSourceType.TODO_ITEM) "[待办] $rawTitle" else rawTitle

    private suspend fun recordExecutionLog(
        itemId: Long,
        rawTitle: String,
        sourceType: ReminderSourceType,
        scheduledAt: Long,
        triggeredAt: Long,
        result: ReminderLogResult,
        detailNote: String?,
        envSnapshotJson: String?
    ) {
        logRepository.recordLog(
            taskId = if (sourceType == ReminderSourceType.CRON_TASK) itemId else null,
            todoId = if (sourceType == ReminderSourceType.TODO_ITEM) itemId else null,
            sourceType = sourceType,
            taskTitle = logDisplayTitle(rawTitle, sourceType),
            scheduledAt = scheduledAt,
            triggeredAt = triggeredAt,
            result = result,
            detailNote = detailNote,
            envSnapshotJson = envSnapshotJson
        )
    }

    private suspend fun handleDueTrigger(
        fallbackScheduledAt: Long,
        testTaskId: Long?,
        dispatchPath: String,
        alarmApi: String?,
        alarmSlotIndex: Int?,
        testTodoId: Long? = null
    ) {
        val now = clock.nowMillis()
        if (testTodoId != null) {
            val todo = todoDao.getById(testTodoId)
            if (todo != null) {
                val snapshotJson = collectSnapshotJson(dispatchPath, alarmApi, fallbackScheduledAt, alarmSlotIndex)
                enqueueCandidate(
                    carrierTask = todo.toAudioCarrierTask(),
                    sourceType = ReminderSourceType.TODO_ITEM,
                    scheduledAt = fallbackScheduledAt,
                    triggeredAt = now,
                    isTestTrigger = true,
                    dispatchPath = dispatchPath,
                    envSnapshotJson = snapshotJson
                )
            }
            if (queueManager.isIdle()) {
                settleIfIdle()
            }
            return
        }

        if (testTaskId != null) {
            val task = taskDao.getById(testTaskId)
            if (task != null) {
                val snapshotJson = collectSnapshotJson(dispatchPath, alarmApi, fallbackScheduledAt, alarmSlotIndex)
                enqueueCandidate(
                    carrierTask = task,
                    sourceType = ReminderSourceType.CRON_TASK,
                    scheduledAt = fallbackScheduledAt,
                    triggeredAt = now,
                    isTestTrigger = true,
                    dispatchPath = dispatchPath,
                    envSnapshotJson = snapshotJson
                )
            }
            if (queueManager.isIdle()) {
                settleIfIdle()
            }
            return
        }

        val prefs = prefsRepo.getSnapshot()
        val policy = prefs.toScheduleWindowPolicy(now)
        val zone = clock.currentZoneId()
        val enabledTasks = taskDao.getEnabledTasks()
        val pendingTodos = todoDao.getPendingReminderTodos()
        val exactGranted = alarmScheduler.canScheduleExactAlarms()
        val expiryThresholdMs = TriggerExpiryPolicy.thresholdFor(alarmApi, exactGranted)
        val thresholdMins = TriggerExpiryPolicy.thresholdMinutes(expiryThresholdMs)

        val dueEntries = mutableListOf<DueDispatchCandidate>()

        for (task in enabledTasks) {
            val isSnoozeDue = task.snoozedUntil != null && task.snoozedUntil <= now + DUE_TOLERANCE_MS
            val isNormalDue = task.nextTriggerAt != null && task.nextTriggerAt <= now + DUE_TOLERANCE_MS
            if (!isSnoozeDue && !isNormalDue) continue

            val scheduled = if (isSnoozeDue) task.snoozedUntil!! else task.nextTriggerAt!!
            val snapshotJson = collectSnapshotJson(dispatchPath, alarmApi, fallbackScheduledAt, alarmSlotIndex)

            if (isSnoozeDue) {
                taskDao.updateSnoozeState(task.id, null, task.snoozeCount, now)
            }
            if (isNormalDue) {
                val nextTrigger = CronTriggerCalculator.computeNextTriggerMillis(
                    cronExpr = task.cronExpr,
                    nowMillis = now,
                    zoneId = zone,
                    bypassDnd = task.bypassDnd,
                    skipNext = false,
                    policy = policy,
                    scheduledAtMillis = task.nextTriggerAt
                )
                taskDao.updateScheduleState(task.id, nextTrigger, false, now)
            }

            // 超过动态过期阈值（精确态 5m / 非精确降级态 15m）：按不超发策略跳过补发，写入 MISSED 日志并续订下一周期
            if (TriggerExpiryPolicy.isExpired(scheduled, now, expiryThresholdMs)) {
                val delaySec = ((now - scheduled) / 1000L).coerceAtLeast(0L)
                recordExecutionLog(
                    itemId = task.id,
                    rawTitle = task.title,
                    sourceType = ReminderSourceType.CRON_TASK,
                    scheduledAt = scheduled,
                    triggeredAt = now,
                    result = ReminderLogResult.MISSED,
                    detailNote = "延迟超过 ${thresholdMins} 分钟（+${delaySec}s），按不超发策略跳过补发，已自动续订下一周期",
                    envSnapshotJson = attachDeliveryApi(
                        snapshotJson,
                        TriggerEnvSnapshot.deliveryApiForExpiredThreshold(expiryThresholdMs)
                    )
                )
                continue
            }

            dueEntries.add(
                DueDispatchCandidate(
                    carrierTask = task,
                    scheduledAt = scheduled,
                    snapshotJson = snapshotJson,
                    sourceType = ReminderSourceType.CRON_TASK
                )
            )
        }

        val inGlobalPause = policy.globalPauseUntilMillis != null && now < policy.globalPauseUntilMillis
        val inGlobalDnd = policy.dndEnabled && CronTriggerCalculator.isInDnd(
            Instant.ofEpochMilli(now).atZone(zone),
            policy.dndStartMinute,
            policy.dndEndMinute
        )

        for (todo in pendingTodos) {
            val remindAt = todo.effectivePendingTriggerAt() ?: continue
            if (remindAt > now + DUE_TOLERANCE_MS) continue

            val snapshotJson = collectSnapshotJson(dispatchPath, alarmApi, fallbackScheduledAt, alarmSlotIndex)
            // 单次待办先标记已消费触发，避免过去时间戳重复抢占槽位；isCompleted 保持 false 供用户显式完成或显示在已逾期分组
            todoDao.updateReminderFired(todo.id, true, now)

            if (TriggerExpiryPolicy.isExpired(remindAt, now, expiryThresholdMs)) {
                val delaySec = ((now - remindAt) / 1000L).coerceAtLeast(0L)
                recordExecutionLog(
                    itemId = todo.id,
                    rawTitle = todo.title,
                    sourceType = ReminderSourceType.TODO_ITEM,
                    scheduledAt = remindAt,
                    triggeredAt = now,
                    result = ReminderLogResult.MISSED,
                    detailNote = "延迟超过 ${thresholdMins} 分钟（+${delaySec}s），按不超发策略跳过补发，待办已转入逾期清单",
                    envSnapshotJson = attachDeliveryApi(
                        snapshotJson,
                        TriggerEnvSnapshot.deliveryApiForExpiredThreshold(expiryThresholdMs)
                    )
                )
                continue
            }

            if (!todo.bypassDnd && (inGlobalPause || inGlobalDnd)) {
                val reason = if (inGlobalPause) {
                    "全局临时暂停期间降级为留存通知（带一键已完成按钮）"
                } else {
                    "全局睡眠免打扰时段降级为留存通知（带一键已完成按钮）"
                }
                notificationHelper.postReminderBanner(
                    taskId = todo.id,
                    title = todo.title,
                    content = todo.buildSubtaskSummaryText().ifBlank { "单次待办已到期" },
                    timeoutAfterMs = null,
                    sourceType = ReminderSourceType.TODO_ITEM
                )
                recordExecutionLog(
                    itemId = todo.id,
                    rawTitle = todo.title,
                    sourceType = ReminderSourceType.TODO_ITEM,
                    scheduledAt = remindAt,
                    triggeredAt = now,
                    result = ReminderLogResult.DEGRADED,
                    detailNote = reason,
                    envSnapshotJson = attachDeliveryApi(snapshotJson, TriggerEnvSnapshot.DELIVERY_NOTIFICATION_BANNER)
                )
                continue
            }

            dueEntries.add(
                DueDispatchCandidate(
                    carrierTask = todo.toAudioCarrierTask(),
                    scheduledAt = remindAt,
                    snapshotJson = snapshotJson,
                    sourceType = ReminderSourceType.TODO_ITEM
                )
            )
        }

        alarmScheduler.rescheduleNext(syncDaemonNotification = false, forceReregister = true)

        if (dueEntries.isEmpty()) {
            settleIfIdle()
            return
        }

        val sortedBatch = dueEntries.sortedByDescending { candidate ->
            when (candidate.carrierTask.uiMode) {
                ReminderUiMode.FULLSCREEN_FLASH -> 3
                ReminderUiMode.TRANSIENT_OVERLAY -> 2
                ReminderUiMode.NONE -> 1
            }
        }

        for (candidate in sortedBatch) {
            enqueueCandidate(
                carrierTask = candidate.carrierTask,
                sourceType = candidate.sourceType,
                scheduledAt = candidate.scheduledAt,
                triggeredAt = now,
                isTestTrigger = false,
                dispatchPath = dispatchPath,
                envSnapshotJson = candidate.snapshotJson
            )
        }
        if (queueManager.isIdle()) {
            settleIfIdle()
        }
    }

    private suspend fun collectSnapshotJson(
        dispatchPath: String,
        actualAlarmApi: String?,
        wakingAlarmAt: Long?,
        alarmSlotIndex: Int?
    ): String? =
        runCatching {
            snapshotCollector.collect(
                dispatchPath = dispatchPath,
                actualAlarmApi = actualAlarmApi,
                wakingAlarmAt = wakingAlarmAt,
                alarmSlotIndex = alarmSlotIndex
            ).toJson()
        }.getOrNull()

    private fun attachDeliveryApi(snapshotJson: String?, deliveryApi: String): String? {
        if (snapshotJson.isNullOrBlank()) return null
        return TriggerEnvSnapshot.fromJson(snapshotJson)
            ?.withDeliveryApi(deliveryApi)
            ?.toJson()
            ?: snapshotJson
    }

    private suspend fun enqueueCandidate(
        carrierTask: CronTaskEntity,
        sourceType: ReminderSourceType,
        scheduledAt: Long,
        triggeredAt: Long,
        isTestTrigger: Boolean,
        dispatchPath: String,
        envSnapshotJson: String?
    ) {
        val prefs = prefsRepo.getSnapshot()
        if (!isTestTrigger && callStateDetector.isInCallOrCommunication()) {
            when (prefs.callConflictPolicy) {
                CallConflictPolicy.SKIP -> {
                    recordExecutionLog(
                        itemId = carrierTask.id,
                        rawTitle = carrierTask.title,
                        sourceType = sourceType,
                        scheduledAt = scheduledAt,
                        triggeredAt = triggeredAt,
                        result = ReminderLogResult.SKIPPED,
                        detailNote = "通话或语音会议中，按设置静默跳过",
                        envSnapshotJson = attachDeliveryApi(envSnapshotJson, TriggerEnvSnapshot.DELIVERY_SKIPPED_IN_CALL)
                    )
                    return
                }
                CallConflictPolicy.VIBRATE_ONLY -> {
                    vibratorCompat.vibrateOnce(VibrationPattern.SHORT)
                    val summarySuffix = if (carrierTask.content.isBlank()) "" else "：${carrierTask.content}"
                    notificationHelper.postReminderBanner(
                        taskId = carrierTask.id,
                        title = carrierTask.title,
                        content = "通话中降级轻震$summarySuffix",
                        sourceType = sourceType
                    )
                    recordExecutionLog(
                        itemId = carrierTask.id,
                        rawTitle = carrierTask.title,
                        sourceType = sourceType,
                        scheduledAt = scheduledAt,
                        triggeredAt = triggeredAt,
                        result = ReminderLogResult.DEGRADED,
                        detailNote = "通话/会议中自动降级为仅轻震 + 横幅提示",
                        envSnapshotJson = attachDeliveryApi(envSnapshotJson, TriggerEnvSnapshot.DELIVERY_CALL_VIBRATE_BANNER)
                    )
                    return
                }
            }
        }

        val queued = QueuedReminder(
            taskId = carrierTask.id,
            title = carrierTask.title,
            content = carrierTask.content,
            uiMode = carrierTask.uiMode,
            scheduledAt = scheduledAt,
            triggeredAt = triggeredAt,
            isTestTrigger = isTestTrigger,
            dispatchPath = dispatchPath,
            envSnapshotJson = envSnapshotJson,
            sourceType = sourceType
        )

        when (val decision = queueManager.enqueue(queued)) {
            is QueueEnqueueDecision.StartImmediately -> launchQueuedItem(
                ActiveExecutionLease(token = decision.token, item = decision.item)
            )
            is QueueEnqueueDecision.Enqueued -> Unit
            is QueueEnqueueDecision.DowngradeToSilentNotification -> {
                notificationHelper.postReminderBanner(
                    taskId = carrierTask.id,
                    title = carrierTask.title,
                    content = carrierTask.content,
                    sourceType = sourceType
                )
                if (!isTestTrigger) {
                    recordExecutionLog(
                        itemId = carrierTask.id,
                        rawTitle = carrierTask.title,
                        sourceType = sourceType,
                        scheduledAt = scheduledAt,
                        triggeredAt = triggeredAt,
                        result = ReminderLogResult.DEGRADED,
                        detailNote = decision.reason,
                        envSnapshotJson = attachDeliveryApi(envSnapshotJson, TriggerEnvSnapshot.DELIVERY_NOTIFICATION_QUEUE_DEGRADED)
                    )
                }
            }
        }
    }

    private fun bindExecutionJob(token: Long, job: Job) {
        val staleJob = synchronized(jobLock) {
            val prev = if (currentExecutionToken != token) currentExecutionJob else null
            currentExecutionToken = token
            currentExecutionJob = job
            prev
        }
        staleJob?.cancel()
    }

    private fun cancelExecutionJobForToken(token: Long) {
        val target = synchronized(jobLock) {
            if (currentExecutionToken == token) currentExecutionJob else null
        }
        target?.cancel()
    }

    private fun clearAllExecutionJobs() {
        val target = synchronized(jobLock) {
            val job = currentExecutionJob
            currentExecutionJob = null
            currentExecutionToken = 0L
            job
        }
        target?.cancel()
    }

    private fun launchQueuedItem(lease: ActiveExecutionLease) {
        val token = lease.token
        val item = lease.item
        val job = serviceScope.launch(Dispatchers.IO) {
            try {
                val resolvedPair: Pair<CronTaskEntity, List<com.ahxin.nuntia.core.database.TodoSubtask>>? =
                    if (item.sourceType == ReminderSourceType.TODO_ITEM) {
                        val todo = todoDao.getById(item.taskId)
                        if (todo == null || (todo.isCompleted && !item.isTestTrigger)) {
                            null
                        } else {
                            todo.toAudioCarrierTask() to todo.parseSubtasks()
                        }
                    } else {
                        taskDao.getById(item.taskId)?.let { it to emptyList() }
                    }

                if (resolvedPair == null) {
                    val claimed = queueManager.tryClaimActiveCompletion(token)
                    if (claimed != null) {
                        withContext(NonCancellable) {
                            advanceClaimedQueue(claimed.token, withGap = false)
                        }
                    }
                    return@launch
                }

                val (task, todoSubtasks) = resolvedPair
                activeTaskEntity = task
                activeQueuedItem = item

                // 仅原地静默更新守护通知文本，不改变 foregroundServiceType
                if (foregroundStarted) {
                    notificationHelper.updateForegroundNotification(
                        notificationHelper.buildDaemonNotification(subtitle = "正在触发：${task.title}")
                    )
                }

                when (task.uiMode) {
                    ReminderUiMode.NONE -> {
                        var modeAOutcome: Pair<String?, String>? = null
                        val completed = withTimeoutOrNull(FINITE_EXECUTION_WATCHDOG_MS) {
                            modeAOutcome = executeModeA(task, item.sourceType)
                            true
                        }
                        if (completed == null) audioEngine.stopAll()
                        val claimed = queueManager.tryClaimActiveCompletion(token)
                        if (claimed != null) {
                            withContext(NonCancellable) {
                                if (!item.isTestTrigger) {
                                    val outcome = modeAOutcome
                                    val result = if (completed != null && outcome?.first == null) {
                                        ReminderLogResult.AUTO_COMPLETED
                                    } else {
                                        ReminderLogResult.FAILED
                                    }
                                    val note = when {
                                        completed == null -> "模式 A 执行超时已由看门狗安全中止"
                                        outcome?.first != null -> outcome.first!!
                                        else -> "模式 A 提醒完成"
                                    }
                                    val deliveryApi = outcome?.second ?: TriggerEnvSnapshot.DELIVERY_FAILED
                                    recordExecutionLog(
                                        itemId = task.id,
                                        rawTitle = task.title,
                                        sourceType = item.sourceType,
                                        scheduledAt = item.scheduledAt,
                                        triggeredAt = item.triggeredAt,
                                        result = result,
                                        detailNote = note,
                                        envSnapshotJson = attachDeliveryApi(item.envSnapshotJson, deliveryApi)
                                    )
                                }
                                advanceClaimedQueue(claimed.token, withGap = true)
                            }
                        }
                    }
                    ReminderUiMode.TRANSIENT_OVERLAY -> {
                        var modeBOutcome: Triple<String?, String?, String>? = null
                        val completed = withTimeoutOrNull(FINITE_EXECUTION_WATCHDOG_MS) {
                            modeBOutcome = executeModeB(task, token, item.sourceType)
                            true
                        }
                        if (completed == null) {
                            overlayPopupManager.dismiss(animate = false)
                            audioEngine.stopAll()
                        }
                        val claimed = queueManager.tryClaimActiveCompletion(token)
                        if (claimed != null) {
                            withContext(NonCancellable) {
                                val outcome = modeBOutcome
                                if (completed != null && outcome != null) {
                                    recordModeBLog(task, item, outcome.first, outcome.second, outcome.third)
                                } else if (!item.isTestTrigger) {
                                    recordExecutionLog(
                                        itemId = task.id,
                                        rawTitle = task.title,
                                        sourceType = item.sourceType,
                                        scheduledAt = item.scheduledAt,
                                        triggeredAt = item.triggeredAt,
                                        result = ReminderLogResult.FAILED,
                                        detailNote = "模式 B 执行超时已由看门狗安全中止",
                                        envSnapshotJson = attachDeliveryApi(item.envSnapshotJson, TriggerEnvSnapshot.DELIVERY_FAILED)
                                    )
                                }
                                advanceClaimedQueue(claimed.token, withGap = true)
                            }
                        }
                    }
                    ReminderUiMode.FULLSCREEN_FLASH -> {
                        executeModeC(task, item, token, todoSubtasks)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val claimed = queueManager.tryClaimActiveCompletion(token)
                if (claimed != null) {
                    withContext(NonCancellable) {
                        overlayPopupManager.dismiss(animate = false)
                        audioEngine.stopAll()
                        if (!item.isTestTrigger) {
                            runCatching {
                                recordExecutionLog(
                                    itemId = item.taskId,
                                    rawTitle = item.title,
                                    sourceType = item.sourceType,
                                    scheduledAt = item.scheduledAt,
                                    triggeredAt = item.triggeredAt,
                                    result = ReminderLogResult.FAILED,
                                    detailNote = "执行异常已安全恢复：${t.message ?: t.javaClass.simpleName}",
                                    envSnapshotJson = attachDeliveryApi(item.envSnapshotJson, TriggerEnvSnapshot.DELIVERY_FAILED)
                                )
                            }
                        }
                        advanceClaimedQueue(claimed.token, withGap = false)
                    }
                }
            }
        }
        bindExecutionJob(token, job)
    }

    private suspend fun executeModeA(
        task: CronTaskEntity,
        sourceType: ReminderSourceType
    ): Pair<String?, String> {
        // 模式 A 开启通知时：先清旧条 + ROM 缓冲 + 新 ID 弹出顶部横幅，仅保留最新 1 条（待办来源自动附带「✓ 已完成」按钮）
        val deliveryApi = if (task.showSilentNotification) {
            notificationHelper.postReminderBanner(
                taskId = task.id,
                title = task.title,
                content = task.content,
                timeoutAfterMs = null,
                sourceType = sourceType
            )
            TriggerEnvSnapshot.DELIVERY_NOTIFICATION_BANNER
        } else {
            TriggerEnvSnapshot.DELIVERY_AUDIO_ONLY
        }
        val audioDone = CompletableDeferred<String?>()
        audioEngine.startFinite(task) { err -> audioDone.complete(err) }
        val error = audioDone.await()
        return error to deliveryApi
    }

    private suspend fun executeModeB(
        task: CronTaskEntity,
        executionToken: Long,
        sourceType: ReminderSourceType
    ): Triple<String?, String?, String> {
        val motionSpec = com.ahxin.nuntia.ui.theme.NuntiaMotionSpec.fromLevel(prefsRepo.getSnapshot().animationLevel)
        val completeCallback: (() -> Unit)? = if (sourceType == ReminderSourceType.TODO_ITEM) {
            { handleTodoOverlayComplete(expectedToken = executionToken, todoId = task.id) }
        } else {
            null
        }
        val showResult = overlayPopupManager.showOverlay(
            title = task.title,
            content = task.content,
            fadeInMs = motionSpec.overlayFadeInMs,
            onTapDismiss = { handleOverlayEarlyDismiss(expectedToken = executionToken) },
            onCompleteAction = completeCallback
        )

        var degradedNote: String? = null
        val deliveryApi: String
        when (showResult) {
            is OverlayShowResult.Shown -> {
                deliveryApi = TriggerEnvSnapshot.DELIVERY_WINDOW_MANAGER_OVERLAY
            }
            is OverlayShowResult.DegradedLockscreen -> {
                notificationHelper.postReminderBanner(
                    taskId = task.id,
                    title = task.title,
                    content = task.content,
                    timeoutAfterMs = null,
                    sourceType = sourceType
                )
                degradedNote = "锁屏/息屏态不强亮屏，降级为通知提示"
                deliveryApi = TriggerEnvSnapshot.DELIVERY_NOTIFICATION_LOCKSCREEN_DEGRADED
            }
            is OverlayShowResult.DegradedNoPermission -> {
                // 无悬浮窗权限或被系统安全窗口临时屏蔽时，降级横幅留存状态栏（不 3 秒自动撤回），防止安全输入结束后无痕漏看
                notificationHelper.postReminderBanner(
                    taskId = task.id,
                    title = task.title,
                    content = task.content,
                    timeoutAfterMs = null,
                    sourceType = sourceType
                )
                degradedNote = "未授予悬浮窗权限或系统安全窗口临时限制，已降级为留存横幅通知"
                deliveryApi = TriggerEnvSnapshot.DELIVERY_NOTIFICATION_OVERLAY_DEGRADED
            }
            is OverlayShowResult.DegradedWindowError -> {
                notificationHelper.postReminderBanner(
                    taskId = task.id,
                    title = task.title,
                    content = task.content,
                    timeoutAfterMs = null,
                    sourceType = sourceType
                )
                degradedNote = "系统悬浮窗挂载异常（${showResult.errorType}），已降级为留存横幅通知"
                deliveryApi = TriggerEnvSnapshot.deliveryApiForOverlayError(showResult.errorType)
            }
        }

        val audioDone = CompletableDeferred<String?>()
        audioEngine.startFinite(task) { err -> audioDone.complete(err) }

        return if (showResult is OverlayShowResult.Shown) {
            if (task.popupDismissMode == PopupDismissMode.FIXED_DURATION) {
                // 使用结构化子协程绑定定时淡出，确保提前轻触取消当前执行时定时器同步销毁，绝不误关下一条轻弹窗
                val audioError = coroutineScope {
                    val dismissTimer = launch(Dispatchers.Main.immediate) {
                        delay(task.popupDurationMs)
                        overlayPopupManager.dismiss(animate = true)
                    }
                    val err = audioDone.await()
                    dismissTimer.join()
                    err
                }
                overlayPopupManager.dismiss(animate = true)
                Triple(degradedNote, audioError, deliveryApi)
            } else {
                val audioError = audioDone.await()
                delay(1_000L)
                overlayPopupManager.dismiss(animate = true)
                Triple(degradedNote, audioError, deliveryApi)
            }
        } else {
            val audioError = audioDone.await()
            Triple(degradedNote, audioError, deliveryApi)
        }
    }

    private suspend fun recordModeBLog(
        task: CronTaskEntity,
        item: QueuedReminder,
        degradedNote: String?,
        audioError: String?,
        deliveryApi: String
    ) {
        if (item.isTestTrigger) return
        val result = when {
            audioError != null -> ReminderLogResult.FAILED
            degradedNote != null -> ReminderLogResult.DEGRADED
            else -> ReminderLogResult.AUTO_COMPLETED
        }
        recordExecutionLog(
            itemId = task.id,
            rawTitle = task.title,
            sourceType = item.sourceType,
            scheduledAt = item.scheduledAt,
            triggeredAt = item.triggeredAt,
            result = result,
            detailNote = audioError ?: degradedNote ?: "模式 B 原生轻弹窗自动淡出",
            envSnapshotJson = attachDeliveryApi(item.envSnapshotJson, deliveryApi)
        )
    }

    private fun handleOverlayEarlyDismiss(expectedToken: Long?) {
        val claimed = queueManager.tryClaimActiveCompletion(expectedToken) ?: return
        val item = claimed.item
        overlayPopupManager.dismiss(animate = true)
        audioEngine.stopAll()
        cancelExecutionJobForToken(claimed.token)
        serviceScope.launch(Dispatchers.IO) {
            withContext(NonCancellable) {
                if (!item.isTestTrigger) {
                    recordExecutionLog(
                        itemId = item.taskId,
                        rawTitle = item.title,
                        sourceType = item.sourceType,
                        scheduledAt = item.scheduledAt,
                        triggeredAt = item.triggeredAt,
                        result = ReminderLogResult.USER_DISMISSED,
                        detailNote = "轻触模式 B 轻弹窗提前关闭并同步停音",
                        envSnapshotJson = attachDeliveryApi(item.envSnapshotJson, TriggerEnvSnapshot.DELIVERY_WINDOW_MANAGER_OVERLAY)
                    )
                }
                advanceClaimedQueue(claimed.token, withGap = true)
            }
        }
    }

    private fun handleTodoOverlayComplete(expectedToken: Long?, todoId: Long) {
        val claimed = queueManager.tryClaimActiveCompletion(expectedToken) ?: return
        val item = claimed.item
        overlayPopupManager.dismiss(animate = true)
        audioEngine.stopAll()
        cancelExecutionJobForToken(claimed.token)
        serviceScope.launch(Dispatchers.IO) {
            withContext(NonCancellable) {
                todoRepository.completeTodoAndAllSubtasks(todoId)
                if (!item.isTestTrigger) {
                    recordExecutionLog(
                        itemId = item.taskId,
                        rawTitle = item.title,
                        sourceType = ReminderSourceType.TODO_ITEM,
                        scheduledAt = item.scheduledAt,
                        triggeredAt = item.triggeredAt,
                        result = ReminderLogResult.USER_DISMISSED,
                        detailNote = "模式 B 轻弹窗一键标记已完成（含全部子任务）",
                        envSnapshotJson = attachDeliveryApi(item.envSnapshotJson, TriggerEnvSnapshot.DELIVERY_WINDOW_MANAGER_OVERLAY)
                    )
                }
                advanceClaimedQueue(claimed.token, withGap = true)
            }
        }
    }

    private suspend fun executeModeC(
        task: CronTaskEntity,
        item: QueuedReminder,
        executionToken: Long,
        todoSubtasks: List<com.ahxin.nuntia.core.database.TodoSubtask> = emptyList()
    ) {
        val prefs = prefsRepo.getSnapshot()
        val isTodo = item.sourceType == ReminderSourceType.TODO_ITEM
        val canSnooze = !isTodo && task.snoozeCount < task.maxSnoozeCount

        alertStateHolder.show(
            ActiveFullscreenAlert(
                taskId = task.id,
                title = task.title,
                content = task.content,
                startedAtMillis = clock.nowMillis(),
                timeoutDurationMs = task.autoStopTimeoutMs,
                snoozeDurationMs = task.snoozeDurationMs,
                currentSnoozeCount = if (isTodo) 0 else task.snoozeCount,
                maxSnoozeCount = if (isTodo) 0 else task.maxSnoozeCount,
                dismissGestureType = prefs.dismissGestureType,
                reduceFlashMotion = prefs.reduceFlashMotion,
                volumeKeyAction = prefs.volumeKeyAction,
                sourceType = item.sourceType,
                todoSubtasks = todoSubtasks
            )
        )

        activeFullscreenDegradedNote = null
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val canFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            nm.canUseFullScreenIntent()
        } else {
            true
        }
        if (!canFullScreen) {
            activeFullscreenDegradedNote = "未授予全屏通知权限，已降级为高优通知 + 持续响铃"
        }

        audioEngine.startInfinite(task) { err ->
            val current = activeFullscreenDegradedNote
            activeFullscreenDegradedNote = if (current.isNullOrBlank()) err else "$current；$err"
        }

        // 通过独立通知 ID 发送高优 FullScreenIntent 通知，不触碰常驻守护通知类型
        notificationHelper.postFullscreenAlertNotification(
            taskId = task.id,
            title = task.title,
            content = task.content,
            canSnooze = canSnooze,
            sourceType = item.sourceType
        )

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val isUnlockedInteractive = pm.isInteractive && !km.isKeyguardLocked

        var startedDirectActivity = false
        if (isUnlockedInteractive && prefs.allowFullscreenWhenUnlocked && Settings.canDrawOverlays(this)) {
            val alertIntent = Intent(this, ReminderAlertActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(ReminderAlertActivity.EXTRA_TASK_ID, task.id)
            }
            startedDirectActivity = runCatching { startActivity(alertIntent) }.isSuccess
        }

        val modeCDeliveryApi = if (startedDirectActivity) {
            TriggerEnvSnapshot.DELIVERY_FULLSCREEN_ACTIVITY
        } else {
            TriggerEnvSnapshot.DELIVERY_FULLSCREEN_INTENT
        }
        activeFullscreenDeliveryApi = modeCDeliveryApi

        delay(task.autoStopTimeoutMs)
        finishFullscreenAlert(
            result = ReminderLogResult.TIMEOUT,
            note = "响铃达超时阈值自动停止",
            expectedToken = executionToken
        )
    }

    private fun mergeModeCDetailNote(primaryNote: String, degradedNote: String?): String =
        if (degradedNote.isNullOrBlank()) primaryNote else "$primaryNote（$degradedNote）"

    private suspend fun finishFullscreenAlert(
        result: ReminderLogResult,
        note: String,
        expectedToken: Long? = null
    ) {
        val claimed = queueManager.tryClaimActiveCompletion(expectedToken) ?: return
        val item = claimed.item
        val deliveryApi = activeFullscreenDeliveryApi ?: TriggerEnvSnapshot.DELIVERY_FULLSCREEN_INTENT
        val degradedNote = activeFullscreenDegradedNote
        if (expectedToken == null) {
            cancelExecutionJobForToken(claimed.token)
        }
        withContext(NonCancellable) {
            audioEngine.stopAll()
            alertStateHolder.clear()
            notificationHelper.cancelFullscreenAlertNotification()

            if (!item.isTestTrigger) {
                if (item.sourceType == ReminderSourceType.TODO_ITEM) {
                    // 待办强闹钟超时未处理时，不自动勾选完成，留存一条带「✓ 已完成」按钮的通知横幅，并保持列表「已逾期」高亮
                    if (result == ReminderLogResult.TIMEOUT) {
                        notificationHelper.postReminderBanner(
                            taskId = item.taskId,
                            title = item.title,
                            content = item.content.ifBlank { "强提醒已超时停止，完成后请点击下方按钮归档" },
                            timeoutAfterMs = null,
                            sourceType = ReminderSourceType.TODO_ITEM
                        )
                    }
                } else {
                    taskDao.updateSnoozeState(item.taskId, null, 0, clock.nowMillis())
                }
                recordExecutionLog(
                    itemId = item.taskId,
                    rawTitle = item.title,
                    sourceType = item.sourceType,
                    scheduledAt = item.scheduledAt,
                    triggeredAt = item.triggeredAt,
                    result = result,
                    detailNote = mergeModeCDetailNote(note, degradedNote),
                    envSnapshotJson = attachDeliveryApi(item.envSnapshotJson, deliveryApi)
                )
            }
            advanceClaimedQueue(claimed.token, withGap = false)
        }
    }

    private suspend fun handleCompleteTodoAction(
        targetTodoId: Long?,
        expectedToken: Long?
    ) {
        val activePeek = queueManager.currentActive() ?: return
        if (activePeek.sourceType != ReminderSourceType.TODO_ITEM) return
        if (targetTodoId != null && activePeek.taskId != targetTodoId) return

        val claimed = queueManager.tryClaimActiveCompletion(expectedToken) ?: return
        val item = claimed.item
        val deliveryApi = activeFullscreenDeliveryApi ?: when (item.uiMode) {
            ReminderUiMode.TRANSIENT_OVERLAY -> TriggerEnvSnapshot.DELIVERY_WINDOW_MANAGER_OVERLAY
            ReminderUiMode.NONE -> TriggerEnvSnapshot.DELIVERY_NOTIFICATION_BANNER
            ReminderUiMode.FULLSCREEN_FLASH -> TriggerEnvSnapshot.DELIVERY_FULLSCREEN_INTENT
        }
        val degradedNote = activeFullscreenDegradedNote
        cancelExecutionJobForToken(claimed.token)

        withContext(NonCancellable) {
            overlayPopupManager.dismiss(animate = false)
            audioEngine.stopAll()
            alertStateHolder.clear()
            notificationHelper.cancelFullscreenAlertNotification()

            todoRepository.completeTodoAndAllSubtasks(item.taskId)
            if (!item.isTestTrigger) {
                recordExecutionLog(
                    itemId = item.taskId,
                    rawTitle = item.title,
                    sourceType = ReminderSourceType.TODO_ITEM,
                    scheduledAt = item.scheduledAt,
                    triggeredAt = item.triggeredAt,
                    result = ReminderLogResult.USER_DISMISSED,
                    detailNote = mergeModeCDetailNote("待办提醒已一键标记完成（含全部子任务）", degradedNote),
                    envSnapshotJson = attachDeliveryApi(item.envSnapshotJson, deliveryApi)
                )
            }
            advanceClaimedQueue(claimed.token, withGap = false)
        }
    }

    private suspend fun handleSnoozeAction() {
        val activePeek = queueManager.currentActive() ?: return
        if (activePeek.sourceType == ReminderSourceType.TODO_ITEM) return
        val claimed = queueManager.tryClaimActiveCompletion(expectedToken = null) ?: return
        val item = claimed.item
        val taskSnapshot = activeTaskEntity
        val deliveryApi = activeFullscreenDeliveryApi ?: TriggerEnvSnapshot.DELIVERY_FULLSCREEN_INTENT
        val degradedNote = activeFullscreenDegradedNote
        cancelExecutionJobForToken(claimed.token)

        withContext(NonCancellable) {
            audioEngine.stopAll()
            alertStateHolder.clear()
            notificationHelper.cancelFullscreenAlertNotification()

            if (!item.isTestTrigger) {
                val now = clock.nowMillis()
                val refreshed = taskDao.getById(item.taskId) ?: taskSnapshot
                if (refreshed != null) {
                    val decision = SnoozePolicy.evaluateSnooze(
                        nowMillis = now,
                        snoozeDurationMs = refreshed.snoozeDurationMs,
                        currentSnoozeCount = refreshed.snoozeCount,
                        maxSnoozeCount = refreshed.maxSnoozeCount,
                        nextNormalTriggerAt = refreshed.nextTriggerAt
                    )
                    if (!decision.blockedByLimit) {
                        taskDao.updateSnoozeState(
                            id = refreshed.id,
                            snoozedUntil = decision.snoozedUntilMillis,
                            snoozeCount = decision.nextSnoozeCount,
                            updatedAt = now
                        )
                        alarmScheduler.rescheduleNext(syncDaemonNotification = false, forceReregister = true)
                        val note = if (decision.absorbedByNormalSchedule) {
                            "稍后提醒 (${decision.nextSnoozeCount}/${refreshed.maxSnoozeCount})，因 60s 内已有正常周期已自动合并"
                        } else {
                            "稍后提醒 ${refreshed.snoozeDurationMs / 60_000L} 分钟 (${decision.nextSnoozeCount}/${refreshed.maxSnoozeCount})"
                        }
                        logRepository.recordLog(
                            taskId = refreshed.id,
                            taskTitle = refreshed.title,
                            scheduledAt = item.scheduledAt,
                            triggeredAt = item.triggeredAt,
                            result = ReminderLogResult.SNOOZED,
                            detailNote = mergeModeCDetailNote(note, degradedNote),
                            envSnapshotJson = attachDeliveryApi(item.envSnapshotJson, deliveryApi)
                        )
                    } else {
                        taskDao.updateSnoozeState(refreshed.id, null, 0, now)
                        logRepository.recordLog(
                            taskId = refreshed.id,
                            taskTitle = refreshed.title,
                            scheduledAt = item.scheduledAt,
                            triggeredAt = item.triggeredAt,
                            result = ReminderLogResult.USER_DISMISSED,
                            detailNote = mergeModeCDetailNote("已达稍后提醒次数上限，自动关闭提醒", degradedNote),
                            envSnapshotJson = attachDeliveryApi(item.envSnapshotJson, deliveryApi)
                        )
                    }
                }
            }
            advanceClaimedQueue(claimed.token, withGap = false)
        }
    }

    private suspend fun advanceClaimedQueue(claimedToken: Long, withGap: Boolean = false) {
        if (withGap) {
            delay(QUEUE_GAP_MS)
        }
        activeTaskEntity = null
        activeQueuedItem = null
        activeFullscreenDeliveryApi = null
        activeFullscreenDegradedNote = null
        val nextLease = queueManager.completeClaimedAndPollNext(claimedToken)
        if (nextLease != null) {
            launchQueuedItem(nextLease)
        } else {
            settleIfIdle()
        }
    }

    private suspend fun settleIfIdle() {
        if (!queueManager.isIdle()) return
        activeFullscreenDegradedNote = null
        overlayPopupManager.dismiss(animate = false)
        alertStateHolder.clear()
        audioEngine.stopAll()
        notificationHelper.cancelFullscreenAlertNotification()
        releaseWakeLock()

        val prefs = prefsRepo.getSnapshot()
        if (prefs.keepAliveServiceEnabled) {
            val subtitle = buildNextReminderSubtitle()
            val standingNotif = notificationHelper.buildDaemonNotification(subtitle = subtitle)
            if (!foregroundStarted) {
                startForegroundOnce(standingNotif)
            } else {
                notificationHelper.updateForegroundNotification(standingNotif)
            }
        } else {
            foregroundStarted = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun buildNextReminderSubtitle(): String {
        val now = clock.nowMillis()
        val zone = clock.currentZoneId()
        val prefs = prefsRepo.getSnapshot()
        val pauseUntil = prefs.globalPauseUntil?.takeIf { it > now }
        if (pauseUntil != null) {
            val resumeTime = Instant.ofEpochMilli(pauseUntil).atZone(zone).format(TIME_FMT)
            return "全局临时暂停中，预计 $resumeTime 自动恢复"
        }

        val enabledTasks = taskDao.getEnabledTasks()
        val pendingTodos = todoDao.getPendingReminderTodos()
        if (enabledTasks.isEmpty() && pendingTodos.isEmpty()) {
            return "当前暂无待触发的提醒任务"
        }

        val taskCandidates = enabledTasks.mapNotNull { t ->
            t.effectiveNextTriggerAt()?.let { ts -> t.title to ts }
        }
        val todoCandidates = pendingTodos.mapNotNull { td ->
            td.effectivePendingTriggerAt()?.let { ts -> "[待办] ${td.title}" to ts }
        }
        val earliest = (taskCandidates + todoCandidates).minByOrNull { it.second }
            ?: return "共 ${enabledTasks.size + pendingTodos.size} 项提醒已就绪"

        val (nextTitle, triggerAt) = earliest
        val targetZdt = Instant.ofEpochMilli(triggerAt).atZone(zone)
        val today = LocalDate.now(zone)
        val timeText = when (targetZdt.toLocalDate()) {
            today -> targetZdt.format(TIME_FMT)
            today.plusDays(1) -> "明天 ${targetZdt.format(TIME_FMT)}"
            else -> targetZdt.format(DATE_TIME_FMT)
        }
        return "下次：$nextTitle · $timeText"
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        foregroundStarted = false
        activeFullscreenDegradedNote = null
        clearAllExecutionJobs()
        overlayPopupManager.dismiss(animate = false)
        audioEngine.stopAll()
        alertStateHolder.clear()
        queueManager.clear()
        releaseWakeLock()
        AlarmWakeLockBridge.release()
        serviceScope.cancel()
        super.onDestroy()
    }
}
