package com.ahxin.nuntia.feature.cron.list

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayCircleOutline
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.cron.CronTemplates
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.feature.settings.PermissionChecker
import com.ahxin.nuntia.ui.components.LocalNuntiaSnackbarHostState
import com.ahxin.nuntia.ui.components.NuntiaBottomSheet
import com.ahxin.nuntia.ui.components.NuntiaTabTopBar
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import com.ahxin.nuntia.ui.theme.StatusWarning
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    onEditTask: (Long) -> Unit,
    onOpenPermissions: () -> Unit,
    viewModel: HomeViewModel = koinViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sharedSnackbarHostState = LocalNuntiaSnackbarHostState.current
    val localSnackbarHostState = remember { SnackbarHostState() }
    val snackbarHostState = sharedSnackbarHostState ?: localSnackbarHostState
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var permRefreshTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permRefreshTick++
    }
    val permStatus = remember(permRefreshTick, uiState.autoStartVerified, uiState.backgroundPopupVerified) {
        PermissionChecker.check(
            context = context,
            autoStartVerified = uiState.autoStartVerified,
            backgroundPopupVerified = uiState.backgroundPopupVerified
        )
    }

    var showPauseSheet by remember { mutableStateOf(false) }
    var actionTask by remember { mutableStateOf<HomeTaskUiModel?>(null) }
    var revealedTaskId by remember { mutableStateOf<Long?>(null) }

    // 列表开始垂直滚动时自动合起已左滑展开的频率面板
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && revealedTaskId != null) {
            revealedTaskId = null
        }
    }

    val topBarSubtitle = when {
        uiState.isLoading -> " "
        uiState.isGlobalPaused -> {
            val resumeText = Instant.ofEpochMilli(uiState.globalPauseUntil!!)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("HH:mm"))
            "全局已暂停 · $resumeText 自动恢复"
        }
        uiState.activeCount == 0 -> "暂无开启中的定时任务"
        else -> "${uiState.activeCount} 项开启 · 最近 ${uiState.earliestCountdown ?: ""}"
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
                title = "任务",
                subtitle = topBarSubtitle,
                isScrolled = listState.canScrollBackward,
                actions = {
                    IconButton(
                        onClick = { showPauseSheet = true },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                    ) {
                        Icon(
                            imageVector = if (uiState.isGlobalPaused) Icons.Rounded.PlayCircleOutline else Icons.Rounded.PauseCircleOutline,
                            contentDescription = "全局临时暂停",
                            tint = if (uiState.isGlobalPaused) StatusWarning else MaterialTheme.colorScheme.onSurfaceVariant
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
                .padding(horizontal = 16.dp)
                .padding(top = 6.dp)
        ) {
            // 精简单行权限提示横幅：将全部 7 项核心权限统一计入未完善数量
            if (permStatus.missingCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(StatusWarning.copy(alpha = 0.14f))
                        .clickable(onClick = onOpenPermissions)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "有 ${permStatus.missingCount} 项提醒权限未完善",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusWarning,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "去处理 ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = StatusWarning,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (uiState.isGlobalPaused) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "全局已暂停",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "立即恢复",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { viewModel.setGlobalPauseMinutes(null) }
                    )
                }
            }

            if (uiState.isLoading) {
                // 等待 Room 首帧结果返回期间保持干净背景，杜绝空态提示卡片短暂闪烁
                Spacer(modifier = Modifier.fillMaxSize())
            } else if (uiState.tasks.isEmpty()) {
                EmptyTasksCard(
                    onPickTemplate = { template ->
                        viewModel.addFromTemplate(template)
                        scope.launch { snackbarHostState.showSnackbar("已添加「${template.title}」") }
                    }
                )
            } else {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(uiState.tasks, key = { it.entity.id }) { item ->
                        MinimalTaskCard(
                            item = item,
                            isFrequencyRevealed = revealedTaskId == item.entity.id,
                            onRevealChange = { open ->
                                revealedTaskId = if (open) item.entity.id else {
                                    if (revealedTaskId == item.entity.id) null else revealedTaskId
                                }
                            },
                            onClick = {
                                if (revealedTaskId != null) {
                                    revealedTaskId = null
                                } else {
                                    onEditTask(item.entity.id)
                                }
                            },
                            onToggle = { enabled ->
                                revealedTaskId = null
                                viewModel.toggleEnabled(item.entity.id, enabled)
                            },
                            onMoreClick = {
                                revealedTaskId = null
                                actionTask = item
                            }
                        )
                    }
                }
            }
        }
    }

    // Pause duration BottomSheet
    if (showPauseSheet) {
        NuntiaBottomSheet(
            onDismissRequest = { showPauseSheet = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("全局临时暂停", style = MaterialTheme.typography.titleMedium)
                listOf(30 to "暂停 30 分钟", 60 to "暂停 1 小时", 120 to "暂停 2 小时").forEach { (mins, label) ->
                    SheetActionRow(label = label) {
                        viewModel.setGlobalPauseMinutes(mins)
                        showPauseSheet = false
                        scope.launch { snackbarHostState.showSnackbar("已$label") }
                    }
                }
                if (uiState.isGlobalPaused) {
                    SheetActionRow(label = "立即恢复", highlight = true) {
                        viewModel.setGlobalPauseMinutes(null)
                        showPauseSheet = false
                        scope.launch { snackbarHostState.showSnackbar("已恢复提醒") }
                    }
                }
            }
        }
    }

    // Task secondary actions BottomSheet (keeps home cards clean!)
    actionTask?.let { selected ->
        NuntiaBottomSheet(
            onDismissRequest = { actionTask = null }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = selected.entity.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                SheetActionRow(label = "5 秒后测试", highlight = true) {
                    val ok = viewModel.triggerFiveSecondTest(selected.entity.id)
                    actionTask = null
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            if (ok) "已排程 5 秒后测试"
                            else "已排程 5 秒后测试（未开精确闹钟可能略有延迟）"
                        )
                    }
                }
                SheetActionRow(label = if (selected.entity.skipNext) "取消跳过下一次" else "跳过下一次") {
                    viewModel.toggleSkipNext(selected.entity.id)
                    actionTask = null
                }
                SheetActionRow(label = "编辑任务") {
                    val id = selected.entity.id
                    actionTask = null
                    onEditTask(id)
                }
                SheetActionRow(label = "删除任务", destructive = true) {
                    viewModel.deleteTask(selected.entity.id)
                    actionTask = null
                    scope.launch { snackbarHostState.showSnackbar("已删除「${selected.entity.title}」") }
                }
            }
        }
    }
}

/**
 * 将含中文/英文逗号的 Cron 执行频率描述拆分为两行（如「周一至周五 09:30 至 18:30，每小时第 30 分」拆为两行）；
 * 不含逗号时保持单行展示。
 */
internal fun splitFrequencySummaryLines(summary: String): Pair<String, String?> {
    val trimmed = summary.trim()
    val commaIndex = trimmed.indexOfFirst { it == '，' || it == ',' }
    if (commaIndex < 0) return trimmed to null
    val firstLine = trimmed.substring(0, commaIndex).trim()
    val secondLine = trimmed.substring(commaIndex + 1).trim().takeIf { it.isNotEmpty() }
    return if (firstLine.isEmpty()) {
        (secondLine ?: trimmed) to null
    } else {
        firstLine to secondLine
    }
}

/**
 * 极简双行任务卡片（方案 1：标题左置提醒图标 + 标题下轻胶囊倒计时 + 左滑无过冲揭示精简执行频率）。
 */
@Composable
private fun MinimalTaskCard(
    item: HomeTaskUiModel,
    isFrequencyRevealed: Boolean,
    onRevealChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onMoreClick: () -> Unit
) {
    val task = item.entity
    val motion = LocalNuntiaMotion.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val revealWidthPx = with(density) { 200.dp.toPx() }
    val snapDurationMs = when (motion.level) {
        AnimationLevel.NONE -> 0
        AnimationLevel.FAST -> 130
        AnimationLevel.STANDARD -> 200
    }

    val offsetX = remember(task.id) { Animatable(0f) }

    LaunchedEffect(isFrequencyRevealed) {
        val target = if (isFrequencyRevealed) -revealWidthPx else 0f
        if (offsetX.value != target) {
            if (snapDurationMs == 0) {
                offsetX.snapTo(target)
            } else {
                offsetX.animateTo(
                    targetValue = target,
                    animationSpec = tween(durationMillis = snapDurationMs, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    val modeIcon = when (task.uiMode) {
        ReminderUiMode.FULLSCREEN_FLASH -> Icons.Rounded.Alarm
        ReminderUiMode.TRANSIENT_OVERLAY -> Icons.Rounded.PictureInPictureAlt
        ReminderUiMode.NONE -> Icons.Rounded.NotificationsNone
    }
    val modeTint = when {
        !task.isEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
        task.uiMode == ReminderUiMode.FULLSCREEN_FLASH -> StatusWarning
        task.uiMode == ReminderUiMode.TRANSIENT_OVERLAY -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val isImminent = task.isEnabled && (
        item.nextCountdownText == "1 分钟后" || item.nextCountdownText == "即将触发"
        )
    val badgeBg = when {
        !task.isEnabled -> MaterialTheme.colorScheme.surfaceVariant
        isImminent -> StatusWarning.copy(alpha = 0.14f)
        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
    }
    val badgeFg = when {
        !task.isEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
        isImminent -> StatusWarning
        else -> MaterialTheme.colorScheme.primary
    }

    val draggableState = rememberDraggableState { delta ->
        // 严格单向钳制在 [-revealWidthPx, 0f]，左滑平滑揭示频率、向右永不越界回弹
        val next = (offsetX.value + delta).coerceIn(-revealWidthPx, 0f)
        if (next != offsetX.value) {
            scope.launch { offsetX.snapTo(next) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(20.dp))
    ) {
        // 底层右侧：纯净执行频率展示面板（去除「触发频率」说明，含逗号的复合频率按逗号拆为清晰两行）
        val (frequencyPrimaryLine, frequencySecondaryLine) = remember(item.semanticSummary) {
            splitFrequencySummaryLines(item.semanticSummary)
        }
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
            modifier = Modifier
                .matchParentSize()
                .clickable { onRevealChange(false) }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = 14.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Column(
                    modifier = Modifier.width(176.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = frequencyPrimaryLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.End,
                        maxLines = if (frequencySecondaryLine != null) 1 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (frequencySecondaryLine != null) {
                        Text(
                            text = frequencySecondaryLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 顶层主卡片：标题左置提醒图标 + 标题下柔和倒计时微胶囊
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .offset { IntOffset(x = offsetX.value.roundToInt(), y = 0) }
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surface)
                .draggable(
                    state = draggableState,
                    orientation = Orientation.Horizontal,
                    onDragStopped = { velocity ->
                        val shouldOpen = velocity < -600f ||
                            (velocity <= 600f && offsetX.value < -revealWidthPx * 0.35f)
                        onRevealChange(shouldOpen)
                        val target = if (shouldOpen) -revealWidthPx else 0f
                        scope.launch {
                            if (snapDurationMs == 0) {
                                offsetX.snapTo(target)
                            } else {
                                offsetX.animateTo(
                                    targetValue = target,
                                    animationSpec = tween(durationMillis = snapDurationMs, easing = FastOutSlowInEasing)
                                )
                            }
                        }
                    }
                )
                .clickable(onClick = onClick)
                .alpha(if (task.isEnabled) 1f else 0.55f)
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = modeIcon,
                        contentDescription = null,
                        tint = modeTint,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val skipPrefix = if (task.skipNext) "已跳下次 · " else ""
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "$skipPrefix${item.nextCountdownText}",
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onMoreClick, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "更多操作",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Switch(
                    checked = task.isEnabled,
                    onCheckedChange = onToggle
                )
            }
        }
    }
}

@Composable
private fun EmptyTasksCard(
    onPickTemplate: (com.ahxin.nuntia.core.cron.CronPresetTemplate) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("快速开始", style = MaterialTheme.typography.titleMedium)
        Text(
            "点选常用模板，或点击右下角「+」新建。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        CronTemplates.presets.forEach { preset ->
            OutlinedButton(
                onClick = { onPickTemplate(preset) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(preset.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    label: String,
    highlight: Boolean = false,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        destructive -> Color(0x1FEF4444)
        highlight -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        destructive -> Color(0xFFEF4444)
        highlight -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = fg,
            fontWeight = if (highlight || destructive) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}
