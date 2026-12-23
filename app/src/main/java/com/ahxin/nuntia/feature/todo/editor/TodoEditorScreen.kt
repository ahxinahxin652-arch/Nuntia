package com.ahxin.nuntia.feature.todo.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.database.AudioChannel
import com.ahxin.nuntia.core.database.AudioType
import com.ahxin.nuntia.core.database.BuiltInSound
import com.ahxin.nuntia.core.database.PopupDismissMode
import com.ahxin.nuntia.core.database.TodoSubtask
import com.ahxin.nuntia.core.database.VibrationPattern
import com.ahxin.nuntia.feature.cron.editor.ReminderStylePreset
import com.ahxin.nuntia.ui.components.NuntiaSubTopBar
import com.ahxin.nuntia.ui.components.SettingsGroupCard
import com.ahxin.nuntia.ui.components.SettingsRowItem
import com.ahxin.nuntia.ui.components.SettingsSectionTitle
import com.ahxin.nuntia.ui.components.SettingsSwitchItem
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import com.ahxin.nuntia.ui.theme.StatusSuccess
import com.ahxin.nuntia.ui.theme.StatusWarning
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private enum class TodoEditorSheet {
    AUDIO, VIBRATION, CHANNEL, FINITE_REPEAT, POPUP_DURATION, ALARM_TIMEOUT
}

private val DATE_PICKER_DISPLAY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val TIME_PICKER_DISPLAY_FMT = DateTimeFormatter.ofPattern("HH:mm")
private val FULL_PREVIEW_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 待办事项新建与编辑页面。
 *
 * @description 严格参考定时任务编辑页视觉与交互骨架：采用 52dp 无标题紧凑顶栏（左返回 + 右主色胶囊保存），依次承载「标题 + 防误触宽间距子任务项」、「单次提醒时间设置（支持纯清单模式）」、「三档提醒方式（默认强闹钟）」与「声音与细节」。
 * @author Ahxin
 * @date 2026-12-22
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodoEditorScreen(
    todoId: Long,
    onBack: () -> Unit,
    viewModel: TodoEditorViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val motion = LocalNuntiaMotion.current

    var activeSheet by remember { mutableStateOf<TodoEditorSheet?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    LaunchedEffect(todoId) {
        viewModel.loadTodo(todoId)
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

    val zone = viewModel.currentZoneId()
    val nowMs = viewModel.nowMillis()
    val targetZdt = remember(state.reminderAtMillis, zone) {
        Instant.ofEpochMilli(state.reminderAtMillis).atZone(zone)
    }
    val today = remember(nowMs, zone) {
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    }

    val expandEnter = if (motion.level == AnimationLevel.NONE) {
        EnterTransition.None
    } else {
        expandVertically(
            animationSpec = tween(motion.screenSlideMs, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Top
        ) + fadeIn(tween(motion.screenFadeMs, easing = FastOutSlowInEasing))
    }
    val expandExit = if (motion.level == AnimationLevel.NONE) {
        ExitTransition.None
    } else {
        shrinkVertically(
            animationSpec = tween((motion.screenSlideMs * 0.85f).toInt().coerceAtLeast(60), easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Top
        ) + fadeOut(tween((motion.screenFadeMs * 0.75f).toInt().coerceAtLeast(45), easing = FastOutSlowInEasing))
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NuntiaSubTopBar(
                onBack = onBack,
                title = null,
                backContentDescription = "返回待办列表",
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
            // 1. 标题与子任务核对项卡片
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
                                    text = "待办标题（如：下午期末考试 / 出门办证）",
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

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "子任务项",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state.subtasks.isNotEmpty()) {
                            val doneCnt = state.subtasks.count { it.isCompleted }
                            Text(
                                text = "已完成 $doneCnt/${state.subtasks.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (doneCnt == state.subtasks.size) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // 各子任务保持 8dp 物理间距 + 46dp 最小行高，杜绝拥挤误触
                    if (state.subtasks.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.subtasks.forEach { sub ->
                                EditorSubtaskRow(
                                    subtask = sub,
                                    requestInitialFocus = state.newlyAddedSubtaskId == sub.id,
                                    onFocusConsumed = viewModel::consumeNewlyAddedSubtaskFocus,
                                    onToggleCheck = { viewModel.toggleSubtaskCompleted(sub.id) },
                                    onTitleChange = { text -> viewModel.updateSubtaskTitle(sub.id, text) },
                                    onNextAction = viewModel::addSubtask,
                                    onRemove = { viewModel.removeSubtask(sub.id) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .clickable(onClick = viewModel::addSubtask)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "添加子任务",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 2. 单次时间设置卡片（与定时任务编辑页「定时规则」卡片同级同构）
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "时间设置",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!state.hasReminder) {
                                Text(
                                    text = "未开启提醒时间，将作为随时查看的纯核对清单",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                        Switch(
                            checked = state.hasReminder,
                            onCheckedChange = viewModel::setHasReminder
                        )
                    }

                    AnimatedVisibility(
                        visible = state.hasReminder,
                        enter = expandEnter,
                        exit = expandExit
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // 2x2 快捷时间胶囊（参考 TaskEditorScreen 快捷构建布局）
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    QuickTimePill(
                                        text = "1 小时后",
                                        modifier = Modifier.weight(1f),
                                        onClick = { viewModel.applyQuickTimePreset(QuickTodoTimePreset.ONE_HOUR_LATER) }
                                    )
                                    QuickTimePill(
                                        text = viewModel.todaySlotLabel(),
                                        modifier = Modifier.weight(1f),
                                        onClick = { viewModel.applyQuickTimePreset(QuickTodoTimePreset.TODAY_SLOT) }
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    QuickTimePill(
                                        text = "明早 08:00",
                                        modifier = Modifier.weight(1f),
                                        onClick = { viewModel.applyQuickTimePreset(QuickTodoTimePreset.TOMORROW_MORNING) }
                                    )
                                    QuickTimePill(
                                        text = "明天 14:00",
                                        modifier = Modifier.weight(1f),
                                        onClick = { viewModel.applyQuickTimePreset(QuickTodoTimePreset.TOMORROW_AFTERNOON) }
                                    )
                                }
                            }

                            // 日期 + 时分直选双胶囊按钮
                            val dateDayHint = when (targetZdt.toLocalDate()) {
                                today -> "今天"
                                today.plusDays(1) -> "明天"
                                today.plusDays(2) -> "后天"
                                today.minusDays(1) -> "昨天"
                                else -> null
                            }
                            val dateLabel = buildString {
                                append(targetZdt.format(DATE_PICKER_DISPLAY_FMT))
                                if (dateDayHint != null) append(" ($dateDayHint)")
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DateTimeSelectorButton(
                                    icon = Icons.Rounded.CalendarToday,
                                    label = dateLabel,
                                    modifier = Modifier.weight(1.3f),
                                    onClick = { showDatePicker = true }
                                )
                                DateTimeSelectorButton(
                                    icon = Icons.Rounded.AccessTime,
                                    label = targetZdt.format(TIME_PICKER_DISPLAY_FMT),
                                    modifier = Modifier.weight(0.9f),
                                    onClick = { showTimePicker = true }
                                )
                            }

                            // 触发时刻状态预览条
                            val isFuture = state.reminderAtMillis > nowMs
                            val previewBg = if (isFuture) {
                                StatusSuccess.copy(alpha = 0.09f)
                            } else {
                                StatusWarning.copy(alpha = 0.13f)
                            }
                            val previewFg = if (isFuture) StatusSuccess else StatusWarning

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(previewBg)
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = if (isFuture) {
                                        "✓ 单次准点提醒（到期仅触发一次）"
                                    } else {
                                        "⚠ 所选时间已过，保存后将归入「已逾期」"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = previewFg,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "设定时刻：${targetZdt.format(FULL_PREVIEW_FMT)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 3. 提醒方式 + 4. 声音与细节（当开启时间提醒时平滑展示，默认选中「强闹钟」）
            AnimatedVisibility(
                visible = state.hasReminder,
                enter = expandEnter,
                exit = expandExit
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsSectionTitle("提醒方式")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TodoReminderStyleCard(
                            preset = ReminderStylePreset.LIGHT_BANNER,
                            icon = Icons.Rounded.NotificationsNone,
                            selected = state.reminderStyle == ReminderStylePreset.LIGHT_BANNER,
                            modifier = Modifier.weight(1f),
                            onClick = { viewModel.selectReminderStyle(ReminderStylePreset.LIGHT_BANNER) }
                        )
                        TodoReminderStyleCard(
                            preset = ReminderStylePreset.TRANSIENT_POPUP,
                            icon = Icons.Rounded.PictureInPictureAlt,
                            selected = state.reminderStyle == ReminderStylePreset.TRANSIENT_POPUP,
                            modifier = Modifier.weight(1f),
                            onClick = { viewModel.selectReminderStyle(ReminderStylePreset.TRANSIENT_POPUP) }
                        )
                        TodoReminderStyleCard(
                            preset = ReminderStylePreset.STRONG_ALARM,
                            icon = Icons.Rounded.Alarm,
                            selected = state.reminderStyle == ReminderStylePreset.STRONG_ALARM,
                            modifier = Modifier.weight(1f),
                            onClick = { viewModel.selectReminderStyle(ReminderStylePreset.STRONG_ALARM) }
                        )
                    }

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
                            onClick = { activeSheet = TodoEditorSheet.AUDIO }
                        )
                        SettingsRowItem(
                            icon = Icons.Rounded.Vibration,
                            title = "震动反馈",
                            value = if (!state.vibrateEnabled) "关闭" else when (state.vibrationPattern) {
                                VibrationPattern.SHORT -> "短震"
                                VibrationPattern.LONG -> "长震"
                                VibrationPattern.RHYTHM -> "节奏震动"
                            },
                            onClick = { activeSheet = TodoEditorSheet.VIBRATION }
                        )
                        SettingsRowItem(
                            title = "音频通道",
                            value = when (state.audioChannel) {
                                AudioChannel.ALARM -> "闹钟通道"
                                AudioChannel.NOTIFICATION -> "通知通道"
                                AudioChannel.MEDIA -> "媒体通道"
                            },
                            onClick = { activeSheet = TodoEditorSheet.CHANNEL }
                        )

                        when (state.reminderStyle) {
                            ReminderStylePreset.LIGHT_BANNER -> {
                                SettingsRowItem(
                                    title = "播报次数与间隔",
                                    value = "${state.repeatCount} 次 · 间隔 ${formatTodoIntervalSec(state.repeatIntervalMs)}",
                                    onClick = { activeSheet = TodoEditorSheet.FINITE_REPEAT }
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
                                    onClick = { activeSheet = TodoEditorSheet.POPUP_DURATION }
                                )
                                SettingsRowItem(
                                    title = "播报次数与间隔",
                                    value = "${state.repeatCount} 次 · 间隔 ${formatTodoIntervalSec(state.repeatIntervalMs)}",
                                    onClick = { activeSheet = TodoEditorSheet.FINITE_REPEAT }
                                )
                            }
                            ReminderStylePreset.STRONG_ALARM -> {
                                SettingsRowItem(
                                    title = "自动停止超时",
                                    value = "${state.autoStopTimeoutMs / 60_000L} 分钟",
                                    onClick = { activeSheet = TodoEditorSheet.ALARM_TIMEOUT }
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
        }
    }

    if (showDatePicker) {
        val initialUtcMillis = remember(targetZdt) {
            targetZdt.toLocalDate()
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialUtcMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { viewModel.updateDateFromUtcPicker(it) }
                        showDatePicker = false
                    }
                ) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("取消")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = targetZdt.hour,
            initialMinute = targetZdt.minute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("选择提醒时刻", style = MaterialTheme.typography.titleMedium) },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TimePicker(state = timePickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateTimeOfDay(timePickerState.hour, timePickerState.minute)
                        showTimePicker = false
                    }
                ) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text("取消")
                }
            }
        )
    }

    activeSheet?.let { sheet ->
        ModalBottomSheet(
            onDismissRequest = { activeSheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (sheet) {
                    TodoEditorSheet.AUDIO -> {
                        Text("提示音", style = MaterialTheme.typography.titleMedium)
                        TodoChoiceRow("无声", state.audioType == AudioType.NONE) {
                            viewModel.setSilentAudio()
                            activeSheet = null
                        }
                        BuiltInSound.entries.forEach { sound ->
                            TodoChoiceRow(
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

                    TodoEditorSheet.VIBRATION -> {
                        Text("震动反馈", style = MaterialTheme.typography.titleMedium)
                        TodoChoiceRow("关闭", !state.vibrateEnabled) {
                            viewModel.setVibrateEnabled(false)
                            activeSheet = null
                        }
                        listOf(
                            VibrationPattern.SHORT to "短震",
                            VibrationPattern.LONG to "长震",
                            VibrationPattern.RHYTHM to "节奏震动"
                        ).forEach { (p, lbl) ->
                            TodoChoiceRow(lbl, state.vibrateEnabled && state.vibrationPattern == p) {
                                viewModel.setVibrateEnabled(true)
                                viewModel.setVibrationPattern(p)
                                activeSheet = null
                            }
                        }
                    }

                    TodoEditorSheet.CHANNEL -> {
                        Text("音频通道", style = MaterialTheme.typography.titleMedium)
                        TodoChoiceRow("闹钟通道", state.audioChannel == AudioChannel.ALARM) {
                            viewModel.setAudioChannel(AudioChannel.ALARM)
                            activeSheet = null
                        }
                        TodoChoiceRow("通知通道", state.audioChannel == AudioChannel.NOTIFICATION) {
                            viewModel.setAudioChannel(AudioChannel.NOTIFICATION)
                            activeSheet = null
                        }
                        TodoChoiceRow("媒体通道", state.audioChannel == AudioChannel.MEDIA) {
                            viewModel.setAudioChannel(AudioChannel.MEDIA)
                            activeSheet = null
                        }
                    }

                    TodoEditorSheet.FINITE_REPEAT -> {
                        Text("播报次数与间隔", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "播报次数",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 3, 5).forEach { c ->
                                QuickTimePill("${c} 次", Modifier.weight(1f), selected = state.repeatCount == c) {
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
                                QuickTimePill(lbl, Modifier.weight(1f), selected = state.repeatIntervalMs == ms) {
                                    viewModel.setRepeatIntervalMs(ms)
                                }
                            }
                        }
                    }

                    TodoEditorSheet.POPUP_DURATION -> {
                        Text("弹窗停留时长", style = MaterialTheme.typography.titleMedium)
                        TodoChoiceRow(
                            label = "固定 3 秒",
                            selected = state.popupDismissMode == PopupDismissMode.FIXED_DURATION
                        ) {
                            viewModel.setPopupDismissMode(PopupDismissMode.FIXED_DURATION)
                            viewModel.setPopupDurationMs(3_000L)
                            activeSheet = null
                        }
                        TodoChoiceRow(
                            label = "跟随音频 +1 秒",
                            selected = state.popupDismissMode == PopupDismissMode.FOLLOW_AUDIO
                        ) {
                            viewModel.setPopupDismissMode(PopupDismissMode.FOLLOW_AUDIO)
                            activeSheet = null
                        }
                    }

                    TodoEditorSheet.ALARM_TIMEOUT -> {
                        Text("自动停止超时", style = MaterialTheme.typography.titleMedium)
                        listOf(180_000L to "3 分钟", 300_000L to "5 分钟", 600_000L to "10 分钟").forEach { (ms, lbl) ->
                            TodoChoiceRow(lbl, state.autoStopTimeoutMs == ms) {
                                viewModel.setAutoStopTimeoutMs(ms)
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
private fun EditorSubtaskRow(
    subtask: TodoSubtask,
    requestInitialFocus: Boolean,
    onFocusConsumed: () -> Unit,
    onToggleCheck: () -> Unit,
    onTitleChange: (String) -> Unit,
    onNextAction: () -> Unit,
    onRemove: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(requestInitialFocus) {
        if (requestInitialFocus) {
            runCatching { focusRequester.requestFocus() }
            onFocusConsumed()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 46.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(7.dp))
                .clickable(onClick = onToggleCheck),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .then(
                        if (subtask.isCompleted) {
                            Modifier.background(StatusSuccess)
                        } else {
                            Modifier.border(
                                width = 1.6.dp,
                                color = MaterialTheme.colorScheme.outline,
                                shape = RoundedCornerShape(6.dp)
                            )
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (subtask.isCompleted) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        BasicTextField(
            value = subtask.title,
            onValueChange = onTitleChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = if (subtask.isCompleted) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                textDecoration = if (subtask.isCompleted) TextDecoration.LineThrough else TextDecoration.None
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { onNextAction() }),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester),
            decorationBox = { inner ->
                if (subtask.title.isEmpty()) {
                    Text(
                        text = "输入子任务核对内容…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    )
                }
                inner()
            }
        )

        IconButton(
            onClick = onRemove,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "移除子任务",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

@Composable
private fun DateTimeSelectorButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(
                width = 0.8.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(13.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(17.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TodoReminderStyleCard(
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

private fun formatTodoIntervalSec(ms: Long): String = when {
    ms % 1_000L == 0L -> "${ms / 1_000L}s"
    else -> "${ms / 1000.0}s"
}

@Composable
private fun QuickTimePill(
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
private fun TodoChoiceRow(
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
