package com.ahxin.nuntia.core.diagnostics

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * 提醒触发瞬间的精确权限、底层调用 API 与系统运行环境快照。
 *
 * @description 仅采集 Android 公开标准 API 可 100% 实测的系统权限、应用内开关、实际调用的系统调度/呈递 API（通过 PendingIntent 跨进程存活透传）与触发运行现场（热分发/冷启动、屏幕态、省电/Doze、上次进程退出原因），绝不对厂商私有开关做猜测或造假，确保历史诊断日志高度准确。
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
    val preferAlarmClock: Boolean = true,
    val dndEnabled: Boolean,
    val effectiveScheduleMode: String,
    val dispatchPath: String,
    val screenState: String,
    val powerSaveMode: Boolean,
    val deviceIdleDoze: Boolean,
    val lastProcessExitReason: String? = null,
    val actualAlarmApi: String? = null,
    val taskExpectedApi: String? = null,
    val wakingAlarmAt: Long? = null,
    val deliveryApi: String? = null,
    val alarmSlotIndex: Int? = null,
    val ringerMode: String? = null,
    val alarmVolumePercent: Int? = null,
    val notifVolumePercent: Int? = null,
    val mediaVolumePercent: Int? = null
) {
    fun toJson(): String = json.encodeToString(this)

    fun withDeliveryApi(api: String): TriggerEnvSnapshot = copy(deliveryApi = api)

    /**
     * 生成适合写入 .txt 诊断报告的单行紧凑摘要。
     * 若传入 [taskScheduledAt]，当实际唤醒闹钟原定时间与本任务计划时间不一致（如被前序任务阻塞连带唤醒）时会自动标注批次原定时间。
     */
    fun toCompactSummary(
        taskScheduledAt: Long? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val alarmApiDetail = buildAlarmApiDetail(taskScheduledAt, zoneId)
        val parts = mutableListOf(
            "路径=${formatDispatchApi(dispatchPath)}",
            "唤醒API=$alarmApiDetail"
        )
        if (alarmSlotIndex != null) {
            val slotTag = if (alarmSlotIndex == 0) "#0(主槽)" else "#$alarmSlotIndex(兜底)"
            parts.add("槽位=$slotTag")
        }
        if (!deliveryApi.isNullOrBlank()) {
            parts.add("呈递API=$deliveryApi")
        }
        parts.addAll(
            listOf(
                "调度=${formatScheduleMode(effectiveScheduleMode)}",
                "屏幕=${formatScreenState(screenState)}",
                "通知=${boolText(notifGranted)}(${formatChannelImportance(popupChannelImportance)})",
                "闹钟=${boolText(exactAlarm)}",
                "电池无限制=${boolText(batteryUnrestricted)}",
                "后台受限=${if (backgroundRestricted) "是" else "否"}",
                "待机档=$standbyBucket",
                "悬浮窗=${boolText(overlay)}",
                "全屏=${boolText(fullScreenIntent)}",
                if (preferAlarmClock) {
                    "开关[守护=${boolText(keepAliveEnabled)},免打扰=${boolText(dndEnabled)}]"
                } else {
                    "开关[守护=${boolText(keepAliveEnabled)},强准点=关(历史),免打扰=${boolText(dndEnabled)}]"
                },
                "省电=${boolText(powerSaveMode)}",
                "Doze=${if (deviceIdleDoze) "是" else "否"}"
            )
        )
        buildAudioVolumeSummary()?.let { parts.add("音频=$it") }
        if (!lastProcessExitReason.isNullOrBlank()) {
            parts.add("上次退出=$lastProcessExitReason")
        }
        return parts.joinToString(" | ")
    }

    private fun buildAudioVolumeSummary(): String? {
        val items = mutableListOf<String>()
        if (!ringerMode.isNullOrBlank()) {
            items.add("响铃:${formatRingerMode(ringerMode)}")
        }
        if (alarmVolumePercent != null) items.add("闹钟:${alarmVolumePercent}%")
        if (notifVolumePercent != null) items.add("通知:${notifVolumePercent}%")
        if (mediaVolumePercent != null) items.add("媒体:${mediaVolumePercent}%")
        return if (items.isEmpty()) null else items.joinToString(",")
    }

    private fun buildAlarmApiDetail(taskScheduledAt: Long?, zoneId: ZoneId): String {
        val base = actualAlarmApi ?: "${legacyApiFromScheduleMode(effectiveScheduleMode)}(旧版推算)"
        val notes = mutableListOf<String>()
        if (wakingAlarmAt != null && taskScheduledAt != null && abs(wakingAlarmAt - taskScheduledAt) > 1_000L) {
            val batchTime = Instant.ofEpochMilli(wakingAlarmAt).atZone(zoneId).format(BATCH_TIME_FMT)
            notes.add("批次闹钟=$batchTime")
        }
        if (!taskExpectedApi.isNullOrBlank() && !actualAlarmApi.isNullOrBlank() &&
            actualAlarmApi != API_NONE && taskExpectedApi != actualAlarmApi
        ) {
            notes.add("期望=${shortAlarmApiName(taskExpectedApi)}")
        }
        return if (notes.isEmpty()) base else "$base(${notes.joinToString(",")})"
    }

    /**
     * 生成适合日志详情展开区展示的分行键值对列表。
     */
    fun toDisplayRows(): List<Pair<String, String>> {
        val slotSuffix = alarmSlotIndex?.let { idx ->
            if (idx == 0) " · 槽位 #0(主槽)" else " · 槽位 #$idx(兜底)"
        }.orEmpty()
        val rows = mutableListOf(
            "唤醒与调度" to "${formatDispatchApi(dispatchPath)} · ${shortAlarmApiName(actualAlarmApi) ?: formatScheduleMode(effectiveScheduleMode)}$slotSuffix",
            "屏幕与省电" to "${formatScreenState(screenState)} · 省电${boolText(powerSaveMode)} · Doze${if (deviceIdleDoze) "开启" else "否"}",
            "系统权限" to "通知${boolText(notifGranted)}(${formatChannelImportance(popupChannelImportance)}) · 闹钟${boolText(exactAlarm)} · 悬浮窗${boolText(overlay)} · 全屏${boolText(fullScreenIntent)}",
            "后台保活" to "电池无限制${boolText(batteryUnrestricted)} · 后台受限${if (backgroundRestricted) "是" else "否"} · 待机档 $standbyBucket",
            "应用内开关" to if (preferAlarmClock) {
                "常驻守护${boolText(keepAliveEnabled)} · 免打扰${boolText(dndEnabled)}"
            } else {
                "常驻守护${boolText(keepAliveEnabled)} · 历史强准点关 · 免打扰${boolText(dndEnabled)}"
            }
        )
        if (!deliveryApi.isNullOrBlank()) {
            rows.add(1, "呈递 API" to deliveryApi)
        }
        buildAudioVolumeSummary()?.let { audioSummary ->
            rows.add("系统音量" to audioSummary.replace(",", " · "))
        }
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
        const val DISPATCH_WATCHDOG_RECOVERY = "WATCHDOG_RECOVERY"

        const val SCHEDULE_ALARM_CLOCK = "ALARM_CLOCK"
        const val SCHEDULE_EXACT_IDLE = "EXACT_IDLE"
        const val SCHEDULE_INEXACT_FALLBACK = "INEXACT_FALLBACK"
        const val SCHEDULE_UNKNOWN = "N/A"

        // 实际注册到 AlarmManager 的精确 Android API 标识
        const val API_SET_ALARM_CLOCK = "AlarmManager.setAlarmClock"
        const val API_SET_EXACT_AND_ALLOW_WHILE_IDLE = "AlarmManager.setExactAndAllowWhileIdle"
        const val API_SET_AND_ALLOW_WHILE_IDLE = "AlarmManager.setAndAllowWhileIdle"
        const val API_NONE = "NONE"

        // 触发后实际调用的呈递 / 拦截 API 标识
        const val DELIVERY_WINDOW_MANAGER_OVERLAY = "WindowManager.addView(NativeOverlay)"
        const val DELIVERY_NOTIFICATION_BANNER = "NotificationManager.notify(Banner)"
        const val DELIVERY_NOTIFICATION_LOCKSCREEN_DEGRADED = "NotificationManager.notify(LockscreenDegraded)"
        const val DELIVERY_NOTIFICATION_OVERLAY_DEGRADED = "NotificationManager.notify(OverlayDegraded)"
        const val DELIVERY_NOTIFICATION_QUEUE_DEGRADED = "NotificationManager.notify(QueueDegraded)"
        const val DELIVERY_AUDIO_ONLY = "AudioVibrationEngine(NoUI)"
        const val DELIVERY_FULLSCREEN_INTENT = "NotificationManager.FullScreenIntent"
        const val DELIVERY_FULLSCREEN_ACTIVITY = "FullScreenIntent+startActivity"
        const val DELIVERY_CALL_VIBRATE_BANNER = "Vibrator+NotificationManager(InCall)"
        const val DELIVERY_SKIPPED_IN_CALL = "Skipped(InCall)"
        const val DELIVERY_SKIPPED_EXPIRED = "Skipped(Expired>5m)"
        const val DELIVERY_FGS_BLOCKED = "startForegroundService(Blocked)"
        const val DELIVERY_FGS_BLOCKED_BANNER = "BroadcastReceiver(FallbackBanner)"
        const val DELIVERY_SYSTEM_RECOVERY = "SystemBootReceiver(Reschedule)"
        const val DELIVERY_RESCHEDULE_AUDIT = "AlarmScheduler(Audit)"
        const val DELIVERY_WATCHDOG_AUDIT = "JobScheduler(Watchdog)"
        const val DELIVERY_FAILED = "ExecutionFailed"

        fun deliveryApiForExpiredThreshold(thresholdMs: Long): String {
            val mins = (thresholdMs / 60_000L).coerceAtLeast(1L)
            return "Skipped(Expired>${mins}m)"
        }

        fun deliveryApiForOverlayError(errorType: String): String {
            val clean = errorType.trim().ifBlank { "WindowException" }
            return "NotificationManager.notify(OverlayError:$clean)"
        }

        const val RINGER_NORMAL = "NORMAL"
        const val RINGER_VIBRATE = "VIBRATE"
        const val RINGER_SILENT = "SILENT"

        const val SCREEN_UNLOCKED = "UNLOCKED"
        const val SCREEN_LOCKED_ON = "LOCKED_ON"
        const val SCREEN_OFF = "SCREEN_OFF"

        private val BATCH_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss")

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
            DISPATCH_WATCHDOG_RECOVERY -> "看门狗巡检"
            else -> code
        }

        fun formatDispatchApi(code: String): String = when (code) {
            DISPATCH_HOT -> "热分发(InProcess)"
            DISPATCH_COLD -> "冷启动(startForegroundService)"
            DISPATCH_FGS_BLOCKED -> "冷启动被拦截(startForegroundService)"
            DISPATCH_SYSTEM_RECOVERY -> "系统恢复(SystemBootReceiver)"
            DISPATCH_RESCHEDULE_AUDIT -> "重算巡检(AlarmScheduler)"
            DISPATCH_WATCHDOG_RECOVERY -> "看门狗巡检(JobScheduler)"
            else -> code
        }

        fun shortAlarmApiName(api: String?): String? = when (api) {
            null -> null
            API_SET_ALARM_CLOCK -> "setAlarmClock"
            API_SET_EXACT_AND_ALLOW_WHILE_IDLE -> "setExactAndAllowWhileIdle"
            API_SET_AND_ALLOW_WHILE_IDLE -> "setAndAllowWhileIdle"
            API_NONE -> "无闹钟"
            else -> api.substringAfterLast('.')
        }

        fun scheduleModeFromApi(api: String?): String? = when (api) {
            API_SET_ALARM_CLOCK -> SCHEDULE_ALARM_CLOCK
            API_SET_EXACT_AND_ALLOW_WHILE_IDLE -> SCHEDULE_EXACT_IDLE
            API_SET_AND_ALLOW_WHILE_IDLE -> SCHEDULE_INEXACT_FALLBACK
            else -> null
        }

        fun legacyApiFromScheduleMode(mode: String): String = when (mode) {
            SCHEDULE_ALARM_CLOCK -> API_SET_ALARM_CLOCK
            SCHEDULE_EXACT_IDLE -> API_SET_EXACT_AND_ALLOW_WHILE_IDLE
            SCHEDULE_INEXACT_FALLBACK -> API_SET_AND_ALLOW_WHILE_IDLE
            else -> API_NONE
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

        fun formatRingerMode(code: String): String = when (code) {
            RINGER_NORMAL -> "正常"
            RINGER_VIBRATE -> "震动"
            RINGER_SILENT -> "静音"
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
