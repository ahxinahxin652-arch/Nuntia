package com.ahxin.nuntia.core.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import com.ahxin.nuntia.BuildConfig
import com.ahxin.nuntia.core.audio.NotificationHelper
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.rom.RomCompatStrategy
import com.ahxin.nuntia.core.scheduler.AlarmScheduler
import com.ahxin.nuntia.feature.settings.PermissionChecker
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 诊断报告头部设备与基础环境摘要。
 *
 * @description 聚合应用版本、机型与系统信息、命中的 ROM 策略及导出时刻的实时权限体检快照，用于 .txt 诊断报告顶部总览。
 * @author Ahxin
 * @date 2026-11-27
 */
data class DiagnosticsDeviceHeader(
    val appVersionName: String,
    val appVersionCode: Int,
    val deviceManufacturer: String,
    val deviceModel: String,
    val androidRelease: String,
    val sdkInt: Int,
    val romStrategyName: String,
    val currentSnapshot: TriggerEnvSnapshot
)

/**
 * 触发时刻权限与运行环境快照实时采集器。
 *
 * @description 统一通过 Android 标准公开 API 实时读取系统权限、通知渠道实际重要性、后台受限与待机分组、省电/Doze 状态、屏幕状态、应用内开关与上次进程退出原因，避免任何猜测性字段。
 * @author Ahxin
 * @date 2026-11-27
 */
class TriggerEnvSnapshotCollector(
    private val context: Context,
    private val prefsRepo: UserPreferencesRepository,
    private val romStrategy: RomCompatStrategy
) {
    private val exitTimeFmt = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")

    @Volatile
    private var cachedLastExitReason: String? = null

    @Volatile
    private var lastExitLoaded: Boolean = false

    suspend fun collect(
        dispatchPath: String,
        actualAlarmApi: String? = null,
        wakingAlarmAt: Long? = null,
        deliveryApi: String? = null,
        alarmSlotIndex: Int? = null
    ): TriggerEnvSnapshot {
        val perm = PermissionChecker.check(context)
        val prefs = prefsRepo.getSnapshot()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val notificationsEnabled = perm.notificationsGranted && (nm?.areNotificationsEnabled() ?: true)
        val popupImportance = nm?.getNotificationChannel(NotificationHelper.CHANNEL_REMINDER_POPUP)?.importance ?: -1

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val audioMgr = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        val ringerMode = when (audioMgr?.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> TriggerEnvSnapshot.RINGER_NORMAL
            AudioManager.RINGER_MODE_VIBRATE -> TriggerEnvSnapshot.RINGER_VIBRATE
            AudioManager.RINGER_MODE_SILENT -> TriggerEnvSnapshot.RINGER_SILENT
            else -> null
        }
        val alarmVolPct = readStreamVolumePercent(audioMgr, AudioManager.STREAM_ALARM)
        val notifVolPct = readStreamVolumePercent(audioMgr, AudioManager.STREAM_NOTIFICATION)
        val mediaVolPct = readStreamVolumePercent(audioMgr, AudioManager.STREAM_MUSIC)

        val screenState = when {
            pm == null || !pm.isInteractive -> TriggerEnvSnapshot.SCREEN_OFF
            km?.isKeyguardLocked == true -> TriggerEnvSnapshot.SCREEN_LOCKED_ON
            else -> TriggerEnvSnapshot.SCREEN_UNLOCKED
        }

        val backgroundRestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { am?.isBackgroundRestricted ?: false }.getOrDefault(false)
        } else {
            false
        }

        val standbyBucket = readStandbyBucket()

        val taskExpectedMode = if (perm.exactAlarmGranted) {
            TriggerEnvSnapshot.SCHEDULE_ALARM_CLOCK
        } else {
            TriggerEnvSnapshot.SCHEDULE_INEXACT_FALLBACK
        }
        val taskExpectedApi = TriggerEnvSnapshot.legacyApiFromScheduleMode(taskExpectedMode)
        val resolvedActualApi = actualAlarmApi ?: AlarmScheduler.lastRegisteredAlarmApi
        val effectiveScheduleMode = TriggerEnvSnapshot.scheduleModeFromApi(resolvedActualApi) ?: taskExpectedMode

        return TriggerEnvSnapshot(
            notifGranted = notificationsEnabled,
            popupChannelImportance = popupImportance,
            exactAlarm = perm.exactAlarmGranted,
            batteryUnrestricted = perm.batteryUnrestricted,
            backgroundRestricted = backgroundRestricted,
            standbyBucket = standbyBucket,
            overlay = perm.overlayGranted,
            fullScreenIntent = perm.fullScreenIntentGranted,
            keepAliveEnabled = prefs.keepAliveServiceEnabled,
            preferAlarmClock = true,
            dndEnabled = prefs.dndEnabled,
            effectiveScheduleMode = effectiveScheduleMode,
            dispatchPath = dispatchPath,
            screenState = screenState,
            powerSaveMode = pm?.isPowerSaveMode ?: false,
            deviceIdleDoze = pm?.isDeviceIdleMode ?: false,
            lastProcessExitReason = readLastProcessExitReason(am),
            actualAlarmApi = resolvedActualApi,
            taskExpectedApi = if (dispatchPath != "EXPORT_CHECK") taskExpectedApi else null,
            wakingAlarmAt = wakingAlarmAt,
            deliveryApi = deliveryApi,
            alarmSlotIndex = alarmSlotIndex,
            ringerMode = ringerMode,
            alarmVolumePercent = alarmVolPct,
            notifVolumePercent = notifVolPct,
            mediaVolumePercent = mediaVolPct
        )
    }

    private fun readStreamVolumePercent(audioMgr: AudioManager?, streamType: Int): Int? {
        if (audioMgr == null) return null
        return runCatching {
            val max = audioMgr.getStreamMaxVolume(streamType)
            if (max <= 0) return@runCatching null
            val current = audioMgr.getStreamVolume(streamType).coerceIn(0, max)
            ((current * 100.0) / max).toInt().coerceIn(0, 100)
        }.getOrNull()
    }

    suspend fun collectDeviceHeader(): DiagnosticsDeviceHeader {
        val snapshot = collect(
            dispatchPath = "EXPORT_CHECK",
            actualAlarmApi = AlarmScheduler.lastRegisteredAlarmApi ?: TriggerEnvSnapshot.API_NONE
        )
        return DiagnosticsDeviceHeader(
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            deviceManufacturer = Build.MANUFACTURER.orEmpty(),
            deviceModel = Build.MODEL.orEmpty(),
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            romStrategyName = romStrategy.displayName,
            currentSnapshot = snapshot
        )
    }

    private fun readStandbyBucket(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return "UNSUPPORTED"
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return "UNKNOWN"
        val bucket = runCatching { usm.appStandbyBucket }.getOrElse { return "UNKNOWN" }
        return when (bucket) {
            5 -> "EXEMPTED"
            UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "ACTIVE"
            UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "WORKING_SET"
            UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "FREQUENT"
            UsageStatsManager.STANDBY_BUCKET_RARE -> "RARE"
            45 -> "RESTRICTED"
            50 -> "NEVER"
            else -> "BUCKET_$bucket"
        }
    }

    private fun readLastProcessExitReason(am: ActivityManager?): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || am == null) return null
        if (lastExitLoaded) return cachedLastExitReason
        val result = runCatching {
            val reasons = am.getHistoricalProcessExitReasons(context.packageName, 0, 1)
            val info = reasons.firstOrNull() ?: return@runCatching null
            val reasonLabel = mapExitReason(info.reason)
            val timeStr = Instant.ofEpochMilli(info.timestamp)
                .atZone(ZoneId.systemDefault())
                .format(exitTimeFmt)
            "$reasonLabel@$timeStr"
        }.getOrNull()
        cachedLastExitReason = result
        lastExitLoaded = true
        return result
    }

    private fun mapExitReason(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF(主动退出)"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED(信号终止)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY(内存回收)"
        ApplicationExitInfo.REASON_CRASH -> "CRASH(异常崩溃)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE(底层崩溃)"
        ApplicationExitInfo.REASON_ANR -> "ANR(无响应)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INIT_FAIL(初始化失败)"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERM_CHANGE(权限变更重启)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE(耗电/资源被杀)"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED(用户划掉)"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED(强行停止)"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED(依赖终止)"
        ApplicationExitInfo.REASON_FREEZER -> "FREEZER(系统冻结查杀)"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "PKG_STATE(包状态变更)"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "PKG_UPDATED(覆盖安装)"
        ApplicationExitInfo.REASON_OTHER -> "OTHER(系统清理)"
        else -> "CODE_$reason"
    }
}
