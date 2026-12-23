package com.ahxin.nuntia.core.database

import com.ahxin.nuntia.core.common.AudioFileManager
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.common.backup.BackupManager
import com.ahxin.nuntia.core.common.backup.toEntity
import com.ahxin.nuntia.core.common.backup.toUserPreferences
import com.ahxin.nuntia.core.cron.CronTriggerCalculator
import com.ahxin.nuntia.core.cron.CronValidationResult
import com.ahxin.nuntia.core.cron.CronValidator
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import com.ahxin.nuntia.core.scheduler.AlarmScheduler
import com.ahxin.nuntia.core.scheduler.ScheduleSelfHealPolicy
import com.ahxin.nuntia.core.scheduler.TriggerExpiryPolicy
import kotlinx.coroutines.flow.Flow

/**
 * 定时任务业务数据仓库。
 *
 * @description 封装任务的校验、增删改查、启停与单次跳过、全量排程重算、JSON 导入导出以及孤儿音频回收，每次状态变更后自动驱动全局单一闹钟重调度。
 * @author Ahxin
 * @date 2026-11-24
 */
class TaskRepository(
    private val taskDao: CronTaskDao,
    private val todoDao: TodoDao,
    private val prefsRepo: UserPreferencesRepository,
    private val clock: NuntiaClock,
    private val cronValidator: CronValidator,
    private val audioFileManager: AudioFileManager,
    private val backupManager: BackupManager,
    private val alarmRescheduler: AlarmRescheduler,
    private val logRepository: LogRepository
) {
    fun observeActiveTasks(): Flow<List<CronTaskEntity>> = taskDao.observeActiveTasks()

    suspend fun getById(id: Long): CronTaskEntity? = taskDao.getById(id)

    suspend fun saveTask(rawTask: CronTaskEntity): Result<Long> {
        val normalizedExpr = com.ahxin.nuntia.core.cron.CronParser.normalizeToFiveField(rawTask.cronExpr)
        val validation = cronValidator.validate(normalizedExpr)
        if (validation !is CronValidationResult.Valid) {
            val msg = when (validation) {
                is CronValidationResult.SyntaxError -> validation.message
                is CronValidationResult.Valid -> ""
            }
            return Result.failure(IllegalArgumentException(msg))
        }

        val now = clock.nowMillis()
        val prefs = prefsRepo.getSnapshot()
        val constrained = rawTask.copy(cronExpr = normalizedExpr).enforceConstraints()
        val nextTrigger = if (constrained.isEnabled) {
            CronTriggerCalculator.computeNextTriggerMillis(
                cronExpr = constrained.cronExpr,
                nowMillis = now,
                zoneId = clock.currentZoneId(),
                bypassDnd = constrained.bypassDnd,
                skipNext = constrained.skipNext,
                policy = prefs.toScheduleWindowPolicy(now)
            )
        } else {
            null
        }

        val prepared = constrained.copy(
            nextTriggerAt = nextTrigger,
            updatedAt = now,
            createdAt = if (constrained.id == 0L) now else constrained.createdAt
        )

        val savedId = if (prepared.id == 0L) {
            taskDao.insert(prepared)
        } else {
            taskDao.update(prepared)
            prepared.id
        }

        cleanupOrphanAudio()
        alarmRescheduler.rescheduleNext()
        return Result.success(savedId)
    }

    suspend fun toggleEnabled(taskId: Long, enabled: Boolean) {
        val task = taskDao.getById(taskId) ?: return
        val now = clock.nowMillis()
        val prefs = prefsRepo.getSnapshot()
        val zone = clock.currentZoneId()
        val policy = prefs.toScheduleWindowPolicy(now)

        if (!enabled && task.isEnabled) {
            recordExpiredMissedAudits(
                task = task,
                nowMillis = now,
                zone = zone,
                policy = policy,
                sourcePrefix = "手动停用任务前巡检发现"
            )
        }

        val nextTrigger = if (enabled) {
            CronTriggerCalculator.computeNextTriggerMillis(
                cronExpr = task.cronExpr,
                nowMillis = now,
                zoneId = zone,
                bypassDnd = task.bypassDnd,
                skipNext = false,
                policy = policy
            )
        } else {
            null
        }
        taskDao.setEnabled(taskId, enabled, nextTrigger, now)
        alarmRescheduler.rescheduleNext()
    }

    suspend fun toggleSkipNext(taskId: Long) {
        val task = taskDao.getById(taskId) ?: return
        val now = clock.nowMillis()
        val prefs = prefsRepo.getSnapshot()
        val newSkip = !task.skipNext
        val nextTrigger = if (task.isEnabled) {
            CronTriggerCalculator.computeNextTriggerMillis(
                cronExpr = task.cronExpr,
                nowMillis = now,
                zoneId = clock.currentZoneId(),
                bypassDnd = task.bypassDnd,
                skipNext = newSkip,
                policy = prefs.toScheduleWindowPolicy(now)
            )
        } else {
            null
        }
        taskDao.updateScheduleState(taskId, nextTrigger, newSkip, now)
        alarmRescheduler.rescheduleNext()
    }

    suspend fun deleteTask(taskId: Long) {
        taskDao.softDelete(taskId, clock.nowMillis())
        cleanupOrphanAudio()
        alarmRescheduler.rescheduleNext()
    }

    suspend fun recalculateAllAndReschedule() {
        val now = clock.nowMillis()
        val prefs = prefsRepo.getSnapshot()
        val policy = prefs.toScheduleWindowPolicy(now)
        val zone = clock.currentZoneId()
        val tasks = taskDao.getEnabledTasks()
        for (task in tasks) {
            recordExpiredMissedAudits(
                task = task,
                nowMillis = now,
                zone = zone,
                policy = policy,
                sourcePrefix = "排程全量重算前巡检发现"
            )
            val next = CronTriggerCalculator.computeNextTriggerMillis(
                cronExpr = task.cronExpr,
                nowMillis = now,
                zoneId = zone,
                bypassDnd = task.bypassDnd,
                skipNext = task.skipNext,
                policy = policy
            )
            taskDao.updateScheduleState(task.id, next, task.skipNext, now)
        }
        alarmRescheduler.rescheduleNext()
    }

    private suspend fun recordExpiredMissedAudits(
        task: CronTaskEntity,
        nowMillis: Long,
        zone: java.time.ZoneId,
        policy: com.ahxin.nuntia.core.cron.ScheduleWindowPolicy,
        sourcePrefix: String
    ) {
        val exactGranted = !alarmRescheduler.isInexactFallbackActive()
        val effectiveApi = TriggerExpiryPolicy.resolveEffectiveAlarmApi(
            actualAlarmApi = AlarmScheduler.lastRegisteredAlarmApi,
            exactAlarmGranted = exactGranted
        )
        val expiryThresholdMs = TriggerExpiryPolicy.thresholdFor(
            actualAlarmApi = AlarmScheduler.lastRegisteredAlarmApi,
            exactAlarmGranted = exactGranted
        )
        val audits = ScheduleSelfHealPolicy.buildPendingMissedAudits(
            task = task,
            nowMillis = nowMillis,
            zoneId = zone,
            policy = policy,
            expiryThresholdMs = expiryThresholdMs,
            sourcePrefix = sourcePrefix
        )
        for (audit in audits) {
            logRepository.recordLog(
                taskId = audit.taskId,
                taskTitle = audit.taskTitle,
                scheduledAt = audit.scheduledAt,
                triggeredAt = nowMillis,
                result = ReminderLogResult.MISSED,
                detailNote = audit.detailNote,
                dispatchPath = TriggerEnvSnapshot.DISPATCH_RESCHEDULE_AUDIT,
                actualAlarmApi = AlarmScheduler.lastRegisteredAlarmApi ?: effectiveApi,
                deliveryApi = TriggerEnvSnapshot.DELIVERY_RESCHEDULE_AUDIT
            )
        }
    }

    suspend fun exportBackupJson(): String {
        val tasks = taskDao.getAllActiveTasks()
        val todos = todoDao.getAllActiveTodos()
        val prefs = prefsRepo.getSnapshot()
        return backupManager.exportToJson(tasks, prefs, clock.nowMillis(), todos)
    }

    suspend fun importBackupJson(rawJson: String): Result<Int> {
        val payload = backupManager.decodeFromJson(rawJson).getOrElse { return Result.failure(it) }
        val now = clock.nowMillis()
        var importedCount = 0
        for (dto in payload.tasks) {
            val normalizedCron = com.ahxin.nuntia.core.cron.CronParser.normalizeToFiveField(dto.cronExpr)
            if (cronValidator.validate(normalizedCron) !is CronValidationResult.Valid) continue
            val existing = taskDao.getByUuid(dto.uuid)
            val entity = dto.copy(cronExpr = normalizedCron).toEntity(existingId = existing?.id ?: 0L, nowMillis = now)
            if (existing == null) {
                taskDao.insert(entity)
            } else {
                taskDao.update(entity)
            }
            importedCount++
        }
        for (todoDto in payload.todos) {
            if (todoDto.title.isBlank()) continue
            val existingTodo = todoDao.getByUuid(todoDto.uuid)
            val todoEntity = todoDto.toEntity(existingId = existingTodo?.id ?: 0L, nowMillis = now)
            if (existingTodo == null) {
                todoDao.insert(todoEntity)
            } else {
                todoDao.update(todoEntity)
            }
            importedCount++
        }
        payload.preferences?.let {
            prefsRepo.applyRestoredPreferences(it.toUserPreferences())
        }
        recalculateAllAndReschedule()
        return Result.success(importedCount)
    }

    suspend fun cleanupOrphanAudio(): Int {
        val refs = (
            taskDao.getReferencedCustomAudioPaths() +
                todoDao.getReferencedCustomAudioPaths()
            ).toSet()
        return audioFileManager.cleanupOrphans(refs)
    }
}
