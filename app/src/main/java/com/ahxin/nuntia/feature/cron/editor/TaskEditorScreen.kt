package com.ahxin.nuntia.feature.cron.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.cron.CronTemplates
import com.ahxin.nuntia.core.cron.CronValidationResult
import com.ahxin.nuntia.core.database.AudioChannel
import com.ahxin.nuntia.core.database.AudioType
import com.ahxin.nuntia.core.database.BuiltInSound
import com.ahxin.nuntia.core.database.PopupDismissMode
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.RepeatMode
import com.ahxin.nuntia.core.database.VibrationPattern
import com.ahxin.nuntia.ui.components.SettingsGroupCard
import com.ahxin.nuntia.ui.components.SettingsRowItem
import com.ahxin.nuntia.ui.components.SettingsSectionTitle
import com.ahxin.nuntia.ui.components.SettingsSwitchItem
import com.ahxin.nuntia.ui.theme.StatusError
import com.ahxin.nuntia.ui.theme.StatusSuccess
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

private enum class EditorSheet {
    REPEAT, UI_MODE, AUDIO, CHANNEL, VIBRATION, SNOOZE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditorScreen(
    taskId: Long,
    onBack: () -> Unit,
    viewModel: TaskEditorViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var activeSheet by remember { mutableStateOf<EditorSheet?>(null) }

    LaunchedEffect(taskId) {
        viewModel.loadTask(taskId)
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importCustomAudio(uri) { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                title = {
                    Text(
                        text = if (taskId > 0L) "编辑任务" else "新建任务",
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                actions = {
                    TextButton(
                        onClick = { viewModel.save { onBack() } },
                        enabled = state.canSave
                    ) {
                        Text(
                            text = "保存",
                            fontWeight = FontWeight.SemiBold,
                            color = if (state.canSave) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Preset Templates Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CronTemplates.presets.forEach { preset ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable { viewModel.applyPreset(preset) }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = preset.chipLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Title & Content Card
            SettingsGroupCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    BasicTextField(
                        value = state.title,
                        onValueChange = viewModel::updateTitle,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (state.title.isEmpty()) {
                                Text(
                                    "提醒标题（例如：20-20-20 护眼提醒）",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                            inner()
                        }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    BasicTextField(
                        value = state.content,
                        onValueChange = viewModel::updateContent,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (state.content.isEmpty()) {
                                Text(
                                    "补充正文说明（选填）",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            }
                            inner()
                        }
                    )
                }
            }

            // 5-Field Cron Schedule Card (Minute Precision)
            SettingsGroupCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "定时规则（5 位：分 时 日 月 周）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (state.isVisualMode) "手写 Cron" else "快捷构建",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable(onClick = viewModel::toggleVisualMode)
                        )
                    }

                    if (!state.isVisualMode) {
                        OutlinedTextField(
                            value = state.cronExpr,
                            onValueChange = viewModel::updateCronExpr,
                            singleLine = true,
                            isError = state.validation !is CronValidationResult.Valid,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                            placeholder = { Text("分 时 日 月 周，如 */20 9-22 * * *") },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickCronPill("每 1 分钟 (测试)", Modifier.weight(1f)) {
                                    viewModel.updateCronExpr(CronTemplates.buildIntervalMinutes(1, 0, 23))
                                }
                                QuickCronPill("每 20 分钟", Modifier.weight(1f)) {
                                    viewModel.updateCronExpr(CronTemplates.buildIntervalMinutes(20))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickCronPill("每天 08:00", Modifier.weight(1f)) {
                                    viewModel.updateCronExpr(CronTemplates.buildDailyFixed(8, 0))
                                }
                                QuickCronPill("工作日 09:30–18:30", Modifier.weight(1f)) {
                                    viewModel.updateCronExpr("30 9-18 * * 1-5")
                                }
                            }
                        }
                    }

                    // Live Validation & Future 5 Previews
                    when (val v = state.validation) {
                        is CronValidationResult.Valid -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(StatusSuccess.copy(alpha = 0.1f))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "✓ ${v.description}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusSuccess,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "未来 5 次预计触发：",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                state.previewStrings.forEachIndexed { idx, timeStr ->
                                    Text(
                                        text = "${idx + 1}. $timeStr",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        is CronValidationResult.SyntaxError -> {
                            Text(
                                text = "✕ ${v.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusError
                            )
                        }
                    }
                }
            }

            // Xiaomi-Style Single-Row Properties Group
            SettingsSectionTitle("提醒形态与声音")
            SettingsGroupCard {
                SettingsRowItem(
                    title = "重复方式",
                    value = if (state.repeatMode == RepeatMode.FINITE) {
                        "有限次 · ${state.repeatCount} 次"
                    } else {
                        "无限次 · ${state.autoStopTimeoutMs / 60_000L}m 超时兜底"
                    },
                    onClick = { activeSheet = EditorSheet.REPEAT }
                )
                SettingsRowItem(
                    title = "提醒界面",
                    value = when (state.uiMode) {
                        ReminderUiMode.NONE -> "模式 A · 无界面静默"
                        ReminderUiMode.TRANSIENT_OVERLAY -> "模式 B · 定时消失轻弹窗"
                        ReminderUiMode.FULLSCREEN_FLASH -> "模式 C · 锁屏强提醒全屏"
                    },
                    onClick = { activeSheet = EditorSheet.UI_MODE }
                )
                SettingsRowItem(
                    title = "提示音源",
                    value = when (state.audioType) {
                        AudioType.NONE -> "无声"
                        AudioType.BUILT_IN -> BuiltInSound.fromKey(state.audioUri).displayName
                        AudioType.CUSTOM_FILE -> "本地自定义音频"
                    },
                    onClick = { activeSheet = EditorSheet.AUDIO }
                )
                SettingsRowItem(
                    title = "音频通道",
                    value = when (state.audioChannel) {
                        AudioChannel.ALARM -> "闹钟通道（穿透静音）"
                        AudioChannel.NOTIFICATION -> "通知通道（遵循静音）"
                        AudioChannel.MEDIA -> "媒体通道"
                    },
                    onClick = { activeSheet = EditorSheet.CHANNEL }
                )
                SettingsRowItem(
                    title = "震动反馈",
                    value = if (!state.vibrateEnabled) "关闭" else when (state.vibrationPattern) {
                        VibrationPattern.SHORT -> "短震"
                        VibrationPattern.LONG -> "长震"
                        VibrationPattern.RHYTHM -> "节奏震动"
                    },
                    onClick = { activeSheet = EditorSheet.VIBRATION },
                    showDivider = state.repeatMode == RepeatMode.INFINITE
                )
                if (state.repeatMode == RepeatMode.INFINITE) {
                    SettingsRowItem(
                        title = "稍后提醒（Snooze）",
                        value = "${state.snoozeDurationMs / 60_000L} 分钟 · 最多 ${state.maxSnoozeCount} 次",
                        onClick = { activeSheet = EditorSheet.SNOOZE },
                        showDivider = false
                    )
                }
            }

            SettingsSectionTitle("高级调度控制")
            SettingsGroupCard {
                SettingsSwitchItem(
                    title = "穿透全局睡眠免打扰",
                    subtitle = "适用于早起服药等重要提醒，不受免打扰时段跳过",
                    checked = state.bypassDnd,
                    onCheckedChange = viewModel::setBypassDnd
                )
                SettingsSwitchItem(
                    title = "闹钟级强抗休眠调度",
                    subtitle = if (state.repeatMode == RepeatMode.INFINITE) {
                        "无限强提醒默认启用 setAlarmClock() 保障锁屏唤醒"
                    } else {
                        "开启后会使用系统闹钟 API，状态栏将显示闹钟图标"
                    },
                    checked = state.useAlarmClock,
                    enabled = state.repeatMode != RepeatMode.INFINITE,
                    onCheckedChange = viewModel::setUseAlarmClock,
                    showDivider = state.uiMode == ReminderUiMode.NONE
                )
                if (state.uiMode == ReminderUiMode.NONE) {
                    SettingsSwitchItem(
                        title = "触发时弹出顶部横幅通知",
                        subtitle = "每次自动清除旧条并以新 ID 弹出，仅保留最新 1 条",
                        checked = state.showSilentNotification,
                        onCheckedChange = viewModel::setShowSilentNotification,
                        showDivider = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(
                onClick = {
                    viewModel.saveAndTestFiveSeconds { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                },
                enabled = state.canSave,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("保存并 5 秒后测试触发效果")
            }
        }
    }

    // Bottom Sheets for single-row selections
    activeSheet?.let { sheet ->
        ModalBottomSheet(
            onDismissRequest = { activeSheet = null },
            sheetState = rememberModalBottomSheetState()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (sheet) {
                    EditorSheet.REPEAT -> {
                        Text("重复方式", style = MaterialTheme.typography.titleMedium)
                        ChoiceRow("有限次提醒（适合模式 A / B）", state.repeatMode == RepeatMode.FINITE) {
                            viewModel.setRepeatMode(RepeatMode.FINITE)
                        }
                        if (state.repeatMode == RepeatMode.FINITE) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1, 2, 3, 5).forEach { c ->
                                    QuickCronPill("${c} 次", Modifier.weight(1f), selected = state.repeatCount == c) {
                                        viewModel.setRepeatCount(c)
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(500L to "间隔 0.5s", 1000L to "间隔 1s", 2000L to "间隔 2s").forEach { (ms, lbl) ->
                                    QuickCronPill(lbl, Modifier.weight(1f), selected = state.repeatIntervalMs == ms) {
                                        viewModel.setRepeatIntervalMs(ms)
                                    }
                                }
                            }
                        }
                        ChoiceRow("无限次强提醒（自动绑定模式 C 全屏）", state.repeatMode == RepeatMode.INFINITE) {
                            viewModel.setRepeatMode(RepeatMode.INFINITE)
                        }
                        if (state.repeatMode == RepeatMode.INFINITE) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(180_000L to "超时 3m", 300_000L to "超时 5m", 600_000L to "超时 10m").forEach { (ms, lbl) ->
                                    QuickCronPill(lbl, Modifier.weight(1f), selected = state.autoStopTimeoutMs == ms) {
                                        viewModel.setAutoStopTimeoutMs(ms)
                                    }
                                }
                            }
                        }
                    }

                    EditorSheet.UI_MODE -> {
                        Text("提醒界面形态", style = MaterialTheme.typography.titleMedium)
                        if (state.repeatMode == RepeatMode.FINITE) {
                            ChoiceRow("模式 A · 无界面静默触发", state.uiMode == ReminderUiMode.NONE) {
                                viewModel.setUiMode(ReminderUiMode.NONE)
                                activeSheet = null
                            }
                            ChoiceRow("模式 B · 亮屏定时消失轻弹窗", state.uiMode == ReminderUiMode.TRANSIENT_OVERLAY) {
                                viewModel.setUiMode(ReminderUiMode.TRANSIENT_OVERLAY)
                            }
                            if (state.uiMode == ReminderUiMode.TRANSIENT_OVERLAY) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    QuickCronPill("固定 3 秒", Modifier.weight(1f), selected = state.popupDismissMode == PopupDismissMode.FIXED_DURATION && state.popupDurationMs == 3_000L) {
                                        viewModel.setPopupDismissMode(PopupDismissMode.FIXED_DURATION)
                                        viewModel.setPopupDurationMs(3_000L)
                                    }
                                    QuickCronPill("跟随音频 +1s", Modifier.weight(1f), selected = state.popupDismissMode == PopupDismissMode.FOLLOW_AUDIO) {
                                        viewModel.setPopupDismissMode(PopupDismissMode.FOLLOW_AUDIO)
                                    }
                                }
                            }
                        } else {
                            ChoiceRow("模式 C · 锁屏强提醒全屏页（无限次强制绑定）", true) {
                                activeSheet = null
                            }
                        }
                    }

                    EditorSheet.AUDIO -> {
                        Text("选择提示音源（点选即试听）", style = MaterialTheme.typography.titleMedium)
                        ChoiceRow("无声（仅震动 / 界面）", state.audioType == AudioType.NONE) {
                            viewModel.setSilentAudio()
                            activeSheet = null
                        }
                        BuiltInSound.entries.forEach { sound ->
                            ChoiceRow(
                                label = sound.displayName,
                                selected = state.audioType == AudioType.BUILT_IN && state.audioUri == sound.key
                            ) {
                                viewModel.setBuiltInSound(sound)
                            }
                        }
                        Button(
                            onClick = {
                                activeSheet = null
                                audioPicker.launch(arrayOf("audio/*"))
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("从本机文件导入音频（SAF，≤10MB）")
                        }
                    }

                    EditorSheet.CHANNEL -> {
                        Text("音频通道策略", style = MaterialTheme.typography.titleMedium)
                        ChoiceRow("通知通道（遵循手机静音/震动 · 适合办公室）", state.audioChannel == AudioChannel.NOTIFICATION) {
                            viewModel.setAudioChannel(AudioChannel.NOTIFICATION)
                            activeSheet = null
                        }
                        ChoiceRow("闹钟通道（无视静音，确保听见）", state.audioChannel == AudioChannel.ALARM) {
                            viewModel.setAudioChannel(AudioChannel.ALARM)
                            activeSheet = null
                        }
                        ChoiceRow("媒体通道（跟随媒体/耳机音量）", state.audioChannel == AudioChannel.MEDIA) {
                            viewModel.setAudioChannel(AudioChannel.MEDIA)
                            activeSheet = null
                        }
                    }

                    EditorSheet.VIBRATION -> {
                        Text("震动模式", style = MaterialTheme.typography.titleMedium)
                        ChoiceRow("关闭震动", !state.vibrateEnabled) {
                            viewModel.setVibrateEnabled(false)
                            activeSheet = null
                        }
                        listOf(
                            VibrationPattern.SHORT to "短震",
                            VibrationPattern.LONG to "长震",
                            VibrationPattern.RHYTHM to "节奏震动"
                        ).forEach { (p, lbl) ->
                            ChoiceRow(lbl, state.vibrateEnabled && state.vibrationPattern == p) {
                                viewModel.setVibrateEnabled(true)
                                viewModel.setVibrationPattern(p)
                                activeSheet = null
                            }
                        }
                    }

                    EditorSheet.SNOOZE -> {
                        Text("稍后提醒（Snooze）时长", style = MaterialTheme.typography.titleMedium)
                        listOf(300_000L to "5 分钟", 600_000L to "10 分钟", 900_000L to "15 分钟").forEach { (ms, lbl) ->
                            ChoiceRow(lbl, state.snoozeDurationMs == ms) {
                                viewModel.setSnoozeDurationMs(ms)
                                activeSheet = null
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickCronPill(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ChoiceRow(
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
