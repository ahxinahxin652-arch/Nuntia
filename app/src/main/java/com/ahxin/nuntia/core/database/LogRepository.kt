package com.ahxin.nuntia.core.database

import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.diagnostics.DiagnosticsReportFormatter
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshotCollector
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class LatencyDiagnostics(
    val avgDelayMs: Long,
    val maxDelayMs: Long,
    val degradedCount: Int,
    val missedCount: Int,
    val totalCount: Int
)

/**
 * 触发日志与近 7 日 ROM 延迟诊断数据仓库。
 *
 * @description 负责写入带精确权限/现场快照的触发结果日志、自动清理超期（30 天）及超量（5000 条）历史记录、聚合近 7 日诊断统计，并生成完整可读的 .txt 诊断报告文本。
 * @author Ahxin
 * @date 2026-11-24
 */
class LogRepository(
    private val logDao: ReminderLogDao,
    private val clock: NuntiaClock,
    private val snapshotCollector: TriggerEnvSnapshotCollector? = null
) {
    companion object {
        private const val RETENTION_DAYS_MS = 30L * 24L * 60L * 60L * 1000L
        private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L
        private const val MAX_LOG_ROWS = 5_000
    }

    fun observeRecentLogs(): Flow<List<ReminderLogEntity>> = logDao.observeRecentLogs(500)

    /**
     * 按页查询近 7 日触发日志（支持按结果筛选，使用 limit + 1 探测是否存在下一页）。
     */
    suspend fun getSevenDayLogsPage(
        filter: ReminderLogResult?,
        offset: Int,
        pageSize: Int = 50
    ): Pair<List<ReminderLogEntity>, Boolean> {
        val since = clock.nowMillis() - SEVEN_DAYS_MS
        val fetchLimit = pageSize + 1
        val rows = if (filter == null) {
            logDao.getLogsSincePaged(since, fetchLimit, offset)
        } else {
            logDao.getLogsSinceByResultPaged(since, filter, fetchLimit, offset)
        }
        val hasMore = rows.size > pageSize
        return rows.take(pageSize) to hasMore
    }

    fun observeSevenDayDiagnostics(): Flow<LatencyDiagnostics> {
        val since = clock.nowMillis() - SEVEN_DAYS_MS
        return logDao.observeLogsSince(since).map { logs ->
            val normalLogs = logs.filter {
                it.result != ReminderLogResult.MISSED && it.result != ReminderLogResult.SKIPPED
            }
            val avg = if (normalLogs.isEmpty()) 0L else normalLogs.sumOf { it.delayMs } / normalLogs.size
            val max = normalLogs.maxOfOrNull { it.delayMs } ?: 0L
            LatencyDiagnostics(
                avgDelayMs = avg,
                maxDelayMs = max,
                degradedCount = logs.count { it.result == ReminderLogResult.DEGRADED },
                missedCount = logs.count { it.result == ReminderLogResult.MISSED },
                totalCount = logs.size
            )
        }
    }

    suspend fun recordLog(
        taskId: Long?,
        taskTitle: String,
        scheduledAt: Long,
        triggeredAt: Long = clock.nowMillis(),
        result: ReminderLogResult,
        detailNote: String? = null,
        envSnapshotJson: String? = null,
        dispatchPath: String? = null,
        actualAlarmApi: String? = null,
        wakingAlarmAt: Long? = null,
        deliveryApi: String? = null,
        alarmSlotIndex: Int? = null,
        todoId: Long? = null,
        sourceType: ReminderSourceType = ReminderSourceType.CRON_TASK
    ) {
        val collector = snapshotCollector
        val resolvedSnapshotJson = envSnapshotJson ?: if (collector != null && dispatchPath != null) {
            runCatching {
                collector.collect(
                    dispatchPath = dispatchPath,
                    actualAlarmApi = actualAlarmApi,
                    wakingAlarmAt = wakingAlarmAt,
                    deliveryApi = deliveryApi,
                    alarmSlotIndex = alarmSlotIndex
                ).toJson()
            }.getOrNull()
        } else {
            null
        }

        logDao.insert(
            ReminderLogEntity(
                taskId = if (sourceType == ReminderSourceType.CRON_TASK) taskId else null,
                taskTitleSnapshot = taskTitle,
                scheduledAt = scheduledAt,
                triggeredAt = triggeredAt,
                result = result,
                detailNote = detailNote,
                envSnapshot = resolvedSnapshotJson,
                todoId = todoId,
                sourceType = sourceType
            )
        )
        // Automatic capacity & retention governance
        logDao.deleteOlderThan(clock.nowMillis() - RETENTION_DAYS_MS)
        logDao.pruneExceedingCount(MAX_LOG_ROWS)
    }

    suspend fun buildDiagnosticsText(): String {
        val now = clock.nowMillis()
        val logs = logDao.getLogsSince(now - SEVEN_DAYS_MS)
        val header = runCatching { snapshotCollector?.collectDeviceHeader() }.getOrNull()
        return DiagnosticsReportFormatter.format(
            logs = logs,
            header = header,
            exportedAtMillis = now,
            zoneId = clock.currentZoneId()
        )
    }

    suspend fun clearAll() {
        logDao.deleteAll()
    }
}
