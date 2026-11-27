package com.ahxin.nuntia.core.diagnostics

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 提醒触发瞬间的精确权限与系统运行环境快照。
 *
 * @description 仅采集 Android 公开标准 API 可 100% 实测的系统权限、应用内开关与触发运行现场（热分发/冷启动、屏幕态、省电/Doze、上次进程退出原因），绝不对厂商私有开关做猜测或造假，确保历史诊断日志高度准确。
 * @author Ahxin
 * @date 2026-11-27
 */
@Serializable
data class TriggerEnvSnapshot(
    val notifGranted: Boolean,
    val popupChannelImportance: Int,
    val exactAlarm: Boolean,
    val batteryUnrestricted: Boolean,
    val backgroundRestricted: Boolean,
    val standbyBucket: String,
    val overlay: Boolean,
    val fullScreenIntent: Boolean,
    val keepAliveEnabled: Boolean,
    val preferAlarmClock: Boolean,
    val dndEnabled: Boolean,
    val effectiveScheduleMode: String,
    val dispatchPath: String,
    val screenState: String,
    val powerSaveMode: Boolean,
    val deviceIdleDoze: Boolean,
    val lastProcessExitReason: String? = null
) {
    fun toJson(): String = json.encodeToString(this)

    /**
     * 生成适合写入 .txt 诊断报告的单行紧凑摘要。
     */
    fun toCompactSummary(): String {
        val parts = mutableListOf(
            "路径=${formatDispatchPath(dispatchPath)}",
            "调度=${formatScheduleMode(effectiveScheduleMode)}",
            "屏幕=${formatScreenState(screenState)}",
            "通知=${boolText(notifGranted)}(${formatChannelImportance(popupChannelImportance)})",
            "闹钟=${boolText(exactAlarm)}",
            "电池无限制=${boolText(batteryUnrestricted)}",
            "后台受限=${if (backgroundRestricted) "是" else "否"}",
            "待机档=$standbyBucket",
            "悬浮窗=${boolText(overlay)}",
            "全屏=${boolText(fullScreenIntent)}",
            "开关[守护=${boolText(keepAliveEnabled)},强准点=${boolText(preferAlarmClock)},免打扰=${boolText(dndEnabled)}]",
            "省电=${boolText(powerSaveMode)}",
            "Doze=${if (deviceIdleDoze) "是" else "否"}"
        )
        if (!lastProcessExitReason.isNullOrBlank()) {
            parts.add("上次退出=$lastProcessExitReason")
        }
        return parts.joinToString(" | ")
    }

    /**
     * 生成适合日志详情展开区展示的分行键值对列表。
     */
    fun toDisplayRows(): List<Pair<String, String>> {
        val rows = mutableListOf(
            "唤醒与调度" to "${formatDispatchPath(dispatchPath)} · ${formatScheduleMode(effectiveScheduleMode)}",
            "屏幕与省电" to "${formatScreenState(screenState)} · 省电${boolText(powerSaveMode)} · Doze${if (deviceIdleDoze) "开启" else "否"}",
            "系统权限" to "通知${boolText(notifGranted)}(${formatChannelImportance(popupChannelImportance)}) · 闹钟${boolText(exactAlarm)} · 悬浮窗${boolText(overlay)} · 全屏${boolText(fullScreenIntent)}",
            "后台保活" to "电池无限制${boolText(batteryUnrestricted)} · 后台受限${if (backgroundRestricted) "是" else "否"} · 待机档 $standbyBucket",
            "应用内开关" to "常驻守护${boolText(keepAliveEnabled)} · 强准点${boolText(preferAlarmClock)} · 免打扰${boolText(dndEnabled)}"
        )
        if (!lastProcessExitReason.isNullOrBlank()) {
            rows.add("上次进程退出" to lastProcessExitReason)
        }
        return rows
    }

    companion object {
        const val DISPATCH_HOT = "HOT"
        const val DISPATCH_COLD = "COLD"
        const val DISPATCH_FGS_BLOCKED = "FGS_BLOCKED"
        const val DISPATCH_SYSTEM_RECOVERY = "SYSTEM_RECOVERY"
        const val DISPATCH_RESCHEDULE_AUDIT = "RESCHEDULE_AUDIT"

        const val SCHEDULE_ALARM_CLOCK = "ALARM_CLOCK"
        const val SCHEDULE_EXACT_IDLE = "EXACT_IDLE"
        const val SCHEDULE_INEXACT_FALLBACK = "INEXACT_FALLBACK"
        const val SCHEDULE_UNKNOWN = "N/A"

        const val SCREEN_UNLOCKED = "UNLOCKED"
        const val SCREEN_LOCKED_ON = "LOCKED_ON"
        const val SCREEN_OFF = "SCREEN_OFF"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun fromJson(raw: String?): TriggerEnvSnapshot? {
            if (raw.isNullOrBlank()) return null
            return runCatching { json.decodeFromString<TriggerEnvSnapshot>(raw) }.getOrNull()
        }

        private fun boolText(value: Boolean): String = if (value) "开" else "关"

        fun formatDispatchPath(code: String): String = when (code) {
            DISPATCH_HOT -> "热分发"
            DISPATCH_COLD -> "冷启动"
            DISPATCH_FGS_BLOCKED -> "冷启动被拦截"
            DISPATCH_SYSTEM_RECOVERY -> "系统恢复"
            DISPATCH_RESCHEDULE_AUDIT -> "重算巡检"
            else -> code
        }

        fun formatScheduleMode(code: String): String = when (code) {
            SCHEDULE_ALARM_CLOCK -> "闹钟级"
            SCHEDULE_EXACT_IDLE -> "省电精确"
            SCHEDULE_INEXACT_FALLBACK -> "降级非精确"
            else -> code
        }

        fun formatScreenState(code: String): String = when (code) {
            SCREEN_UNLOCKED -> "亮屏解锁"
            SCREEN_LOCKED_ON -> "亮屏锁屏"
            SCREEN_OFF -> "息屏"
            else -> code
        }

        fun formatChannelImportance(importance: Int): String = when (importance) {
            0 -> "已屏蔽"
            1 -> "极低"
            2 -> "低优"
            3 -> "默认"
            4, 5 -> "高优横幅"
            else -> "未初始化"
        }
    }
}
