package com.ahxin.nuntia.feature.todo.list

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.database.TodoSubtask
import com.ahxin.nuntia.ui.components.LocalNuntiaSnackbarHostState
import com.ahxin.nuntia.ui.components.NuntiaBottomSheet
import com.ahxin.nuntia.ui.components.NuntiaReorderableSubtaskList
import com.ahxin.nuntia.ui.components.NuntiaTabTopBar
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import com.ahxin.nuntia.ui.theme.StatusError
import com.ahxin.nuntia.ui.theme.StatusSuccess
import com.ahxin.nuntia.ui.theme.StatusWarning
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/**
 * 待办事项一级主界面。
 *
 * @description 面向高频单次重要事件与日常核对清单：采用时间紧迫度分组、顶部快捷筛选胶囊、零跳动平滑高度展开的子任务手风琴（8dp 防误触间距 + 46dp 独立触控行），支持父子级联完成与误触一键撤销。
 * @author Ahxin
 * @date 2026-12-22
 */
@Composable
fun TodoScreen(
    onCreateTodo: () -> Unit,
    onEditTodo: (Long) -> Unit,
    viewModel: TodoViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sharedSnackbarHostState = LocalNuntiaSnackbarHostState.current
    val localSnackbarHostState = remember { SnackbarHostState() }
    val snackbarHostState = sharedSnackbarHostState ?: localSnackbarHostState
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var actionItem by remember { mutableStateOf<TodoCardUiModel?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { event ->
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = event.message,
                actionLabel = if (event.withUndo) "撤销" else null,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && event.withUndo) {
                viewModel.undoLastCompletion()
            }
        }
    }

    val topBarSubtitle = when {
        uiState.isLoading -> " "
        uiState.overdueCount > 0 -> "${uiState.overdueCount} 项已逾期 · 共 ${uiState.totalUncompletedCount} 项待办"
        uiState.totalUncompletedCount == 0 -> "当前待办已全部完成"
        uiState.earliestCountdown != null -> "${uiState.totalUncompletedCount} 项待完成 · 最近 ${uiState.earliestCountdown}"
        else -> "${uiState.totalUncompletedCount} 项随时清单待核对"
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
                title = "待办",
                subtitle = topBarSubtitle,
                isScrolled = listState.canScrollBackward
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
            // 顶部快捷筛选胶囊栏
            TodoFilterBar(
                currentFilter = uiState.filter,
                overdueCount = uiState.overdueCount,
                todayCount = uiState.todayCount,
                checklistCount = uiState.checklistCount,
                onSelect = viewModel::selectFilter
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (uiState.isLoading) {
                Spacer(modifier = Modifier.fillMaxSize())
            } else if (!uiState.hasAnyActiveOrCompletedInFilter) {
                EmptyTodoCard(
                    filter = uiState.filter,
                    onCreateTodo = onCreateTodo
                )
            } else {
                // 精确控制「组内紧（标题与首卡 4dp、卡间 8dp）、组间松（14dp）」视觉接近性，避免全局 spacedBy 造成标签与卡片疏离
                val hasPinned = uiState.pinnedItems.isNotEmpty()
                val hasOverdue = uiState.overdueItems.isNotEmpty()
                val hasToday = uiState.todayItems.isNotEmpty()
                val hasUpcoming = uiState.upcomingItems.isNotEmpty()
                val hasChecklist = uiState.checklistItems.isNotEmpty()
                val hasAnyUncompleted = hasPinned || hasOverdue || hasToday || hasUpcoming || hasChecklist

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 116.dp)
                ) {
                    if (hasPinned) {
                        item(key = "section_pinned") {
                            TodoSectionHeader(
                                title = "已置顶",
                                count = uiState.pinnedItems.size,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                isFirstSection = true,
                                leadingIcon = Icons.Rounded.PushPin
                            )
                        }
                        itemsIndexed(
                            items = uiState.pinnedItems,
                            key = { _, it -> "todo_${it.entity.id}" }
                        ) { idx, item ->
                            Box(
                                modifier = Modifier.padding(
                                    bottom = if (idx < uiState.pinnedItems.lastIndex) 8.dp else 0.dp
                                )
                            ) {
                                TodoAccordionCard(
                                    item = item,
                                    isExpanded = item.entity.id in uiState.expandedTodoIds,
                                    onCardClick = {
                                        if (item.subtasks.isNotEmpty()) {
                                            viewModel.toggleExpanded(item.entity.id)
                                        } else {
                                            onEditTodo(item.entity.id)
                                        }
                                    },
                                    onToggleExpand = { viewModel.toggleExpanded(item.entity.id) },
                                    onToggleParent = { viewModel.toggleTodoCompleted(item.entity) },
                                    onToggleSubtask = { subId -> viewModel.toggleSubtask(item.entity.id, subId) },
                                    onReorderSubtasks = { from, to -> viewModel.reorderSubtasks(item.entity.id, from, to) },
                                    onEditClick = { onEditTodo(item.entity.id) },
                                    onMoreClick = { actionItem = item }
                                )
                            }
                        }
                    }

                    if (hasOverdue) {
                        item(key = "section_overdue") {
                            TodoSectionHeader(
                                title = "已逾期",
                                count = uiState.overdueItems.size,
                                accentColor = StatusError,
                                isFirstSection = !hasPinned
                            )
                        }
                        itemsIndexed(
                            items = uiState.overdueItems,
                            key = { _, it -> "todo_${it.entity.id}" }
                        ) { idx, item ->
                            Box(
                                modifier = Modifier.padding(
                                    bottom = if (idx < uiState.overdueItems.lastIndex) 8.dp else 0.dp
                                )
                            ) {
                                TodoAccordionCard(
                                    item = item,
                                    isExpanded = item.entity.id in uiState.expandedTodoIds,
                                    onCardClick = {
                                        if (item.subtasks.isNotEmpty()) {
                                            viewModel.toggleExpanded(item.entity.id)
                                        } else {
                                            onEditTodo(item.entity.id)
                                        }
                                    },
                                    onToggleExpand = { viewModel.toggleExpanded(item.entity.id) },
                                    onToggleParent = { viewModel.toggleTodoCompleted(item.entity) },
                                    onToggleSubtask = { subId -> viewModel.toggleSubtask(item.entity.id, subId) },
                                    onReorderSubtasks = { from, to -> viewModel.reorderSubtasks(item.entity.id, from, to) },
                                    onEditClick = { onEditTodo(item.entity.id) },
                                    onMoreClick = { actionItem = item }
                                )
                            }
                        }
                    }

                    if (hasToday) {
                        item(key = "section_today") {
                            TodoSectionHeader(
                                title = "今天",
                                count = uiState.todayItems.size,
                                accentColor = MaterialTheme.colorScheme.primary,
                                isFirstSection = !hasPinned && !hasOverdue
                            )
                        }
                        itemsIndexed(
                            items = uiState.todayItems,
                            key = { _, it -> "todo_${it.entity.id}" }
                        ) { idx, item ->
                            Box(
                                modifier = Modifier.padding(
                                    bottom = if (idx < uiState.todayItems.lastIndex) 8.dp else 0.dp
                                )
                            ) {
                                TodoAccordionCard(
                                    item = item,
                                    isExpanded = item.entity.id in uiState.expandedTodoIds,
                                    onCardClick = {
                                        if (item.subtasks.isNotEmpty()) {
                                            viewModel.toggleExpanded(item.entity.id)
                                        } else {
                                            onEditTodo(item.entity.id)
                                        }
                                    },
                                    onToggleExpand = { viewModel.toggleExpanded(item.entity.id) },
                                    onToggleParent = { viewModel.toggleTodoCompleted(item.entity) },
                                    onToggleSubtask = { subId -> viewModel.toggleSubtask(item.entity.id, subId) },
                                    onReorderSubtasks = { from, to -> viewModel.reorderSubtasks(item.entity.id, from, to) },
                                    onEditClick = { onEditTodo(item.entity.id) },
                                    onMoreClick = { actionItem = item }
                                )
                            }
                        }
                    }

                    if (hasUpcoming) {
                        item(key = "section_upcoming") {
                            TodoSectionHeader(
                                title = "即将到来",
                                count = uiState.upcomingItems.size,
                                accentColor = StatusWarning,
                                isFirstSection = !hasPinned && !hasOverdue && !hasToday
                            )
                        }
                        itemsIndexed(
                            items = uiState.upcomingItems,
                            key = { _, it -> "todo_${it.entity.id}" }
                        ) { idx, item ->
                            Box(
                                modifier = Modifier.padding(
                                    bottom = if (idx < uiState.upcomingItems.lastIndex) 8.dp else 0.dp
                                )
                            ) {
                                TodoAccordionCard(
                                    item = item,
                                    isExpanded = item.entity.id in uiState.expandedTodoIds,
                                    onCardClick = {
                                        if (item.subtasks.isNotEmpty()) {
                                            viewModel.toggleExpanded(item.entity.id)
                                        } else {
                                            onEditTodo(item.entity.id)
                                        }
                                    },
                                    onToggleExpand = { viewModel.toggleExpanded(item.entity.id) },
                                    onToggleParent = { viewModel.toggleTodoCompleted(item.entity) },
                                    onToggleSubtask = { subId -> viewModel.toggleSubtask(item.entity.id, subId) },
                                    onReorderSubtasks = { from, to -> viewModel.reorderSubtasks(item.entity.id, from, to) },
                                    onEditClick = { onEditTodo(item.entity.id) },
                                    onMoreClick = { actionItem = item }
                                )
                            }
                        }
                    }

                    if (hasChecklist) {
                        item(key = "section_checklist") {
                            TodoSectionHeader(
                                title = "随时清单",
                                count = uiState.checklistItems.size,
                                accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                isFirstSection = !hasPinned && !hasOverdue && !hasToday && !hasUpcoming
                            )
                        }
                        itemsIndexed(
                            items = uiState.checklistItems,
                            key = { _, it -> "todo_${it.entity.id}" }
                        ) { idx, item ->
                            Box(
                                modifier = Modifier.padding(
                                    bottom = if (idx < uiState.checklistItems.lastIndex) 8.dp else 0.dp
                                )
                            ) {
                                TodoAccordionCard(
                                    item = item,
                                    isExpanded = item.entity.id in uiState.expandedTodoIds,
                                    onCardClick = {
                                        if (item.subtasks.isNotEmpty()) {
                                            viewModel.toggleExpanded(item.entity.id)
                                        } else {
                                            onEditTodo(item.entity.id)
                                        }
                                    },
                                    onToggleExpand = { viewModel.toggleExpanded(item.entity.id) },
                                    onToggleParent = { viewModel.toggleTodoCompleted(item.entity) },
                                    onToggleSubtask = { subId -> viewModel.toggleSubtask(item.entity.id, subId) },
                                    onReorderSubtasks = { from, to -> viewModel.reorderSubtasks(item.entity.id, from, to) },
                                    onEditClick = { onEditTodo(item.entity.id) },
                                    onMoreClick = { actionItem = item }
                                )
                            }
                        }
                    }

                    if (uiState.completedItems.isNotEmpty()) {
                        item(key = "section_completed_archive") {
                            CompletedTodoArchiveCard(
                                items = uiState.completedItems,
                                expanded = uiState.isCompletedSectionExpanded,
                                expandedTodoIds = uiState.expandedTodoIds,
                                topSpacing = if (hasAnyUncompleted) 14.dp else 4.dp,
                                onToggleSection = viewModel::toggleCompletedSection,
                                onCardClick = { item ->
                                    if (item.subtasks.isNotEmpty()) {
                                        viewModel.toggleExpanded(item.entity.id)
                                    } else {
                                        onEditTodo(item.entity.id)
                                    }
                                },
                                onToggleExpand = viewModel::toggleExpanded,
                                onToggleParent = viewModel::toggleTodoCompleted,
                                onToggleSubtask = viewModel::toggleSubtask,
                                onReorderSubtasks = viewModel::reorderSubtasks,
                                onEditClick = onEditTodo,
                                onMoreClick = { actionItem = it }
                            )
                        }
                    }
                }
            }
        }
    }

    actionItem?.let { selected ->
        NuntiaBottomSheet(
            onDismissRequest = { actionItem = null }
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
                TodoSheetActionRow(
                    label = if (selected.entity.isCompleted) "标记为未完成" else "标记已完成（含全部子任务）",
                    highlight = !selected.entity.isCompleted
                ) {
                    val target = selected.entity
                    actionItem = null
                    viewModel.toggleTodoCompleted(target)
                }
                if (!selected.entity.isCompleted || selected.entity.isPinned) {
                    TodoSheetActionRow(
                        label = if (selected.entity.isPinned) "取消置顶" else "固定置顶"
                    ) {
                        val target = selected.entity
                        actionItem = null
                        viewModel.togglePinned(target)
                    }
                }
                TodoSheetActionRow(label = "5 秒后测试提醒") {
                    val ok = viewModel.triggerFiveSecondTest(selected.entity.id)
                    actionItem = null
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            if (ok) "已排程 5 秒后测试提醒"
                            else "已排程 5 秒后测试（未开精确闹钟可能略有延迟）"
                        )
                    }
                }
                TodoSheetActionRow(label = "编辑待办") {
                    val id = selected.entity.id
                    actionItem = null
                    onEditTodo(id)
                }
                TodoSheetActionRow(label = "删除待办", destructive = true) {
                    val target = selected.entity
                    actionItem = null
                    viewModel.deleteTodo(target)
                }
            }
        }
    }
}

@Composable
private fun TodoFilterBar(
    currentFilter: TodoFilter,
    overdueCount: Int,
    todayCount: Int,
    checklistCount: Int,
    onSelect: (TodoFilter) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TodoFilter.entries.forEach { filter ->
            val selected = currentFilter == filter
            val badgeCount = when (filter) {
                TodoFilter.ALL -> null
                TodoFilter.OVERDUE -> overdueCount.takeIf { it > 0 }
                TodoFilter.TODAY -> todayCount.takeIf { it > 0 }
                TodoFilter.CHECKLIST -> checklistCount.takeIf { it > 0 }
            }
            val isUrgentOverdueChip = filter == TodoFilter.OVERDUE && overdueCount > 0

            val bgColor = when {
                selected && isUrgentOverdueChip -> StatusError
                selected -> MaterialTheme.colorScheme.primary
                isUrgentOverdueChip -> StatusError.copy(alpha = 0.12f)
                else -> MaterialTheme.colorScheme.surface
            }
            val fgColor = when {
                selected -> MaterialTheme.colorScheme.onPrimary
                isUrgentOverdueChip -> StatusError
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(bgColor)
                    .clickable { onSelect(filter) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = filter.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected || isUrgentOverdueChip) FontWeight.SemiBold else FontWeight.Medium,
                    color = fgColor
                )
                if (badgeCount != null) {
                    Text(
                        text = badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = fgColor
                    )
                }
            }
        }
    }
}

@Composable
private fun TodoSectionHeader(
    title: String,
    count: Int,
    accentColor: Color,
    isFirstSection: Boolean = false,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 6.dp,
                top = if (isFirstSection) 4.dp else 14.dp,
                bottom = 4.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(13.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
        }
        Text(
            text = "$title · $count",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = accentColor
        )
    }
}

/**
 * 一体化「已完成归档收纳卡」（方案 2A）：将已完成顶栏与名下所有已完成待办包裹于同一 20dp 圆角卡片内，
 * 展开/收起统一遵循 LocalNuntiaMotion 顶部锚点丝滑垂直生长动画，彻底消除组件割裂与瞬闪。
 */
@Composable
private fun CompletedTodoArchiveCard(
    items: List<TodoCardUiModel>,
    expanded: Boolean,
    expandedTodoIds: Set<Long>,
    topSpacing: androidx.compose.ui.unit.Dp,
    onToggleSection: () -> Unit,
    onCardClick: (TodoCardUiModel) -> Unit,
    onToggleExpand: (Long) -> Unit,
    onToggleParent: (TodoItemEntity) -> Unit,
    onToggleSubtask: (Long, String) -> Unit,
    onReorderSubtasks: (Long, Int, Int) -> Unit,
    onEditClick: (Long) -> Unit,
    onMoreClick: (TodoCardUiModel) -> Unit
) {
    val motion = LocalNuntiaMotion.current
    val expandMs = motion.screenSlideMs.coerceAtLeast(0)
    val fadeMs = motion.screenFadeMs.coerceAtLeast(0)

    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing),
        label = "completedArchiveChevron"
    )
    val headerDividerAlpha by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing),
        label = "completedArchiveDivider"
    )

    val enterAnim = if (motion.level == AnimationLevel.NONE) {
        EnterTransition.None
    } else {
        expandVertically(
            animationSpec = tween(durationMillis = expandMs, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Top
        ) + fadeIn(
            animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing)
        )
    }
    val exitAnim = if (motion.level == AnimationLevel.NONE) {
        ExitTransition.None
    } else {
        shrinkVertically(
            animationSpec = tween(
                durationMillis = (expandMs * 0.85f).toInt().coerceAtLeast(60),
                easing = FastOutSlowInEasing
            ),
            shrinkTowards = Alignment.Top
        ) + fadeOut(
            animationSpec = tween(
                durationMillis = (fadeMs * 0.75f).toInt().coerceAtLeast(45),
                easing = FastOutSlowInEasing
            )
        )
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topSpacing)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleSection)
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(StatusSuccess.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = StatusSuccess,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = "已完成 · ${items.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (expanded) "收起" else "展开",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "收起已完成" else "展开已完成",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .rotate(rotation)
                    )
                }
            }

            if (expanded || headerDividerAlpha > 0.01f) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = headerDividerAlpha),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = enterAnim,
                exit = exitAnim
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                ) {
                    items.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        TodoCardBodyContent(
                            item = item,
                            isExpanded = item.entity.id in expandedTodoIds,
                            isArchivedRow = true,
                            onCardClick = { onCardClick(item) },
                            onToggleExpand = { onToggleExpand(item.entity.id) },
                            onToggleParent = { onToggleParent(item.entity) },
                            onToggleSubtask = { subId -> onToggleSubtask(item.entity.id, subId) },
                            onReorderSubtasks = { from, to -> onReorderSubtasks(item.entity.id, from, to) },
                            onEditClick = { onEditClick(item.entity.id) },
                            onMoreClick = { onMoreClick(item) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * 支持点击平滑展开/折叠子任务的待办卡片（方案 B 精修版）。
 */
@Composable
private fun TodoAccordionCard(
    item: TodoCardUiModel,
    isExpanded: Boolean,
    onCardClick: () -> Unit,
    onToggleExpand: () -> Unit,
    onToggleParent: () -> Unit,
    onToggleSubtask: (String) -> Unit,
    onReorderSubtasks: (Int, Int) -> Unit,
    onEditClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val cardBorder = if (item.isOverdue) {
        BorderStroke(1.dp, StatusError.copy(alpha = 0.35f))
    } else {
        null
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = cardBorder,
        modifier = Modifier.fillMaxWidth()
    ) {
        TodoCardBodyContent(
            item = item,
            isExpanded = isExpanded,
            isArchivedRow = false,
            onCardClick = onCardClick,
            onToggleExpand = onToggleExpand,
            onToggleParent = onToggleParent,
            onToggleSubtask = onToggleSubtask,
            onReorderSubtasks = onReorderSubtasks,
            onEditClick = onEditClick,
            onMoreClick = onMoreClick
        )
    }
}

@Composable
private fun TodoCardBodyContent(
    item: TodoCardUiModel,
    isExpanded: Boolean,
    isArchivedRow: Boolean,
    onCardClick: () -> Unit,
    onToggleExpand: () -> Unit,
    onToggleParent: () -> Unit,
    onToggleSubtask: (String) -> Unit,
    onReorderSubtasks: (Int, Int) -> Unit,
    onEditClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val todo = item.entity
    val motion = LocalNuntiaMotion.current
    val expandMs = motion.screenSlideMs.coerceAtLeast(0)
    val fadeMs = motion.screenFadeMs.coerceAtLeast(0)

    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing),
        label = "subtaskChevron_${todo.id}"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        // 主卡片头部行：左侧大热区完成勾选框 + 中间标题与时间/模式信息 + 右侧子任务折叠胶囊与更多菜单
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onCardClick)
                .padding(start = 8.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 独立 44dp 触控热区的圆形勾选框，防止点选完成时误触发卡片展开
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleParent),
                contentAlignment = Alignment.Center
            ) {
                TodoRoundCheckbox(
                    checked = todo.isCompleted,
                    isOverdue = item.isOverdue
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = todo.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (todo.isCompleted || isArchivedRow) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    textDecoration = if (todo.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (item.scheduleBadgeText != null) {
                        val badgeBg = when {
                            item.isOverdue -> StatusError.copy(alpha = 0.13f)
                            todo.isCompleted -> MaterialTheme.colorScheme.surfaceVariant
                            else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        }
                        val badgeFg = when {
                            item.isOverdue -> StatusError
                            todo.isCompleted -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(badgeBg)
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = when (todo.uiMode) {
                                    ReminderUiMode.FULLSCREEN_FLASH -> Icons.Rounded.Alarm
                                    ReminderUiMode.TRANSIENT_OVERLAY -> Icons.Rounded.PictureInPictureAlt
                                    ReminderUiMode.NONE -> Icons.Rounded.NotificationsNone
                                },
                                contentDescription = null,
                                tint = badgeFg,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = item.scheduleBadgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeFg,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Text(
                            text = if (item.totalSubtaskCount > 0) "纯核对清单" else "随时待办",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            // 子任务进度与折叠指示胶囊
            if (item.totalSubtaskCount > 0) {
                val allSubDone = item.completedSubtaskCount == item.totalSubtaskCount
                val pillBg = if (isExpanded) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
                val pillFg = when {
                    allSubDone -> StatusSuccess
                    isExpanded -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(pillBg)
                        .clickable(onClick = onToggleExpand)
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Checklist,
                        contentDescription = null,
                        tint = pillFg,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "${item.completedSubtaskCount}/${item.totalSubtaskCount}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = pillFg
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (isExpanded) "收起子任务" else "展开子任务",
                        tint = pillFg,
                        modifier = Modifier
                            .size(15.dp)
                            .rotate(chevronRotation)
                    )
                }
                Spacer(modifier = Modifier.width(2.dp))
            }

            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "更多操作",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 平滑展开的子任务区域：从顶部锚点单向展开 + 8dp 独立卡片间距防误触
        val enterAnim = if (motion.level == AnimationLevel.NONE) {
            EnterTransition.None
        } else {
            expandVertically(
                animationSpec = tween(durationMillis = expandMs, easing = FastOutSlowInEasing),
                expandFrom = Alignment.Top
            ) + fadeIn(
                animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing)
            )
        }
        val exitAnim = if (motion.level == AnimationLevel.NONE) {
            ExitTransition.None
        } else {
            shrinkVertically(
                animationSpec = tween(
                    durationMillis = (expandMs * 0.85f).toInt().coerceAtLeast(60),
                    easing = FastOutSlowInEasing
                ),
                shrinkTowards = Alignment.Top
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = (fadeMs * 0.75f).toInt().coerceAtLeast(45),
                    easing = FastOutSlowInEasing
                )
            )
        }

        AnimatedVisibility(
            visible = isExpanded && item.subtasks.isNotEmpty(),
            enter = enterAnim,
            exit = exitAnim
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
            ) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                NuntiaReorderableSubtaskList(
                    items = item.subtasks,
                    itemKey = { it.id },
                    onReorder = onReorderSubtasks,
                    spacing = 8.dp,
                    enabled = item.subtasks.size > 1
                ) { subtask, isDragging ->
                    SpacedSubtaskItemRow(
                        subtask = subtask,
                        isDragging = isDragging,
                        onClick = { onToggleSubtask(subtask.id) }
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    Text(
                        text = "编辑内容与子任务 ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onEditClick)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

/**
 * 独立圆角底色 + 46dp 舒适触控高度的子任务单行组件，上下间距 8dp 彻底消除挤在一起误点。
 */
@Composable
private fun SpacedSubtaskItemRow(
    subtask: TodoSubtask,
    isDragging: Boolean = false,
    onClick: () -> Unit
) {
    val bgColor = when {
        isDragging -> MaterialTheme.colorScheme.surface
        subtask.isCompleted -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 46.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(21.dp)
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
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        Text(
            text = subtask.title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (subtask.isCompleted) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            textDecoration = if (subtask.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TodoRoundCheckbox(
    checked: Boolean,
    isOverdue: Boolean
) {
    val ringColor = when {
        checked -> StatusSuccess
        isOverdue -> StatusError
        else -> MaterialTheme.colorScheme.primary
    }
    Box(
        modifier = Modifier
            .size(23.dp)
            .clip(CircleShape)
            .then(
                if (checked) {
                    Modifier.background(StatusSuccess)
                } else {
                    Modifier.border(width = 2.dp, color = ringColor, shape = CircleShape)
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已完成",
                tint = Color.White,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun EmptyTodoCard(
    filter: TodoFilter,
    onCreateTodo: () -> Unit
) {
    val title = when (filter) {
        TodoFilter.ALL -> "记录重要单次事项与核对清单"
        TodoFilter.OVERDUE -> "太棒了，当前没有逾期待办"
        TodoFilter.TODAY -> "今天暂无待触发的提醒事项"
        TodoFilter.CHECKLIST -> "暂无随时核对的纯清单"
    }
    val desc = when (filter) {
        TodoFilter.ALL -> "适合考试、出门办事、接送与采购清单：默认采用强闹钟准点叫醒，可在通知栏、轻弹窗或闹钟页一键完成全部子任务。"
        TodoFilter.OVERDUE -> "所有已到期的单次待办均已妥善处理。"
        TodoFilter.TODAY -> "点击右下角「+」即可快速添加今日重要提醒或出门核对项。"
        TodoFilter.CHECKLIST -> "关闭「设置提醒时间」即可创建不响铃的随时核对清单。"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = desc,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (filter == TodoFilter.ALL || filter == TodoFilter.TODAY || filter == TodoFilter.CHECKLIST) {
            Button(
                onClick = onCreateTodo,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("新建第一条待办")
            }
        }
    }
}

@Composable
private fun TodoSheetActionRow(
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
        destructive -> StatusError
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
