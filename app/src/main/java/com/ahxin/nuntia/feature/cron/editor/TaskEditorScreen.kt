package com.ahxin.nuntia.feature.cron.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.ahxin.nuntia.core.database.VibrationPattern
import com.ahxin.nuntia.ui.components.NuntiaBottomSheet
import com.ahxin.nuntia.ui.components.NuntiaOutlinedSingleLineTextField
import com.ahxin.nuntia.ui.components.NuntiaSingleLineTextField
import com.ahxin.nuntia.ui.components.NuntiaSubTopBar
import com.ahxin.nuntia.ui.components.SettingsGroupCard
import com.ahxin.nuntia.ui.components.SettingsRowItem
import com.ahxin.nuntia.ui.components.SettingsSectionTitle
import com.ahxin.nuntia.ui.components.SettingsSwitchItem
import com.ahxin.nuntia.ui.theme.StatusError
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

private enum class EditorSheet {
    SCHEDULE_PREVIEW, AUDIO, VIBRATION, CHANNEL, FINITE_REPEAT, POPUP_DURATION, ALARM_TIMEOUT, SNOOZE
}

/**
 * 任务新建与编辑页面（S2）。
 *
 * @description 采用 52dp 极简无标题紧凑顶栏（左返回箭头 + 右主色胶囊保存）、可展开第 2–5 次的紧凑触发预览条，以及「三档可视化提醒方式直选 + 对应配置项实时切换直展」极简交互，去噪所有冗余说明文案并统一分组间距节奏。
 * @author Ahxin
 * @date 2026-11-24
 */
@Composable
fun TaskEditorScreen(
    taskId: Long,
    onBack: () -> Unit,
    viewModel: TaskEditorViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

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
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NuntiaSubTopBar(
                onBack = onBack,
                title = null,
                backContentDescription = "返回任务列表",
                isScrolled = scrollState.value > 0,
                actions = {
                    val saveEnabled = state.canSave
                    Surface(
                        onClick = { viewModel.save { onBack() } },
                        enabled = saveEnabled,
                        shape = RoundedCornerShape(17.dp),
                        color = if (saveEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "保存",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (saveEnabled) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 32.dp)
        ) {
            // 快捷预设模板横滑胶囊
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

            Spacer(modifier = Modifier.height(12.dp))

            // 标题与正文卡片
            SettingsGroupCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    NuntiaSingleLineTextField(
                        value = state.title,
                        onValueChange = viewModel::updateTitle,
                        placeholder = "提醒标题",
                        fixedHeight = 28.dp,
                        textStyle = MaterialTheme.typography.titleMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        placeholderStyle = MaterialTheme.typography.titleMedium
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    NuntiaSingleLineTextField(
                        value = state.content,
                        onValueChange = viewModel::updateContent,
                        placeholder = "补充正文说明（选填）",
                        fixedHeight = 24.dp,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        placeholderStyle = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 5 位 Cron 定时规则与紧凑可折叠触发预览（展开展示第 2–5 次）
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
                            text = "定时规则",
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
                        NuntiaOutlinedSingleLineTextField(
                            value = state.cronExpr,
                            onValueChange = viewModel::updateCronExpr,
                            placeholder = "分 时 日 月 周，如 */20 8-10 * * 1-5",
                            fixedHeight = 52.dp,
                            isError = state.validation !is CronValidationResult.Valid,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontFamily = FontFamily.Monospace
                            ),
                            placeholderStyle = MaterialTheme.typography.bodyMedium,
                            shape = RoundedCornerShape(14.dp)
                        )
                    } else {
                        val normalizedExpr = state.cronExpr.trim()
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CronTemplates.quickBuildTemplates.chunked(2).forEach { rowTemplates ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    rowTemplates.forEach { tpl ->
                                        QuickCronPill(
                                            text = tpl.label,
                                            modifier = Modifier.weight(1f),
                                            selected = normalizedExpr == tpl.cronExpr
                                        ) {
                                            viewModel.updateCronExpr(tpl.cronExpr)
                                        }
                                    }
                                    if (rowTemplates.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    when (val v = state.validation) {
                        is CronValidationResult.Valid -> {
                            ScheduleSummaryFooter(
                                description = v.description,
                                firstPreview = state.previewStrings.firstOrNull(),
                                previewCount = state.previewStrings.size,
                                onOpenPreview = { activeSheet = EditorSheet.SCHEDULE_PREVIEW }
                            )
                        }
                        is CronValidationResult.SyntaxError -> {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Text(
                                text = "✕ ${v.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusError
                            )
                        }
                    }
                }
            }

            // 提醒方式（三档极简卡片，与设置页统一 section 间距节奏）
            SettingsSectionTitle("提醒方式")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ReminderStyleCard(
                    preset = ReminderStylePreset.LIGHT_BANNER,
                    icon = Icons.Rounded.NotificationsNone,
                    selected = state.reminderStyle == ReminderStylePreset.LIGHT_BANNER,
                    modifier = Modifier.weight(1f),
                    onClick = { viewModel.selectReminderStyle(ReminderStylePreset.LIGHT_BANNER) }
                )
                ReminderStyleCard(
                    preset = ReminderStylePreset.TRANSIENT_POPUP,
                    icon = Icons.Rounded.PictureInPictureAlt,
                    selected = state.reminderStyle == ReminderStylePreset.TRANSIENT_POPUP,
                    modifier = Modifier.weight(1f),
                    onClick = { viewModel.selectReminderStyle(ReminderStylePreset.TRANSIENT_POPUP) }
                )
                ReminderStyleCard(
                    preset = ReminderStylePreset.STRONG_ALARM,
                    icon = Icons.Rounded.Alarm,
                    selected = state.reminderStyle == ReminderStylePreset.STRONG_ALARM,
                    modifier = Modifier.weight(1f),
                    onClick = { viewModel.selectReminderStyle(ReminderStylePreset.STRONG_ALARM) }
                )
            }

            // 声音与细节（不折叠，随上方所选提醒方式动态切换对应配置项）
            SettingsSectionTitle("声音与细节")
            SettingsGroupCard {
                SettingsRowItem(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    title = "提示音",
                    value = when (state.audioType) {
                        AudioType.NONE -> "无声"
                        AudioType.BUILT_IN -> BuiltInSound.fromKey(state.audioUri).displayName
                        AudioType.CUSTOM_FILE -> "自定义音频"
                    },
                    onClick = { activeSheet = EditorSheet.AUDIO }
                )
                SettingsRowItem(
                    icon = Icons.Rounded.Vibration,
                    title = "震动反馈",
                    value = if (!state.vibrateEnabled) "关闭" else when (state.vibrationPattern) {
                        VibrationPattern.SHORT -> "短震"
                        VibrationPattern.LONG -> "长震"
                        VibrationPattern.RHYTHM -> "节奏震动"
                    },
                    onClick = { activeSheet = EditorSheet.VIBRATION }
                )
                SettingsRowItem(
                    title = "音频通道",
                    value = when (state.audioChannel) {
                        AudioChannel.ALARM -> "闹钟通道"
                        AudioChannel.NOTIFICATION -> "通知通道"
                        AudioChannel.MEDIA -> "媒体通道"
                    },
                    onClick = { activeSheet = EditorSheet.CHANNEL }
                )

                when (state.reminderStyle) {
                    ReminderStylePreset.LIGHT_BANNER -> {
                        SettingsRowItem(
                            title = "播报次数与间隔",
                            value = "${state.repeatCount} 次 · 间隔 ${formatIntervalSec(state.repeatIntervalMs)}",
                            onClick = { activeSheet = EditorSheet.FINITE_REPEAT }
                        )
                        SettingsSwitchItem(
                            title = "弹出顶部横幅通知",
                            checked = state.showSilentNotification,
                            onCheckedChange = viewModel::setShowSilentNotification
                        )
                    }
                    ReminderStylePreset.TRANSIENT_POPUP -> {
                        SettingsRowItem(
                            title = "弹窗停留时长",
                            value = if (state.popupDismissMode == PopupDismissMode.FOLLOW_AUDIO) {
                                "跟随音频 +1 秒"
                            } else {
                                "固定 3 秒"
                            },
                            onClick = { activeSheet = EditorSheet.POPUP_DURATION }
                        )
                        SettingsRowItem(
                            title = "播报次数与间隔",
                            value = "${state.repeatCount} 次 · 间隔 ${formatIntervalSec(state.repeatIntervalMs)}",
                            onClick = { activeSheet = EditorSheet.FINITE_REPEAT }
                        )
                    }
                    ReminderStylePreset.STRONG_ALARM -> {
                        SettingsRowItem(
                            title = "自动停止超时",
                            value = "${state.autoStopTimeoutMs / 60_000L} 分钟",
                            onClick = { activeSheet = EditorSheet.ALARM_TIMEOUT }
                        )
                        SettingsRowItem(
                            title = "稍后提醒",
                            value = if (state.maxSnoozeCount == 0) {
                                "关闭"
                            } else {
                                "${state.snoozeDurationMs / 60_000L} 分钟 · 最多 ${state.maxSnoozeCount} 次"
                            },
                            onClick = { activeSheet = EditorSheet.SNOOZE }
                        )
                    }
                }

                SettingsSwitchItem(
                    title = "穿透全局睡眠免打扰",
                    checked = state.bypassDnd,
                    onCheckedChange = viewModel::setBypassDnd,
                    showDivider = false
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(
                onClick = {
                    viewModel.saveAndTestFiveSeconds { msg ->
                        scope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                },
                enabled = state.canSave,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                Text(
                    text = "保存并 5 秒后测试",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }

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
                    EditorSheet.SCHEDULE_PREVIEW -> {
                        val validDesc = (state.validation as? CronValidationResult.Valid)?.description
                        SchedulePreviewSheetContent(
                            cronExpr = state.cronExpr.trim(),
                            description = validDesc,
                            previews = state.previewStrings
                        )
                    }

                    EditorSheet.AUDIO -> {
                        Text("提示音", style = MaterialTheme.typography.titleMedium)
                        ChoiceRow("无声", state.audioType == AudioType.NONE) {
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
                            Text("从本机导入音频")
                        }
                    }

                    EditorSheet.VIBRATION -> {
                        Text("震动反馈", style = MaterialTheme.typography.titleMedium)
                        ChoiceRow("关闭", !state.vibrateEnabled) {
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

                    EditorSheet.CHANNEL -> {
                        Text("音频通道", style = MaterialTheme.typography.titleMedium)
                        ChoiceRow("通知通道", state.audioChannel == AudioChannel.NOTIFICATION) {
                            viewModel.setAudioChannel(AudioChannel.NOTIFICATION)
                            activeSheet = null
                        }
                        ChoiceRow("闹钟通道", state.audioChannel == AudioChannel.ALARM) {
                            viewModel.setAudioChannel(AudioChannel.ALARM)
                            activeSheet = null
                        }
                        ChoiceRow("媒体通道", state.audioChannel == AudioChannel.MEDIA) {
                            viewModel.setAudioChannel(AudioChannel.MEDIA)
                            activeSheet = null
                        }
                    }

                    EditorSheet.FINITE_REPEAT -> {
                        Text("播报次数与间隔", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "播报次数",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 3, 5).forEach { c ->
                                QuickCronPill("${c} 次", Modifier.weight(1f), selected = state.repeatCount == c) {
                                    viewModel.setRepeatCount(c)
                                }
                            }
                        }
                        Text(
                            text = "单次播报间隔",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(500L to "0.5 秒", 1000L to "1 秒", 2000L to "2 秒").forEach { (ms, lbl) ->
                                QuickCronPill(lbl, Modifier.weight(1f), selected = state.repeatIntervalMs == ms) {
                                    viewModel.setRepeatIntervalMs(ms)
                                }
                            }
                        }
                    }

                    EditorSheet.POPUP_DURATION -> {
                        Text("弹窗停留时长", style = MaterialTheme.typography.titleMedium)
                        ChoiceRow(
                            label = "固定 3 秒",
                            selected = state.popupDismissMode == PopupDismissMode.FIXED_DURATION
                        ) {
                            viewModel.setPopupDismissMode(PopupDismissMode.FIXED_DURATION)
                            viewModel.setPopupDurationMs(3_000L)
                            activeSheet = null
                        }
                        ChoiceRow(
                            label = "跟随音频 +1 秒",
                            selected = state.popupDismissMode == PopupDismissMode.FOLLOW_AUDIO
                        ) {
                            viewModel.setPopupDismissMode(PopupDismissMode.FOLLOW_AUDIO)
                            activeSheet = null
                        }
                    }

                    EditorSheet.ALARM_TIMEOUT -> {
                        Text("自动停止超时", style = MaterialTheme.typography.titleMedium)
                        listOf(180_000L to "3 分钟", 300_000L to "5 分钟", 600_000L to "10 分钟").forEach { (ms, lbl) ->
                            ChoiceRow(lbl, state.autoStopTimeoutMs == ms) {
                                viewModel.setAutoStopTimeoutMs(ms)
                                activeSheet = null
                            }
                        }
                    }

                    EditorSheet.SNOOZE -> {
                        Text("稍后提醒", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "延迟时长",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(300_000L to "5 分钟", 600_000L to "10 分钟", 900_000L to "15 分钟").forEach { (ms, lbl) ->
                                QuickCronPill(lbl, Modifier.weight(1f), selected = state.snoozeDurationMs == ms) {
                                    viewModel.setSnoozeDurationMs(ms)
                                }
                            }
                        }
                        Text(
                            text = "最多允许次数",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "关闭", 1 to "1 次", 3 to "3 次", 5 to "5 次").forEach { (cnt, lbl) ->
                                QuickCronPill(lbl, Modifier.weight(1f), selected = state.maxSnoozeCount == cnt) {
                                    viewModel.setMaxSnoozeCount(cnt)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 定时规则卡片底部极简摘要区（对齐全站极简灰白靛蓝风格）：
 * 完整展示多行自然语言频率（绝不截断），整块区域（频率 + 下次触发 + 预览 5 次 ›）均为大热区可点击，轻触任意位置即可拉起未来 5 次时刻表抽屉。
 */
@Composable
private fun ScheduleSummaryFooter(
    description: String,
    firstPreview: String?,
    previewCount: Int,
    onOpenPreview: () -> Unit
) {
    val canPreview = previewCount > 0 && firstPreview != null
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = canPreview, onClick = onOpenPreview)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (firstPreview != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "下次：$firstPreview",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (previewCount > 0) {
                        Text(
                            text = "预览 $previewCount 次 ›",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

/**
 * 未来 5 次预计触发时刻表底部抽屉内容。
 */
@Composable
private fun SchedulePreviewSheetContent(
    cronExpr: String,
    description: String?,
    previews: List<String>
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "未来 ${previews.size} 次预计触发",
            style = MaterialTheme.typography.titleMedium
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = cronExpr,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    if (!description.isNullOrBlank()) {
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        previews.forEachIndexed { index, timeStr ->
            val isFirst = index == 0
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isFirst) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(
                                if (isFirst) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = (index + 1).toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isFirst) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = timeStr,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = if (isFirst) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isFirst) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
                if (isFirst) {
                    Text(
                        text = "下一次",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun ReminderStyleCard(
    preset: ReminderStylePreset,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val borderWidth = if (selected) 1.5.dp else 0.5.dp

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(width = borderWidth, color = borderColor, shape = RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = preset.title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

private fun formatIntervalSec(ms: Long): String = when {
    ms % 1_000L == 0L -> "${ms / 1_000L}s"
    else -> "${ms / 1000.0}s"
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
