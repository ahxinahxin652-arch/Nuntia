package com.ahxin.nuntia.feature.settings

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.ahxin.nuntia.core.rom.RomCompatStrategy
import com.ahxin.nuntia.core.rom.RomStrategyProvider
import com.ahxin.nuntia.core.rom.RomType

/**
 * 「后台弹出界面」权限状态。
 *
 * @description 区分标准系统可实测状态（已就绪/未开启）与国产定制 ROM 私有开关（系统无公开查询接口，支持用户手动核验确认，绝不伪造系统检测结果）。
 * @author Ahxin
 * @date 2026-11-27
 */
enum class BackgroundPopupStatus {
    GRANTED,
    MISSING,
    MANUAL_CHECK,
    VERIFIED
}

/**
 * 「允许应用自启动」厂商私有权限核验状态。
 *
 * @description Android 无公开 API 查询厂商自启动开关：原生系统标记为无需配置，国产定制 ROM 诚实区分「未核验」与「用户已手动确认」。
 * @author Ahxin
 * @date 2026-12-21
 */
enum class AutoStartStatus {
    NOT_REQUIRED,
    UNVERIFIED,
    VERIFIED
}

data class PermissionHealthStatus(
    val notificationsGranted: Boolean,
    val exactAlarmGranted: Boolean,
    val overlayGranted: Boolean,
    val fullScreenIntentGranted: Boolean,
    val batteryUnrestricted: Boolean,
    val backgroundPopupStatus: BackgroundPopupStatus = if (overlayGranted) {
        BackgroundPopupStatus.GRANTED
    } else {
        BackgroundPopupStatus.MISSING
    },
    val autoStartStatus: AutoStartStatus = AutoStartStatus.NOT_REQUIRED,
    val isOemCustomized: Boolean = false
) {
    private val isBgPopupManual: Boolean
        get() = backgroundPopupStatus == BackgroundPopupStatus.MANUAL_CHECK ||
            backgroundPopupStatus == BackgroundPopupStatus.VERIFIED

    val systemTotalCount: Int
        get() = if (isBgPopupManual) 5 else 6

    val systemReadyCount: Int
        get() = listOf(
            notificationsGranted,
            exactAlarmGranted,
            overlayGranted,
            fullScreenIntentGranted,
            batteryUnrestricted
        ).count { it } + if (!isBgPopupManual && backgroundPopupStatus == BackgroundPopupStatus.GRANTED) 1 else 0

    val manualTotalCount: Int
        get() = (if (autoStartStatus != AutoStartStatus.NOT_REQUIRED) 1 else 0) +
            (if (isBgPopupManual) 1 else 0)

    val manualVerifiedCount: Int
        get() = (if (autoStartStatus == AutoStartStatus.VERIFIED) 1 else 0) +
            (if (backgroundPopupStatus == BackgroundPopupStatus.VERIFIED) 1 else 0)

    val totalCount: Int
        get() = systemTotalCount + manualTotalCount

    val verifiableTotalCount: Int
        get() = systemTotalCount

    val readyCount: Int
        get() = systemReadyCount + manualVerifiedCount

    val missingVerifiableCount: Int
        get() = (systemTotalCount - systemReadyCount).coerceAtLeast(0)

    val missingCount: Int
        get() = (totalCount - readyCount).coerceAtLeast(0)

    val needsAutoStartAttention: Boolean
        get() = autoStartStatus == AutoStartStatus.UNVERIFIED

    val isAllReady: Boolean
        get() = readyCount == totalCount
}

/**
 * 上架合规核心权限检测与系统设置跳转工具。
 *
 * @description 检测通知、精确闹钟、悬浮窗、全屏通知、电池无限制与后台弹出界面（共 6 项）状态，并提供合规的系统设置页与厂商权限页跳转入口（不触发违规电池白名单弹窗）。
 * @author Ahxin
 * @date 2026-11-24
 */
object PermissionChecker {

    fun check(
        context: Context,
        autoStartVerified: Boolean = false,
        backgroundPopupVerified: Boolean = false
    ): PermissionHealthStatus {
        val notificationsOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exactAlarmOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }

        val overlayOk = Settings.canDrawOverlays(context)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val fullScreenOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            nm.canUseFullScreenIntent()
        } else {
            true
        }

        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(context.packageName)

        val strategy = RomStrategyProvider.current()
        val bgPopupStatus = when {
            strategy.needsBackgroundPopupPermissionHint -> {
                if (backgroundPopupVerified) BackgroundPopupStatus.VERIFIED else BackgroundPopupStatus.MANUAL_CHECK
            }
            overlayOk -> BackgroundPopupStatus.GRANTED
            else -> BackgroundPopupStatus.MISSING
        }
        val autoStartStatus = when {
            !strategy.isOemCustomized -> AutoStartStatus.NOT_REQUIRED
            autoStartVerified -> AutoStartStatus.VERIFIED
            else -> AutoStartStatus.UNVERIFIED
        }

        return PermissionHealthStatus(
            notificationsGranted = notificationsOk,
            exactAlarmGranted = exactAlarmOk,
            overlayGranted = overlayOk,
            fullScreenIntentGranted = fullScreenOk,
            batteryUnrestricted = batteryOk,
            backgroundPopupStatus = bgPopupStatus,
            autoStartStatus = autoStartStatus,
            isOemCustomized = strategy.isOemCustomized
        )
    }

    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startSafely(context, intent)
    }

    fun openExactAlarmSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            appDetailsIntent(context)
        }
        startSafely(context, intent)
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startSafely(context, intent)
    }

    fun openFullScreenIntentSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            appDetailsIntent(context)
        }
        startSafely(context, intent)
    }

    /**
     * Store-compliant battery & auto-start guidance:
     * Navigates to App Details / System Battery Optimization list instead of disallowed direct whitelist dialog.
     */
    fun openCompliantBatterySettings(context: Context) {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) != null) {
            startSafely(context, intent)
        } else {
            startSafely(context, appDetailsIntent(context))
        }
    }

    fun openAppDetails(context: Context) {
        startSafely(context, appDetailsIntent(context))
    }

    /**
     * 按当前 ROM 策略安全尝试跳转厂商自启动/后台权限页，不可用时自动平滑回退至系统「应用信息」。
     */
    fun openOemAutoStartOrDetails(context: Context, strategy: RomCompatStrategy) {
        for (candidate in strategy.buildOemAutoStartIntents(context.packageName)) {
            candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (candidate.resolveActivity(context.packageManager) != null) {
                val ok = runCatching { context.startActivity(candidate) }.isSuccess
                if (ok) return
            }
        }
        openAppDetails(context)
    }

    /**
     * 跳转「后台弹出界面」权限设置页：小米优先尝试应用权限编辑器，vivo/其他国产 ROM 安全回退「应用信息」，原生系统直接打开悬浮窗授权页。
     */
    fun openBackgroundPopupPermissionSettings(context: Context, strategy: RomCompatStrategy) {
        if (!strategy.needsBackgroundPopupPermissionHint) {
            openOverlaySettings(context)
            return
        }
        if (strategy.romType == RomType.XIAOMI) {
            val miuiPermIntent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
                putExtra("extra_pkgname", context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (miuiPermIntent.resolveActivity(context.packageManager) != null) {
                val ok = runCatching { context.startActivity(miuiPermIntent) }.isSuccess
                if (ok) return
            }
        }
        openAppDetails(context)
    }

    private fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun startSafely(context: Context, intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching { context.startActivity(appDetailsIntent(context)) }
        }
    }
}
