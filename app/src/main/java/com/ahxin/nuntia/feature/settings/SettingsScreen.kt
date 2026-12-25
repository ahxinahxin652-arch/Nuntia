package com.ahxin.nuntia.feature.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwipeRight
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.BuildConfig
import com.ahxin.nuntia.core.database.CallConflictPolicy
import com.ahxin.nuntia.core.database.DismissGestureType
import com.ahxin.nuntia.core.database.VolumeKeyAction
import com.ahxin.nuntia.core.datastore.UserPreferences
import com.ahxin.nuntia.core.rom.RomStrategyProvider
import com.ahxin.nuntia.ui.components.DndSleepDial
import com.ahxin.nuntia.ui.components.LocalNuntiaSnackbarHostState
import com.ahxin.nuntia.ui.components.NuntiaBottomSheet
import com.ahxin.nuntia.ui.components.NuntiaTabTopBar
import com.ahxin.nuntia.ui.components.SettingsGroupCard
import com.ahxin.nuntia.ui.components.SettingsRowItem
import com.ahxin.nuntia.ui.components.SettingsSectionTitle
import com.ahxin.nuntia.ui.components.SettingsSwitchItem
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.StatusSuccess
import com.ahxin.nuntia.ui.theme.StatusWarning
import com.ahxin.nuntia.ui.theme.ThemeMode
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import java.time.LocalDate
import java.util.Locale

private enum class SettingsSheet {
    THEME, ANIMATION, DND_RANGE, GESTURE, CALL_CONFLICT, VOLUME_KEY, BACKUP
}

/**
 * Xiaomi Notes inspired minimalist Settings screen:
 * Clean grouped rounded cards, strictly one setting menu per row.
 */
@Composable
fun SettingsScreen(
    onOpenAlarmSlots: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenPermissions: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val prefs = state.preferences
    val sharedSnackbarHostState = LocalNuntiaSnackbarHostState.current
    val localSnackbarHostState = remember { SnackbarHostState() }
    val snackbarHostState = sharedSnackbarHostState ?: localSnackbarHostState
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    var permRefreshTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permRefreshTick++
        viewModel.refreshAudioStats()
        viewModel.refreshAlarmSlotCount()
    }
    val permStatus = remember(permRefreshTick, prefs.autoStartVerified, prefs.backgroundPopupVerified) {
        PermissionChecker.check(
            context = context,
            autoStartVerified = prefs.autoStartVerified,
            backgroundPopupVerified = prefs.backgroundPopupVerified
        )
    }

    val romStrategy = remember { RomStrategyProvider.current() }
    var activeSheet by remember { mutableStateOf<SettingsSheet?>(null) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showDisableKeepAliveDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackupToUri(context, uri) { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importBackupFromUri(context, uri) { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
        snackbarHost = {
            if (sharedSnackbarHostState == null) {
                SnackbarHost(localSnackbarHostState)
            }
        },
        topBar = {
            NuntiaTabTopBar(
                title = "设置",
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
                .padding(bottom = 28.dp)
        ) {
            // Group 1: 外观与记录
            SettingsSectionTitle("外观与记录")
            SettingsGroupCard {
                SettingsRowItem(
                    icon = Icons.Rounded.Palette,
                    title = "主题外观",
                    value = when (prefs.themeMode) {
                        ThemeMode.SYSTEM -> "跟随系统"
                        ThemeMode.LIGHT -> "浅色"
                        ThemeMode.DARK -> "深色"
                    },
                    onClick = { activeSheet = SettingsSheet.THEME }
                )
                SettingsRowItem(
                    icon = Icons.Rounded.Animation,
                    title = "界面动画",
                    value = prefs.animationLevel.displayName,
                    onClick = { activeSheet = SettingsSheet.ANIMATION }
                )
                SettingsRowItem(
                    icon = Icons.Rounded.Alarm,
                    title = "闹钟预览",
                    value = "${state.activeAlarmSlotCount}/${state.maxAlarmSlotCount}",
                    valueColor = if (state.activeAlarmSlotCount > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    onClick = onOpenAlarmSlots
                )
                SettingsRowItem(
                    icon = Icons.Rounded.Assessment,
                    title = "触发日志与延迟诊断",
                    value = if (state.diagnostics.totalCount > 0) {
                        String.format(Locale.US, "近7日 +%.2fs", state.diagnostics.avgDelayMs / 1000.0)
                    } else {
                        "暂无记录"
                    },
                    showDivider = false,
                    onClick = onOpenLogs
                )
            }

            // Group 2: 提醒与免打扰
            SettingsSectionTitle("提醒与免打扰")
            SettingsGroupCard {
                SettingsRowItem(
                    icon = Icons.Rounded.Bedtime,
                    title = "全局睡眠免打扰",
                    value = prefs.formatDndRange(),
                    valueColor = if (prefs.dndEnabled) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = { activeSheet = SettingsSheet.DND_RANGE }
                )
                SettingsRowItem(
                    icon = Icons.Rounded.SwipeRight,
                    title = "强提醒关闭手势",
                    value = when (prefs.dismissGestureType) {
                        DismissGestureType.SWIPE_RIGHT -> "右滑关闭"
                        DismissGestureType.LONG_PRESS -> "长按关闭"
                    },
                    onClick = { activeSheet = SettingsSheet.GESTURE }
                )
                SettingsSwitchItem(
                    icon = Icons.Rounded.Visibility,
                    title = "减弱闪烁动效",
                    checked = prefs.reduceFlashMotion,
                    onCheckedChange = viewModel::setReduceFlashMotion
                )
                SettingsRowItem(
                    icon = Icons.Rounded.PhoneInTalk,
                    title = "通话与会议避让",
                    value = when (prefs.callConflictPolicy) {
                        CallConflictPolicy.VIBRATE_ONLY -> "仅轻震"
                        CallConflictPolicy.SKIP -> "静默跳过"
                    },
                    onClick = { activeSheet = SettingsSheet.CALL_CONFLICT }
                )
                SettingsRowItem(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    title = "实体音量键行为",
                    value = when (prefs.volumeKeyAction) {
                        VolumeKeyAction.MUTE_ONLY -> "静音铃声"
                        VolumeKeyAction.SNOOZE -> "稍后提醒"
                    },
                    onClick = { activeSheet = SettingsSheet.VOLUME_KEY }
                )
                SettingsSwitchItem(
                    icon = Icons.Rounded.Fullscreen,
                    title = "解锁时强弹全屏",
                    checked = prefs.allowFullscreenWhenUnlocked,
                    onCheckedChange = viewModel::setAllowFullscreenWhenUnlocked,
                    showDivider = false
                )
            }

            // Group 3: 权限与本地数据
            SettingsSectionTitle("权限与本地数据")
            SettingsGroupCard {
                SettingsSwitchItem(
                    icon = Icons.Rounded.Shield,
                    title = "后台常驻守护",
                    checked = prefs.keepAliveServiceEnabled,
                    onCheckedChange = { enabled ->
                        if (!enabled && prefs.keepAliveServiceEnabled && romStrategy.isOemCustomized) {
                            showDisableKeepAliveDialog = true
                        } else {
                            viewModel.setKeepAliveServiceEnabled(context, enabled)
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    if (enabled) "已开启后台常驻守护" else "已关闭常驻守护，改为按需唤醒"
                                )
                            }
                        }
                    }
                )
                SettingsRowItem(
                    icon = Icons.AutoMirrored.Rounded.FactCheck,
                    title = "权限与指引",
                    value = "${permStatus.readyCount}/${permStatus.totalCount}",
                    valueColor = if (permStatus.isAllReady) StatusSuccess else StatusWarning,
                    onClick = onOpenPermissions
                )
                SettingsRowItem(
                    icon = Icons.Rounded.MusicNote,
                    title = "自定义音频管理",
                    value = "${state.audioStats.fileCount} 个 (${formatBytes(state.audioStats.totalBytes)})",
                    onClick = {
                        viewModel.cleanupOrphanAudio { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    }
                )
                SettingsRowItem(
                    icon = Icons.Rounded.Backup,
                    title = "备份与恢复",
                    value = "导出 / 导入",
                    onClick = { activeSheet = SettingsSheet.BACKUP }
                )
                SettingsRowItem(
                    icon = Icons.Rounded.Info,
                    title = "关于 Nuntia",
                    value = "v${BuildConfig.VERSION_NAME}",
                    showDivider = false,
                    onClick = { showAboutDialog = true }
                )
            }
        }
    }

    // Interactive Bottom Sheets
    activeSheet?.let { sheet ->
        NuntiaBottomSheet(
            onDismissRequest = { activeSheet = null }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (sheet) {
                    SettingsSheet.THEME -> {
                        Text("主题外观", style = MaterialTheme.typography.titleMedium)
                        listOf(
                            ThemeMode.SYSTEM to "跟随系统",
                            ThemeMode.LIGHT to "浅色模式",
                            ThemeMode.DARK to "深色模式"
                        ).forEach { (mode, label) ->
                            SettingsChoiceTile(label, prefs.themeMode == mode) {
                                viewModel.setThemeMode(mode)
                            }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("动态壁纸取色", style = MaterialTheme.typography.bodyMedium)
                                Switch(
                                    checked = prefs.dynamicColor,
                                    onCheckedChange = viewModel::setDynamicColor
                                )
                            }
                        }
                    }

                    SettingsSheet.ANIMATION -> {
                        Text("全局界面动画", style = MaterialTheme.typography.titleMedium)
                        AnimationLevel.entries.forEach { level ->
                            SettingsChoiceTile(
                                label = level.displayName,
                                selected = prefs.animationLevel == level
                            ) {
                                viewModel.setAnimationLevel(level)
                                activeSheet = null
                            }
                        }
                    }

                    SettingsSheet.DND_RANGE -> {
                        DndCustomRangeSheetContent(
                            initialEnabled = prefs.dndEnabled,
                            initialStartMinute = prefs.dndStartMinute,
                            initialEndMinute = prefs.dndEndMinute,
                            onSave = { enabled, startMin, endMin ->
                                viewModel.setDndConfig(enabled, startMin, endMin)
                                activeSheet = null
                                scope.launch {
                                    val summary = if (!enabled) "已关闭睡眠免打扰" else {
                                        val s = UserPreferences.formatMinuteOfDay(startMin)
                                        val e = UserPreferences.formatMinuteOfDay(endMin)
                                        "已更新免打扰时段：$s - ${if (startMin > endMin) "次日 " else ""}$e"
                                    }
                                    snackbarHostState.showSnackbar(summary)
                                }
                            }
                        )
                    }

                    SettingsSheet.GESTURE -> {
                        Text("强提醒关闭手势", style = MaterialTheme.typography.titleMedium)
                        SettingsChoiceTile("右滑关闭", prefs.dismissGestureType == DismissGestureType.SWIPE_RIGHT) {
                            viewModel.setDismissGesture(DismissGestureType.SWIPE_RIGHT)
                            activeSheet = null
                        }
                        SettingsChoiceTile("长按关闭", prefs.dismissGestureType == DismissGestureType.LONG_PRESS) {
                            viewModel.setDismissGesture(DismissGestureType.LONG_PRESS)
                            activeSheet = null
                        }
                    }

                    SettingsSheet.CALL_CONFLICT -> {
                        Text("通话与语音会议避让", style = MaterialTheme.typography.titleMedium)
                        SettingsChoiceTile("仅轻震", prefs.callConflictPolicy == CallConflictPolicy.VIBRATE_ONLY) {
                            viewModel.setCallConflictPolicy(CallConflictPolicy.VIBRATE_ONLY)
                            activeSheet = null
                        }
                        SettingsChoiceTile("跳过本次", prefs.callConflictPolicy == CallConflictPolicy.SKIP) {
                            viewModel.setCallConflictPolicy(CallConflictPolicy.SKIP)
                            activeSheet = null
                        }
                    }

                    SettingsSheet.VOLUME_KEY -> {
                        Text("实体音量键行为", style = MaterialTheme.typography.titleMedium)
                        SettingsChoiceTile("静音铃声", prefs.volumeKeyAction == VolumeKeyAction.MUTE_ONLY) {
                            viewModel.setVolumeKeyAction(VolumeKeyAction.MUTE_ONLY)
                            activeSheet = null
                        }
                        SettingsChoiceTile("稍后提醒", prefs.volumeKeyAction == VolumeKeyAction.SNOOZE) {
                            viewModel.setVolumeKeyAction(VolumeKeyAction.SNOOZE)
                            activeSheet = null
                        }
                    }

                    SettingsSheet.BACKUP -> {
                        Text("备份与恢复", style = MaterialTheme.typography.titleMedium)
                        Button(
                            onClick = {
                                activeSheet = null
                                exportLauncher.launch("nuntia_backup_${LocalDate.now()}.json")
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("导出备份文件") }
                        OutlinedButton(
                            onClick = {
                                activeSheet = null
                                importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("从文件导入恢复") }
                    }
                }
            }
        }
    }

    if (showDisableKeepAliveDialog) {
        AlertDialog(
            onDismissRequest = { showDisableKeepAliveDialog = false },
            title = { Text("确认关闭后台常驻守护？") },
            text = {
                Text("关闭后台常驻守护后，后台易被系统清理从而导致通知延迟甚至失效")
            },
            confirmButton = {
                TextButton(onClick = { showDisableKeepAliveDialog = false }) {
                    Text("保持开启")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDisableKeepAliveDialog = false
                        viewModel.setKeepAliveServiceEnabled(context, false)
                        scope.launch {
                            snackbarHostState.showSnackbar("已关闭常驻守护，改为按需唤醒")
                        }
                    }
                ) {
                    Text("仍要关闭")
                }
            }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("关于 Nuntia") },
            text = {
                Text(
                    "版本：v${BuildConfig.VERSION_NAME}\n\n" +
                        "纯本地离线的定时提醒工具，数据仅存于本机。"
                )
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun DndCustomRangeSheetContent(
    initialEnabled: Boolean,
    initialStartMinute: Int,
    initialEndMinute: Int,
    onSave: (Boolean, Int, Int) -> Unit
) {
    var enabled by remember { mutableStateOf(initialEnabled) }
    var startMinute by remember { mutableIntStateOf(initialStartMinute.coerceIn(0, 1439)) }
    var endMinute by remember { mutableIntStateOf(initialEndMinute.coerceIn(0, 1439)) }
    val crossesMidnight = startMinute > endMinute

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("全局睡眠免打扰", style = MaterialTheme.typography.titleMedium)
            Switch(checked = enabled, onCheckedChange = { enabled = it })
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else 0.38f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 极简无框双列起止时间读数
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "开始",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = UserPreferences.formatMinuteOfDay(startMinute),
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = "—",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (crossesMidnight) "次日" else "结束",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = UserPreferences.formatMinuteOfDay(endMinute),
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // 极简 24 小时环形睡眠表盘
            DndSleepDial(
                startMinute = startMinute,
                endMinute = endMinute,
                enabled = enabled,
                onRangeChange = { nextStart, nextEnd ->
                    startMinute = nextStart
                    endMinute = nextEnd
                }
            )
        }

        Button(
            onClick = { onSave(enabled, startMinute, endMinute) },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text("保存免打扰时段", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SettingsChoiceTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
        if (selected) {
            Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
}
