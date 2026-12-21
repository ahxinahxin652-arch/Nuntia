package com.ahxin.nuntia.feature.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.datastore.UserPreferences
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.rom.RomStrategyProvider
import com.ahxin.nuntia.core.rom.RomType
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import com.ahxin.nuntia.ui.components.NuntiaSubTopBar
import com.ahxin.nuntia.ui.components.SettingsGroupCard
import com.ahxin.nuntia.ui.components.SettingsRowDivider
import com.ahxin.nuntia.ui.components.SettingsSectionTitle
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import com.ahxin.nuntia.ui.theme.StatusSuccess
import com.ahxin.nuntia.ui.theme.StatusWarning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

private enum class ManualVerifyTarget(val displayName: String) {
    AUTO_START("允许应用自启动"),
    BACKGROUND_POPUP("后台弹出界面")
}

/**
 * 权限体检与分 ROM 保活指引页面（S6）。
 *
 * @description 自动识别当前设备 ROM 类型（标准 Android / 小米 / 华为荣耀 / OPPO 系 / vivo 系），在极简单一「权限列表」中呈现全部核心权限（含国产 ROM 自启动与后台弹出界面的一键跳转与返回轻确认闭环），并保留机型专属保活指引。
 * @author Ahxin
 * @date 2026-11-24
 */
@Composable
fun PermissionHealthScreen(
    onBack: () -> Unit,
    alarmRescheduler: AlarmRescheduler = koinInject(),
    prefsRepo: UserPreferencesRepository = koinInject()
) {
    val context = LocalContext.current
    val currentStrategy = remember { RomStrategyProvider.current() }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val motion = LocalNuntiaMotion.current

    val prefs by prefsRepo.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
    var permRefreshTick by remember { mutableIntStateOf(0) }
    var lastExactAlarmGranted by remember { mutableStateOf(PermissionChecker.check(context).exactAlarmGranted) }

    var pendingVerifyTarget by remember { mutableStateOf<ManualVerifyTarget?>(null) }
    var showReturnConfirmTarget by remember { mutableStateOf<ManualVerifyTarget?>(null) }
    var reviewVerifiedDialogTarget by remember { mutableStateOf<ManualVerifyTarget?>(null) }

    val status = remember(permRefreshTick, prefs.autoStartVerified, prefs.backgroundPopupVerified) {
        PermissionChecker.check(
            context = context,
            autoStartVerified = prefs.autoStartVerified,
            backgroundPopupVerified = prefs.backgroundPopupVerified
        )
    }

    val romTabs = remember {
        listOf(
            RomType.XIAOMI to "小米",
            RomType.HUAWEI_HONOR to "华为",
            RomType.OPPO_FAMILY to "OPPO",
            RomType.VIVO_FAMILY to "vivo",
            RomType.AOSP_STANDARD to "原生"
        )
    }
    val initialTabIdx = remember(currentStrategy.romType) {
        romTabs.indexOfFirst { it.first == currentStrategy.romType }.coerceAtLeast(0)
    }
    var selectedRomIdx by remember { mutableIntStateOf(initialTabIdx) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val updated = PermissionChecker.check(
            context = context,
            autoStartVerified = prefs.autoStartVerified,
            backgroundPopupVerified = prefs.backgroundPopupVerified
        )
        val exactChanged = updated.exactAlarmGranted != lastExactAlarmGranted
        lastExactAlarmGranted = updated.exactAlarmGranted
        permRefreshTick++

        val pending = pendingVerifyTarget
        if (pending != null) {
            pendingVerifyTarget = null
            val alreadyVerified = when (pending) {
                ManualVerifyTarget.AUTO_START -> prefs.autoStartVerified
                ManualVerifyTarget.BACKGROUND_POPUP -> prefs.backgroundPopupVerified
            }
            if (!alreadyVerified) {
                showReturnConfirmTarget = pending
            }
        }

        scope.launch(Dispatchers.IO) {
            runCatching {
                if (exactChanged) {
                    alarmRescheduler.rescheduleNext()
                } else {
                    alarmRescheduler.rescheduleIfStaleOrUnregistered()
                }
            }
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        permRefreshTick++
    }

    val topTitle = if (status.isAllReady) {
        "权限体检 · 全部就绪"
    } else {
        "权限体检 (${status.readyCount}/${status.totalCount})"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            NuntiaSubTopBar(
                onBack = onBack,
                title = topTitle,
                backContentDescription = "返回设置",
                isScrolled = scrollState.value > 0
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
                .padding(top = 6.dp, bottom = 28.dp)
        ) {
            // 当前系统自动识别的 ROM 策略胶囊
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "当前系统：${currentStrategy.displayName}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // 合并单一极简权限列表（系统自动检测项 + 国产 ROM 自启动/后台弹出手动核验项）
            SettingsSectionTitle("权限列表")
            SettingsGroupCard {
                val hasAutoStart = status.autoStartStatus != AutoStartStatus.NOT_REQUIRED

                PermissionRow(
                    title = "通知权限",
                    badgeText = if (status.notificationsGranted) "已就绪" else "去开启",
                    badgeColor = if (status.notificationsGranted) StatusSuccess else StatusWarning,
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !status.notificationsGranted) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            PermissionChecker.openNotificationSettings(context)
                        }
                    }
                )
                PermissionRow(
                    title = "精确闹钟权限",
                    badgeText = if (status.exactAlarmGranted) "已就绪" else "去开启",
                    badgeColor = if (status.exactAlarmGranted) StatusSuccess else StatusWarning,
                    onAction = { PermissionChecker.openExactAlarmSettings(context) }
                )
                PermissionRow(
                    title = "悬浮窗权限",
                    badgeText = if (status.overlayGranted) "已就绪" else "去开启",
                    badgeColor = if (status.overlayGranted) StatusSuccess else StatusWarning,
                    onAction = { PermissionChecker.openOverlaySettings(context) }
                )
                PermissionRow(
                    title = "全屏通知权限",
                    badgeText = if (status.fullScreenIntentGranted) "已就绪" else "去开启",
                    badgeColor = if (status.fullScreenIntentGranted) StatusSuccess else StatusWarning,
                    onAction = { PermissionChecker.openFullScreenIntentSettings(context) }
                )
                PermissionRow(
                    title = "后台无限制运行",
                    badgeText = if (status.batteryUnrestricted) "已就绪" else "去开启",
                    badgeColor = if (status.batteryUnrestricted) StatusSuccess else StatusWarning,
                    onAction = { PermissionChecker.openCompliantBatterySettings(context) }
                )
                if (hasAutoStart) {
                    val verified = status.autoStartStatus == AutoStartStatus.VERIFIED
                    PermissionRow(
                        title = "允许应用自启动",
                        badgeText = if (verified) "✓ 已确认" else "去开启",
                        badgeColor = if (verified) StatusSuccess else MaterialTheme.colorScheme.primary,
                        onAction = {
                            if (verified) {
                                reviewVerifiedDialogTarget = ManualVerifyTarget.AUTO_START
                            } else {
                                pendingVerifyTarget = ManualVerifyTarget.AUTO_START
                                PermissionChecker.openOemAutoStartOrDetails(context, currentStrategy)
                            }
                        }
                    )
                }

                val (bgPopupBadge, bgPopupColor) = when (status.backgroundPopupStatus) {
                    BackgroundPopupStatus.GRANTED -> "已就绪" to StatusSuccess
                    BackgroundPopupStatus.MISSING -> "去开启" to StatusWarning
                    BackgroundPopupStatus.MANUAL_CHECK -> "去核查" to MaterialTheme.colorScheme.primary
                    BackgroundPopupStatus.VERIFIED -> "✓ 已确认" to StatusSuccess
                }
                val isBgPopupManual = status.backgroundPopupStatus == BackgroundPopupStatus.MANUAL_CHECK ||
                    status.backgroundPopupStatus == BackgroundPopupStatus.VERIFIED
                PermissionRow(
                    title = "后台弹出界面",
                    badgeText = bgPopupBadge,
                    badgeColor = bgPopupColor,
                    showDivider = false,
                    onAction = {
                        when {
                            status.backgroundPopupStatus == BackgroundPopupStatus.VERIFIED -> {
                                reviewVerifiedDialogTarget = ManualVerifyTarget.BACKGROUND_POPUP
                            }
                            isBgPopupManual -> {
                                pendingVerifyTarget = ManualVerifyTarget.BACKGROUND_POPUP
                                PermissionChecker.openBackgroundPopupPermissionSettings(context, currentStrategy)
                            }
                            else -> {
                                PermissionChecker.openBackgroundPopupPermissionSettings(context, currentStrategy)
                            }
                        }
                    }
                )
            }

            // 从系统设置返回后的轻量手动核验确认条
            AnimatedVisibility(
                visible = showReturnConfirmTarget != null,
                enter = expandVertically(tween(motion.screenFadeMs)) + fadeIn(tween(motion.screenFadeMs)),
                exit = shrinkVertically(tween(motion.screenFadeMs)) + fadeOut(tween(motion.screenFadeMs))
            ) {
                val target = showReturnConfirmTarget
                if (target != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "已在系统设置中开启「${target.displayName}」了吗？",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.Medium
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { showReturnConfirmTarget = null }) {
                                Text("还没开", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Button(
                                onClick = {
                                    showReturnConfirmTarget = null
                                    scope.launch {
                                        when (target) {
                                            ManualVerifyTarget.AUTO_START -> prefsRepo.setAutoStartVerified(true)
                                            ManualVerifyTarget.BACKGROUND_POPUP -> prefsRepo.setBackgroundPopupVerified(true)
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Text("我已开启", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            SettingsSectionTitle("机型专属保活指引")
            SettingsGroupCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        romTabs.forEachIndexed { idx, (_, brandLabel) ->
                            val selected = selectedRomIdx == idx
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .clickable { selectedRomIdx = idx }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = brandLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }

                    val viewedStrategy = RomStrategyProvider.forRom(romTabs[selectedRomIdx].first)
                    Text(
                        text = viewedStrategy.keepAliveGuideSteps,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedButton(
                        onClick = { PermissionChecker.openAppDetails(context) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("打开系统「应用信息」")
                    }
                }
            }
        }
    }

    // 已确认私有开关的复查/重置弹窗
    reviewVerifiedDialogTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { reviewVerifiedDialogTarget = null },
            title = { Text(target.displayName) },
            text = {
                Text(
                    "当前为手动确认状态，可前往系统复查或取消标记。",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        reviewVerifiedDialogTarget = null
                        when (target) {
                            ManualVerifyTarget.AUTO_START ->
                                PermissionChecker.openOemAutoStartOrDetails(context, currentStrategy)
                            ManualVerifyTarget.BACKGROUND_POPUP ->
                                PermissionChecker.openBackgroundPopupPermissionSettings(context, currentStrategy)
                        }
                    }
                ) {
                    Text("前往系统复查")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        reviewVerifiedDialogTarget = null
                        scope.launch {
                            when (target) {
                                ManualVerifyTarget.AUTO_START -> prefsRepo.setAutoStartVerified(false)
                                ManualVerifyTarget.BACKGROUND_POPUP -> prefsRepo.setBackgroundPopupVerified(false)
                            }
                        }
                    }
                ) {
                    Text("标记为未开启", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    badgeText: String,
    badgeColor: Color,
    showDivider: Boolean = true,
    onAction: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onAction)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .padding(start = 12.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(badgeColor.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (showDivider) {
            SettingsRowDivider()
        }
    }
}
