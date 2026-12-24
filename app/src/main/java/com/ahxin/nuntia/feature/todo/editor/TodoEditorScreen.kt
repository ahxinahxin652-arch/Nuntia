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
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.database.AudioChannel
import com.ahxin.nuntia.core.database.AudioType
import com.ahxin.nuntia.core.database.BuiltInSound
import com.ahxin.nuntia.core.database.PopupDismissMode
import com.ahxin.nuntia.core.database.TodoSubtask
import com.ahxin.nuntia.core.database.VibrationPattern
import com.ahxin.nuntia.feature.cron.editor.ReminderStylePreset
import com.ahxin.nuntia.ui.components.NuntiaBottomSheet
import com.ahxin.nuntia.ui.components.NuntiaReorderableSubtaskList
import com.ahxin.nuntia.ui.components.NuntiaSingleLineTextField
import com.ahxin.nuntia.ui.components.NuntiaSubTopBar
import com.ahxin.nuntia.ui.components.NuntiaTimePickerDialog
import com.ahxin.nuntia.ui.components.SettingsGroupCard
import com.ahxin.nuntia.ui.components.SettingsRowItem
import com.ahxin.nuntia.ui.components.SettingsSectionTitle
import com.ahxin.nuntia.ui.components.SettingsSwitchItem
import com.ahxin.nuntia.ui.components.formatTwelveHourTime
import com.ahxin.nuntia.ui.components.nuntiaKeepKeyboardOnTap
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import com.ahxin.nuntia.ui.theme.StatusSuccess
import com.ahxin.nuntia.ui.theme.StatusWarning
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private enum class TodoEditorSheet {
    AUDIO, VIBRATION, CHANNEL, FINITE_REPEAT, POPUP_DURATION, ALARM_TIMEOUT
}

private val DATE_PICKER_DISPLAY_FMT = DateTimeFormatter.ofPattern("yyyy年MM月dd日")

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
    val isHydrating = todoId > 0L && (state.isLoading || state.todoId != todoId)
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
        modifier = Modifier.imePadding(),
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
                    IconButton(
                        onClick = viewModel::togglePinned
                    ) {
                        Icon(
                            imageVector = if (state.isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (state.isPinned) "取消置顶" else "固定置顶",
                            tint = if (state.isPinned) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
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
        if (isHydrating) {
            // 编辑已有待办加载 Room 数据前保持干净背景占位，杜绝开关先开后关与表单塌缩闪烁
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
            return@Scaffold
        }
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
                    NuntiaSingleLineTextField(
                        value = state.title,
                        onValueChange = viewModel::updateTitle,
                        placeholder = "待办标题（如：下午期末考试 / 出门办证）",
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

                    // 各子任务保持 8dp 物理间距 + 46dp 最小行高，复用统一长按浮起拖拽排序组件（方案 B）
                    if (state.subtasks.isNotEmpty()) {
                        NuntiaReorderableSubtaskList(
                            items = state.subtasks,
                            itemKey = { it.id },
                            onReorder = viewModel::reorderSubtasks,
                            spacing = 8.dp,
                            enabled = state.subtasks.size > 1,
                            modifier = Modifier.padding(bottom = 8.dp)
                        ) { sub, isDragging ->
                            EditorSubtaskRow(
                                subtask = sub,
                                isDragging = isDragging,
                                requestInitialFocus = state.newlyAddedSubtaskId == sub.id,
                                onFocusConsumed = viewModel::consumeNewlyAddedSubtaskFocus,
                                onToggleCheck = { viewModel.toggleSubtaskCompleted(sub.id) },
                                onTitleChange = { text -> viewModel.updateSubtaskTitle(sub.id, text) },
                                onNextAction = viewModel::addSubtask,
                                onRemove = { viewModel.removeSubtask(sub.id) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .nuntiaKeepKeyboardOnTap()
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

            // 2. 极简瑞士大字号时刻卡片（大号可点击时刻胶囊 + 相对倒计时 + 日期选择条）
            SettingsGroupCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "提醒时间",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                        val isFuture = state.reminderAtMillis > nowMs
                        val relativePillText = if (isFuture) {
                            formatRelativeFuture(state.reminderAtMillis - nowMs)
                        } else {
                            "所选时间已过"
                        }
                        val relativePillBg = if (isFuture) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        } else {
                            StatusWarning.copy(alpha = 0.14f)
                        }
                        val relativePillFg = if (isFuture) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            StatusWarning
                        }

                        val dateDayHint = when (targetZdt.toLocalDate()) {
                            today -> "今天"
                            today.plusDays(1) -> "明天"
                            today.plusDays(2) -> "后天"
                            today.minusDays(1) -> "昨天"
                            else -> null
                        }
                        val weekHint = formatChineseWeekday(targetZdt.dayOfWeek)
                        val dateSubHint = buildString {
                            append(" · ")
                            append(weekHint)
                            if (dateDayHint != null) {
                                append(" · ")
                                append(dateDayHint)
                            }
                        }

                        val twelveHour = remember(targetZdt) {
                            formatTwelveHourTime(targetZdt.hour, targetZdt.minute)
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            // 主视觉行：大号可点击时刻胶囊（上午/下午 + 12小时制大字号 + 右箭头） + 相对状态胶囊
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                        .border(
                                            width = 0.8.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(16.dp)
                                        )
                                        .clickable { showTimePicker = true }
                                        .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = twelveHour.periodLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = twelveHour.clockDigits,
                                        fontSize = 34.sp,
                                        lineHeight = 38.sp,
                                        letterSpacing = (-0.5).sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "修改时刻",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(relativePillBg)
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = relativePillText,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = relativePillFg,
                                        maxLines = 1
                                    )
                                }
                            }

                            // 日期选择条（同质感可点击容器）
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                                    .border(
                                        width = 0.8.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .clickable { showDatePicker = true }
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CalendarToday,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = targetZdt.format(DATE_PICKER_DISPLAY_FMT),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = dateSubHint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = "修改日期",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.size(18.dp)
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
            initialSelectedDateMillis = initialUtcMillis,
            initialDisplayMode = DisplayMode.Picker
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
            DatePicker(
                state = datePickerState,
                showModeToggle = false
            )
        }
    }

    if (showTimePicker) {
        NuntiaTimePickerDialog(
            initialHour = targetZdt.hour,
            initialMinute = targetZdt.minute,
            onDismissRequest = { showTimePicker = false },
            onConfirm = { hour, minute ->
                viewModel.updateTimeOfDay(hour, minute)
                showTimePicker = false
            }
        )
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
    isDragging: Boolean,
    requestInitialFocus: Boolean,
    onFocusConsumed: () -> Unit,
    onToggleCheck: () -> Unit,
    onTitleChange: (String) -> Unit,
    onNextAction: () -> Unit,
    onRemove: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    var isFieldFocused by remember { mutableStateOf(false) }

    LaunchedEffect(requestInitialFocus) {
        if (requestInitialFocus) {
            runCatching { focusRequester.requestFocus() }
            onFocusConsumed()
        }
    }

    val rowBg = if (isDragging) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 46.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(rowBg)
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

        // 未聚焦时以轻触聚焦覆盖层拦截 BasicTextField 默认长按放大镜，使长按整行顺畅透传至复用拖拽排序组件
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            NuntiaSingleLineTextField(
                value = subtask.title,
                onValueChange = onTitleChange,
                placeholder = "输入子任务核对内容…",
                fixedHeight = 24.dp,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = if (subtask.isCompleted) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    textDecoration = if (subtask.isCompleted) TextDecoration.LineThrough else TextDecoration.None
                ),
                placeholderStyle = MaterialTheme.typography.bodyMedium,
                placeholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { onNextAction() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { isFieldFocused = it.isFocused }
            )
            if (!isFieldFocused && !isDragging) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { runCatching { focusRequester.requestFocus() } }
                        )
                )
            }
        }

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

private fun formatChineseWeekday(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}

private fun formatRelativeFuture(deltaMs: Long): String {
    val totalMinutes = (deltaMs / 60_000L).coerceAtLeast(1L)
    return when {
        totalMinutes < 60L -> "${totalMinutes} 分钟后"
        totalMinutes < 24L * 60L -> {
            val h = totalMinutes / 60L
            val m = totalMinutes % 60L
            if (m == 0L) "${h} 小时后" else "${h} 小时 ${m} 分后"
        }
        else -> {
            val d = totalMinutes / (24L * 60L)
            "${d} 天后"
        }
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
