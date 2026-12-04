package com.ahxin.nuntia.core.diagnostics

import com.ahxin.nuntia.core.database.ReminderLogEntity
import com.ahxin.nuntia.core.database.ReminderLogResult
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 诊断报告 .txt 文本格式化引擎。
 *
 * @description 纯 Kotlin 格式化器，负责将近 7 日触发日志、统计指标、设备环境头与每条记录当时的精确权限/现场快照渲染为可读、可检索的 UTF-8 诊断报告文本。
 * @author Ahxin
 * @date 2026-11-27
 */
object DiagnosticsReportFormatter {

    private val FULL_TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")
    private val HEADER_TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun format(
        logs: List<ReminderLogEntity>,
        header: DiagnosticsDeviceHeader?,
        exportedAtMillis: Long,
        zoneId: ZoneId
    ): String {
        val sb = StringBuilder()
        val exportTimeStr = Instant.ofEpochMilli(exportedAtMillis).atZone(zoneId).format(HEADER_TS_FMT)

        sb.appendLine("======================================================================")
        sb.appendLine("Nuntia 近 7 日提醒触发与延迟诊断报告")
        sb.appendLine("======================================================================")
        sb.appendLine("导出时间：$exportTimeStr ($zoneId)")

        if (header != null) {
            sb.appendLine("应用版本：v${header.appVersionName} (versionCode=${header.appVersionCode})")
            sb.appendLine("设备型号：${header.deviceManufacturer} ${header.deviceModel} | Android ${header.androidRelease} (API ${header.sdkInt})")
            sb.appendLine("ROM 策略：${header.romStrategyName}")
            sb.appendLine("导出时实时权限：${header.currentSnapshot.toCompactSummary()}")
        }
        sb.appendLine("说明：厂商私有开关（自启动 / 后台弹出界面 / 锁屏显示）无 Android 公开读取接口，日志绝不猜测造假，请结合每条记录的「路径=热分发/冷启动」与「上次退出」综合定位。")
        sb.appendLine()

        // 统计总览
        val normalLogs = logs.filter {
            it.result != ReminderLogResult.MISSED && it.result != ReminderLogResult.SKIPPED
        }
        val sortedDelays = normalLogs.map { it.delayMs }.sorted()
        val avgDelay = if (sortedDelays.isEmpty()) 0L else sortedDelays.sum() / sortedDelays.size
        val p95Delay = if (sortedDelays.isEmpty()) 0L else {
            val idx = ((sortedDelays.size - 1) * 0.95).toInt().coerceIn(0, sortedDelays.lastIndex)
            sortedDelays[idx]
        }
        val maxDelay = sortedDelays.lastOrNull() ?: 0L

        val parsedSnapshots = logs.associate { it.id to TriggerEnvSnapshot.fromJson(it.envSnapshot) }
        val coldCount = parsedSnapshots.values.count {
            it?.dispatchPath == TriggerEnvSnapshot.DISPATCH_COLD ||
                it?.dispatchPath == TriggerEnvSnapshot.DISPATCH_FGS_BLOCKED
        }
        val hotCount = parsedSnapshots.values.count { it?.dispatchPath == TriggerEnvSnapshot.DISPATCH_HOT }
        val apiAlarmClockCount = parsedSnapshots.values.count {
            it?.actualAlarmApi == TriggerEnvSnapshot.API_SET_ALARM_CLOCK
        }
        val apiExactIdleCount = parsedSnapshots.values.count {
            it?.actualAlarmApi == TriggerEnvSnapshot.API_SET_EXACT_AND_ALLOW_WHILE_IDLE
        }
        val apiInexactCount = parsedSnapshots.values.count {
            it?.actualAlarmApi == TriggerEnvSnapshot.API_SET_AND_ALLOW_WHILE_IDLE
        }
        val apiUnrecordedCount = parsedSnapshots.values.count {
            it != null && it.actualAlarmApi.isNullOrBlank()
        }

        sb.appendLine("--- 近 7 日统计总览 ---")
        sb.appendLine("记录总数：${logs.size} 条（自动完成 ${logs.count { it.result == ReminderLogResult.AUTO_COMPLETED }} / 用户关闭 ${logs.count { it.result == ReminderLogResult.USER_DISMISSED }} / 降级 ${logs.count { it.result == ReminderLogResult.DEGRADED }} / 错过不超发 ${logs.count { it.result == ReminderLogResult.MISSED }} / 跳过 ${logs.count { it.result == ReminderLogResult.SKIPPED }} / 稍后 ${logs.count { it.result == ReminderLogResult.SNOOZED }} / 超时 ${logs.count { it.result == ReminderLogResult.TIMEOUT }} / 异常 ${logs.count { it.result == ReminderLogResult.FAILED }}）")
        sb.appendLine("正常延迟：均值 ${formatDelay(avgDelay)} | P95 ${formatDelay(p95Delay)} | 最大 ${formatDelay(maxDelay)}")
        sb.appendLine("唤醒统计：热分发 $hotCount 次 | 冷启动/受限 $coldCount 次 | 无快照历史记录 ${parsedSnapshots.values.count { it == null }} 条")
        val apiSummaryParts = mutableListOf(
            "setAlarmClock $apiAlarmClockCount 次",
            "setAndAllowWhileIdle $apiInexactCount 次"
        )
        if (apiExactIdleCount > 0) {
            apiSummaryParts.add(1, "setExactAndAllowWhileIdle $apiExactIdleCount 次(历史)")
        }
        if (apiUnrecordedCount > 0) {
            apiSummaryParts.add("旧版未记API $apiUnrecordedCount 次")
        }
        sb.appendLine("API 统计：${apiSummaryParts.joinToString(" | ")}")
        sb.appendLine()
        sb.appendLine("--- 详细触发日志（按实际触发时间倒序，完整记录） ---")

        if (logs.isEmpty()) {
            sb.appendLine("（近 7 日暂无触发日志）")
            return sb.toString()
        }

        logs.forEachIndexed { index, log ->
            val seq = (index + 1).toString().padStart(3, '0')
            val schedStr = Instant.ofEpochMilli(log.scheduledAt).atZone(zoneId).format(FULL_TS_FMT)
            val trigStr = Instant.ofEpochMilli(log.triggeredAt).atZone(zoneId).format(FULL_TS_FMT)
            sb.appendLine("#$seq | 计划 $schedStr -> 实际 $trigStr (${formatDelay(log.delayMs)}) | [${log.result.name}] ${log.taskTitleSnapshot}")
            if (!log.detailNote.isNullOrBlank()) {
                sb.appendLine("     备注：${log.detailNote}")
            }
            val snap = parsedSnapshots[log.id]
            if (snap != null) {
                sb.appendLine("     现场：${snap.toCompactSummary(taskScheduledAt = log.scheduledAt, zoneId = zoneId)}")
            } else {
                sb.appendLine("     现场：历史版本记录（无触发时权限快照）")
            }
        }
        return sb.toString()
    }

    private fun formatDelay(ms: Long): String = when {
        ms < 1_000L -> "+${ms}ms"
        ms < 60_000L -> String.format(Locale.US, "+%.2fs (%dms)", ms / 1000.0, ms)
        else -> {
            val totalSec = ms / 1000L
            val min = totalSec / 60L
            val sec = totalSec % 60L
            "+${min}m${sec}s (${ms}ms)"
        }
    }
}
