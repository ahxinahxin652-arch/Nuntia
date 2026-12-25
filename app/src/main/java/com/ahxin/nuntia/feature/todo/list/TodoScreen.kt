package com.ahxin.nuntia.feature.todo.list

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.database.TodoSubtask
import com.ahxin.nuntia.ui.components.LocalNuntiaInputController
import com.ahxin.nuntia.ui.components.LocalNuntiaSnackbarHostState
import com.ahxin.nuntia.ui.components.NuntiaBottomSheet
import com.ahxin.nuntia.ui.components.NuntiaReorderableSubtaskList
import com.ahxin.nuntia.ui.components.NuntiaSingleLineTextField
import com.ahxin.nuntia.ui.components.NuntiaTabTopBar
import com.ahxin.nuntia.ui.components.nuntiaKeepKeyboardOnTap
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import com.ahxin.nuntia.ui.theme.StatusError
import com.ahxin.nuntia.ui.theme.StatusSkyBlue
import com.ahxin.nuntia.ui.theme.StatusSkyBlueTextLight
import com.ahxin.nuntia.ui.theme.StatusSuccess
import com.ahxin.nuntia.ui.theme.StatusWarning
import com.ahxin.nuntia.ui.theme.StatusWarningTextLight
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/**
 * 待办事项一级主界面。
 *
 * @description 采用极简三分组架构（置顶 / 待完成 / 已完成）最大化首屏信息密度：
 * 1. 「置顶」按后置顶在上排序、「待完成」采用方案 S1（有提醒升序优先，随时清单倒序沉底），两组均支持组内长按无手柄拖拽排序；
 * 2. 采用 Google Keep 增强版双态长按手势（方案 M1 升级版）：长按不松手直接上下拖动排序，原地松手无缝进入多选批量删除模式，且在多选态下仍支持随时长按拖拽整理顺序；
 * 3. 「已完成」采用一体化归档收纳卡 + 丝滑垂直生长动画（不可拖拽排序，支持长按进入多选批量清理），批量删除与完成操作均支持 Snackbar 一键撤销。
 * @author Ahxin
 * @date 2026-12-22
 */
@Composable
fun TodoScreen(
    onCreateTodo: () -> Unit,
    onEditTodo: (Long) -> Unit,
    onSelectionModeChange: (Boolean) -> Unit = {},
    viewModel: TodoViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sharedSnackbarHostState = LocalNuntiaSnackbarHostState.current
    val localSnackbarHostState = remember { SnackbarHostState() }
    val snackbarHostState = sharedSnackbarHostState ?: localSnackbarHostState
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val motion = LocalNuntiaMotion.current
    val inputController = LocalNuntiaInputController.current

    var actionItem by remember { mutableStateOf<TodoCardUiModel?>(null) }
    // 冻结最后一次非零已选数量，杜绝退出多选淡出过渡帧闪跳成「已选 0 项」
    var frozenSelectionCount by remember { mutableIntStateOf(1) }
    var wasInSelectionMode by remember { mutableStateOf(false) }
    var lastSelectionExitUptimeMs by remember { mutableLongStateOf(0L) }

    if (uiState.selectedTodoIds.isNotEmpty()) {
        frozenSelectionCount = uiState.selectedTodoIds.size
    }

    // 返回键遵循严格栈式退场：多选态 -> 保留原词的搜索态 -> 常态列表
    BackHandler(enabled = uiState.isSelectionMode || uiState.isSearchActive) {
        if (uiState.isSelectionMode) {
            viewModel.clearSelection()
        } else {
            inputController?.dismissKeyboard()
            viewModel.closeSearch()
        }
    }

    // 搜索态滚动列表或切入多选时自动收起软键盘，减少遮挡
    LaunchedEffect(listState.isScrollInProgress, uiState.isSearchActive) {
        if (listState.isScrollInProgress && uiState.isSearchActive) {
            inputController?.dismissKeyboard()
        }
    }

    LaunchedEffect(uiState.isSelectionMode) {
        if (uiState.isSelectionMode) {
            inputController?.dismissKeyboard()
        }
        if (wasInSelectionMode && !uiState.isSelectionMode) {
            lastSelectionExitUptimeMs = SystemClock.uptimeMillis()
        }
        wasInSelectionMode = uiState.isSelectionMode
        onSelectionModeChange(uiState.isSelectionMode)
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.setDraggingTodo(false)
            onSelectionModeChange(false)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { event ->
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = event.message,
                actionLabel = if (event.withUndo) "撤销" else null,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && event.withUndo) {
                viewModel.performUndo(event.undoKind)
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
            val fadeMs = if (motion.level == AnimationLevel.NONE) 0 else motion.screenFadeMs
            val selectionBarProgress by animateFloatAsState(
                targetValue = if (uiState.isSelectionMode) 1f else 0f,
                animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing),
                label = "todoSelectionBarProgress"
            )
            val searchBarProgress by animateFloatAsState(
                targetValue = if (uiState.isSearchActive && !uiState.isSelectionMode) 1f else 0f,
                animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing),
                label = "todoSearchBarProgress"
            )
            val normalBarAlpha = (1f - maxOf(selectionBarProgress, searchBarProgress)).coerceIn(0f, 1f)

            // 三态等高叠层顶栏（多选 > 搜索 > 常态），以 NuntiaTabTopBar 为唯一高度锚点，任意切换零垂直跳动
            Box(modifier = Modifier.fillMaxWidth()) {
                NuntiaTabTopBar(
                    title = "待办",
                    subtitle = topBarSubtitle,
                    isScrolled = listState.canScrollBackward,
                    modifier = Modifier.graphicsLayer { alpha = normalBarAlpha },
                    actions = {
                        IconButton(
                            onClick = viewModel::openSearch,
                            enabled = !uiState.isSelectionMode && !uiState.isSearchActive,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "搜索待办",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
                if ((uiState.isSearchActive && !uiState.isSelectionMode) || searchBarProgress > 0.01f) {
                    TodoSearchTopBar(
                        query = uiState.searchQuery,
                        active = uiState.isSearchActive && !uiState.isSelectionMode,
                        isScrolled = listState.canScrollBackward,
                        onQueryChange = viewModel::updateSearchQuery,
                        onClearQuery = { viewModel.updateSearchQuery("") },
                        onClose = {
                            inputController?.dismissKeyboard()
                            viewModel.closeSearch()
                        },
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = searchBarProgress }
                    )
                }
                if (uiState.isSelectionMode || selectionBarProgress > 0.01f) {
                    TodoSelectionTopBar(
                        selectedCount = frozenSelectionCount,
                        actionsEnabled = uiState.isSelectionMode,
                        canDelete = uiState.isSelectionMode && uiState.selectedTodoIds.isNotEmpty(),
                        isScrolled = listState.canScrollBackward,
                        onClose = viewModel::clearSelection,
                        onDeleteSelected = viewModel::deleteSelectedTodos,
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = selectionBarProgress }
                    )
                }
            }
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

            Spacer(modifier = Modifier.height(8.dp))

            if (uiState.isLoading) {
                Spacer(modifier = Modifier.fillMaxSize())
            } else if (!uiState.hasAnyActiveOrCompletedInFilter) {
                if (uiState.isSearchActive && uiState.searchQuery.isNotBlank()) {
                    EmptySearchTodoCard(
                        query = uiState.searchQuery.trim(),
                        onClearQuery = { viewModel.updateSearchQuery("") }
                    )
                } else {
                    EmptyTodoCard(
                        filter = uiState.filter,
                        onCreateTodo = onCreateTodo
                    )
                }
            } else {
                val hasPinned = uiState.pinnedItems.isNotEmpty()
                val hasPending = uiState.pendingItems.isNotEmpty()
                val hasAnyUncompleted = hasPinned || hasPending
                val activeHighlightQuery = if (uiState.isSearchActive) uiState.searchQuery.trim() else ""

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = 116.dp)
                ) {
                    if (hasPinned) {
                        item(key = "section_pinned_header") {
                            TodoSectionHeader(
                                title = "置顶",
                                count = uiState.pinnedItems.size,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                isFirstSection = true,
                                leadingIcon = Icons.Rounded.PushPin
                            )
                        }
                        item(key = "section_pinned_group") {
                            NuntiaReorderableSubtaskList(
                                items = uiState.pinnedItems,
                                itemKey = { "todo_${it.entity.id}" },
                                onReorder = { from, to ->
                                    viewModel.reorderTodosInBucket(TodoSectionBucket.PINNED, from, to)
                                },
                                spacing = 8.dp,
                                itemShape = RoundedCornerShape(20.dp),
                                // 搜索态自动禁止待办卡拖拽排序防污染全局 sort_order，长按直接进入多选
                                enabled = !uiState.isSearchActive && uiState.pinnedItems.size > 1,
                                onDragActiveChange = viewModel::setDraggingTodo,
                                onDragMoveStart = viewModel::collapseAllExpandedTodos,
                                onLongPressReleaseWithoutDrag = { item ->
                                    if (!uiState.isSelectionMode) {
                                        viewModel.enterSelectionMode(item.entity.id)
                                    } else {
                                        viewModel.toggleSelection(item.entity.id)
                                    }
                                }
                            ) { item, isDragging ->
                                TodoAccordionCard(
                                    item = item,
                                    isExpanded = !uiState.isSelectionMode &&
                                        !uiState.isDraggingTodo &&
                                        (item.entity.id in uiState.expandedTodoIds ||
                                            item.entity.id in uiState.autoExpandedSearchTodoIds),
                                    isSelectionMode = uiState.isSelectionMode,
                                    isSelected = item.entity.id in uiState.selectedTodoIds,
                                    isDragging = isDragging,
                                    isDraggingAnyTodo = uiState.isDraggingTodo,
                                    highlightQuery = activeHighlightQuery,
                                    onCardClick = {
                                        if (uiState.isDraggingTodo) return@TodoAccordionCard
                                        if (uiState.isSelectionMode) {
                                            viewModel.toggleSelection(item.entity.id)
                                        } else if (item.subtasks.isNotEmpty()) {
                                            viewModel.toggleExpanded(item.entity.id)
                                        } else {
                                            onEditTodo(item.entity.id)
                                        }
                                    },
                                    onToggleExpand = {
                                        if (uiState.isDraggingTodo) return@TodoAccordionCard
                                        if (uiState.isSelectionMode) {
                                            viewModel.toggleSelection(item.entity.id)
                                        } else {
                                            viewModel.toggleExpanded(item.entity.id)
                                        }
                                    },
                                    onToggleParent = {
                                        if (uiState.isDraggingTodo) return@TodoAccordionCard
                                        if (uiState.isSelectionMode) {
                                            viewModel.toggleSelection(item.entity.id)
                                        } else if (SystemClock.uptimeMillis() - lastSelectionExitUptimeMs >= 450L) {
                                            viewModel.toggleTodoCompleted(item.entity)
                                        }
                                    },
                                    onToggleSubtask = { subId -> viewModel.toggleSubtask(item.entity.id, subId) },
                                    onReorderSubtasks = { from, to -> viewModel.reorderSubtasks(item.entity.id, from, to) },
                                    onEditClick = { onEditTodo(item.entity.id) },
                                    onMoreClick = {
                                        if (!uiState.isDraggingTodo) actionItem = item
                                    }
                                )
                            }
                        }
                    }

                    if (hasPending) {
                        item(key = "section_pending_header") {
                            TodoSectionHeader(
                                title = "待完成",
                                count = uiState.pendingItems.size,
                                accentColor = MaterialTheme.colorScheme.primary,
                                isFirstSection = !hasPinned
                            )
                        }
                        item(key = "section_pending_group") {
                            NuntiaReorderableSubtaskList(
                                items = uiState.pendingItems,
                                itemKey = { "todo_${it.entity.id}" },
                                onReorder = { from, to ->
                                    viewModel.reorderTodosInBucket(TodoSectionBucket.PENDING, from, to)
                                },
                                spacing = 8.dp,
                                itemShape = RoundedCornerShape(20.dp),
                                // 搜索态自动禁止待办卡拖拽排序防污染全局 sort_order，长按直接进入多选
                                enabled = !uiState.isSearchActive && uiState.pendingItems.size > 1,
                                onDragActiveChange = viewModel::setDraggingTodo,
                                onDragMoveStart = viewModel::collapseAllExpandedTodos,
                                onLongPressReleaseWithoutDrag = { item ->
                                    if (!uiState.isSelectionMode) {
                                        viewModel.enterSelectionMode(item.entity.id)
                                    } else {
                                        viewModel.toggleSelection(item.entity.id)
                                    }
                                }
                            ) { item, isDragging ->
                                TodoAccordionCard(
                                    item = item,
                                    isExpanded = !uiState.isSelectionMode &&
                                        !uiState.isDraggingTodo &&
                                        (item.entity.id in uiState.expandedTodoIds ||
                                            item.entity.id in uiState.autoExpandedSearchTodoIds),
                                    isSelectionMode = uiState.isSelectionMode,
                                    isSelected = item.entity.id in uiState.selectedTodoIds,
                                    isDragging = isDragging,
                                    isDraggingAnyTodo = uiState.isDraggingTodo,
                                    highlightQuery = activeHighlightQuery,
                                    onCardClick = {
                                        if (uiState.isDraggingTodo) return@TodoAccordionCard
                                        if (uiState.isSelectionMode) {
                                            viewModel.toggleSelection(item.entity.id)
                                        } else if (item.subtasks.isNotEmpty()) {
                                            viewModel.toggleExpanded(item.entity.id)
                                        } else {
                                            onEditTodo(item.entity.id)
                                        }
                                    },
                                    onToggleExpand = {
                                        if (uiState.isDraggingTodo) return@TodoAccordionCard
                                        if (uiState.isSelectionMode) {
                                            viewModel.toggleSelection(item.entity.id)
                                        } else {
                                            viewModel.toggleExpanded(item.entity.id)
                                        }
                                    },
                                    onToggleParent = {
                                        if (uiState.isDraggingTodo) return@TodoAccordionCard
                                        if (uiState.isSelectionMode) {
                                            viewModel.toggleSelection(item.entity.id)
                                        } else if (SystemClock.uptimeMillis() - lastSelectionExitUptimeMs >= 450L) {
                                            viewModel.toggleTodoCompleted(item.entity)
                                        }
                                    },
                                    onToggleSubtask = { subId -> viewModel.toggleSubtask(item.entity.id, subId) },
                                    onReorderSubtasks = { from, to -> viewModel.reorderSubtasks(item.entity.id, from, to) },
                                    onEditClick = { onEditTodo(item.entity.id) },
                                    onMoreClick = {
                                        if (!uiState.isDraggingTodo) actionItem = item
                                    }
                                )
                            }
                        }
                    }

                    if (uiState.completedItems.isNotEmpty()) {
                        item(key = "section_completed_archive") {
                            CompletedTodoArchiveCard(
                                items = uiState.completedItems,
                                expanded = uiState.isCompletedSectionExpanded || uiState.autoExpandCompletedForSearch,
                                expandedTodoIds = uiState.expandedTodoIds + uiState.autoExpandedSearchTodoIds,
                                isSelectionMode = uiState.isSelectionMode,
                                selectedTodoIds = uiState.selectedTodoIds,
                                isDraggingAnyTodo = uiState.isDraggingTodo,
                                highlightQuery = activeHighlightQuery,
                                topSpacing = if (hasAnyUncompleted) 12.dp else 4.dp,
                                onToggleSection = viewModel::toggleCompletedSection,
                                onCardClick = { item ->
                                    if (uiState.isDraggingTodo) return@CompletedTodoArchiveCard
                                    if (uiState.isSelectionMode) {
                                        viewModel.toggleSelection(item.entity.id)
                                    } else if (item.subtasks.isNotEmpty()) {
                                        viewModel.toggleExpanded(item.entity.id)
                                    } else {
                                        onEditTodo(item.entity.id)
                                    }
                                },
                                onLongPressItem = { item ->
                                    if (uiState.isDraggingTodo) return@CompletedTodoArchiveCard
                                    if (!uiState.isSelectionMode) {
                                        viewModel.enterSelectionMode(item.entity.id)
                                    } else {
                                        viewModel.toggleSelection(item.entity.id)
                                    }
                                },
                                onToggleExpand = { id ->
                                    if (uiState.isDraggingTodo) return@CompletedTodoArchiveCard
                                    if (uiState.isSelectionMode) {
                                        viewModel.toggleSelection(id)
                                    } else {
                                        viewModel.toggleExpanded(id)
                                    }
                                },
                                onToggleParent = { entity ->
                                    if (uiState.isDraggingTodo) return@CompletedTodoArchiveCard
                                    if (uiState.isSelectionMode) {
                                        viewModel.toggleSelection(entity.id)
                                    } else if (SystemClock.uptimeMillis() - lastSelectionExitUptimeMs >= 450L) {
                                        viewModel.toggleTodoCompleted(entity)
                                    }
                                },
                                onToggleSubtask = viewModel::toggleSubtask,
                                onReorderSubtasks = viewModel::reorderSubtasks,
                                onEditClick = onEditTodo,
                                onMoreClick = {
                                    if (!uiState.isDraggingTodo) actionItem = it
                                }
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

/**
 * 极简待办搜索顶栏（方案 A，与 NuntiaTabTopBar 等高重合）：
 * 左侧返回退出搜索，中间圆角胶囊搜索框自动聚焦并复用全站软键盘收起体系，右侧一键清空。
 */
@Composable
private fun TodoSearchTopBar(
    query: String,
    active: Boolean,
    isScrolled: Boolean,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = LocalNuntiaMotion.current
    val focusRequester = remember { FocusRequester() }
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 0.65f else 0f,
        animationSpec = tween(durationMillis = motion.screenFadeMs),
        label = "searchTopBarDivider"
    )

    LaunchedEffect(active) {
        if (active && query.isEmpty()) {
            focusRequester.requestFocus()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                enabled = active
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "退出搜索",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(
                        width = 1.dp,
                        color = if (query.isNotBlank()) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        shape = RoundedCornerShape(999.dp)
                    )
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                NuntiaSingleLineTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = "搜索待办或子任务",
                    fixedHeight = 26.dp,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focusRequester)
                )
                if (query.isNotEmpty()) {
                    IconButton(
                        onClick = onClearQuery,
                        enabled = active,
                        modifier = Modifier
                            .size(32.dp)
                            .nuntiaKeepKeyboardOnTap()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清空搜索词",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha),
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

/**
 * 极简待办批量多选顶栏（与 NuntiaTabTopBar 等高重合）：
 * 仅保留左侧「× + 已选 N 项」与右侧垃圾箱图标（去除副标题、去除高风险全选、去除删除文字），退场期冻结计数快照绝不闪跳。
 */
@Composable
private fun TodoSelectionTopBar(
    selectedCount: Int,
    actionsEnabled: Boolean,
    canDelete: Boolean,
    isScrolled: Boolean,
    onClose: () -> Unit,
    onDeleteSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = LocalNuntiaMotion.current
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 0.65f else 0f,
        animationSpec = tween(durationMillis = motion.screenFadeMs),
        label = "selectionTopBarDivider"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 4.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                enabled = actionsEnabled
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "退出多选",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "已选 $selectedCount 项",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDeleteSelected,
                enabled = canDelete
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "删除所选待办",
                    tint = if (canDelete) {
                        StatusError
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    }
                )
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha),
            modifier = Modifier.align(Alignment.BottomCenter)
        )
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
    leadingIcon: ImageVector? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 6.dp,
                top = if (isFirstSection) 2.dp else 12.dp,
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
 * 展开/收起遵循 LocalNuntiaMotion 顶部锚点丝滑垂直生长动画；不可拖拽排序，但支持长按进入批量删除模式。
 */
@Composable
private fun CompletedTodoArchiveCard(
    items: List<TodoCardUiModel>,
    expanded: Boolean,
    expandedTodoIds: Set<Long>,
    isSelectionMode: Boolean,
    selectedTodoIds: Set<Long>,
    isDraggingAnyTodo: Boolean,
    highlightQuery: String,
    topSpacing: Dp,
    onToggleSection: () -> Unit,
    onCardClick: (TodoCardUiModel) -> Unit,
    onLongPressItem: (TodoCardUiModel) -> Unit,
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                        val rowSelected = item.entity.id in selectedTodoIds
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (rowSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    else Color.Transparent
                                )
                        ) {
                            TodoCardBodyContent(
                                item = item,
                                isExpanded = !isSelectionMode && !isDraggingAnyTodo && item.entity.id in expandedTodoIds,
                                isArchivedRow = true,
                                isSelectionMode = isSelectionMode,
                                isSelected = rowSelected,
                                isDraggingAnyTodo = isDraggingAnyTodo,
                                highlightQuery = highlightQuery,
                                onCardClick = { onCardClick(item) },
                                onCardLongPress = { onLongPressItem(item) },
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
}

/**
 * 支持点击平滑展开/折叠子任务、长按拖拽排序与多选高亮的待办卡片。
 */
@Composable
private fun TodoAccordionCard(
    item: TodoCardUiModel,
    isExpanded: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    isDragging: Boolean,
    isDraggingAnyTodo: Boolean,
    highlightQuery: String,
    onCardClick: () -> Unit,
    onToggleExpand: () -> Unit,
    onToggleParent: () -> Unit,
    onToggleSubtask: (String) -> Unit,
    onReorderSubtasks: (Int, Int) -> Unit,
    onEditClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val motion = LocalNuntiaMotion.current
    val colorAnimMs = if (motion.level == AnimationLevel.NONE) 0 else motion.screenFadeMs
    val targetCardColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val animatedCardColor by animateColorAsState(
        targetValue = targetCardColor,
        animationSpec = tween(durationMillis = colorAnimMs, easing = FastOutSlowInEasing),
        label = "todoCardBg_${item.entity.id}"
    )

    val targetBorderColor = when {
        isDragging -> Color.Transparent
        isSelected -> MaterialTheme.colorScheme.primary
        item.urgency == TodoCardUrgency.OVERDUE -> StatusError.copy(alpha = 0.48f)
        item.urgency == TodoCardUrgency.TODAY -> StatusWarning.copy(alpha = 0.58f)
        item.urgency == TodoCardUrgency.FUTURE -> StatusSkyBlue.copy(alpha = 0.52f)
        item.urgency == TodoCardUrgency.NONE -> MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
        else -> Color.Transparent
    }
    val animatedBorderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = tween(durationMillis = colorAnimMs, easing = FastOutSlowInEasing),
        label = "todoCardBorder_${item.entity.id}"
    )
    val borderWidth = when {
        isDragging -> 0.dp
        isSelected -> 1.4.dp
        item.urgency == TodoCardUrgency.NONE -> 0.8.dp
        else -> 1.1.dp
    }
    val cardBorder = if (isDragging) null else BorderStroke(borderWidth, animatedBorderColor)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = animatedCardColor,
        border = cardBorder,
        modifier = Modifier.fillMaxWidth()
    ) {
        TodoCardBodyContent(
            item = item,
            isExpanded = isExpanded,
            isArchivedRow = false,
            isSelectionMode = isSelectionMode,
            isSelected = isSelected,
            isDraggingAnyTodo = isDraggingAnyTodo,
            highlightQuery = highlightQuery,
            onCardClick = onCardClick,
            onCardLongPress = null,
            onToggleExpand = onToggleExpand,
            onToggleParent = onToggleParent,
            onToggleSubtask = onToggleSubtask,
            onReorderSubtasks = onReorderSubtasks,
            onEditClick = onEditClick,
            onMoreClick = onMoreClick
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TodoCardBodyContent(
    item: TodoCardUiModel,
    isExpanded: Boolean,
    isArchivedRow: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    isDraggingAnyTodo: Boolean,
    highlightQuery: String,
    onCardClick: () -> Unit,
    onCardLongPress: (() -> Unit)?,
    onToggleExpand: () -> Unit,
    onToggleParent: () -> Unit,
    onToggleSubtask: (String) -> Unit,
    onReorderSubtasks: (Int, Int) -> Unit,
    onEditClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val todo = item.entity
    val view = LocalView.current
    val motion = LocalNuntiaMotion.current
    val expandMs = motion.screenSlideMs.coerceAtLeast(0)
    val fadeMs = motion.screenFadeMs.coerceAtLeast(0)

    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing),
        label = "subtaskChevron_${todo.id}"
    )

    val rowClickModifier = when {
        // 拖拽排序期间或多选模式下禁止整卡点击，彻底杜绝拖拽期展开或误触导致高度跳动
        isDraggingAnyTodo || isSelectionMode -> Modifier
        onCardLongPress != null -> Modifier.combinedClickable(
            onClick = onCardClick,
            onLongClick = {
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onCardLongPress()
            }
        )
        else -> Modifier.clickable(onClick = onCardClick)
    }

    val leftSlotWidth by animateDpAsState(
        targetValue = if (isSelectionMode) 0.dp else 46.dp,
        animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing),
        label = "todoLeftSlotWidth_${todo.id}"
    )
    val leftSlotAlpha by animateFloatAsState(
        targetValue = if (isSelectionMode) 0f else 1f,
        animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing),
        label = "todoLeftSlotAlpha_${todo.id}"
    )
    val startPadding by animateDpAsState(
        targetValue = if (isSelectionMode) 16.dp else 8.dp,
        animationSpec = tween(durationMillis = fadeMs, easing = FastOutSlowInEasing),
        label = "todoStartPad_${todo.id}"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        // 主卡片头部行：严格锁定 68dp 统一高度；多选态平滑隐藏左侧完成圆框，并将勾选热区精准限定在卡片右侧 1/3
        val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .then(rowClickModifier)
                    .padding(start = startPadding, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (leftSlotWidth > 0.5.dp) {
                    Box(
                        modifier = Modifier
                            .width(leftSlotWidth)
                            .height(42.dp)
                            .graphicsLayer { alpha = leftSlotAlpha },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !isSelectionMode && !isDraggingAnyTodo, onClick = onToggleParent),
                            contentAlignment = Alignment.Center
                        ) {
                            TodoRoundCheckbox(
                                checked = todo.isCompleted,
                                urgency = item.urgency
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val highlightBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                    val highlightFg = MaterialTheme.colorScheme.primary
                    Text(
                        text = buildSearchHighlightedText(todo.title, highlightQuery, highlightBg, highlightFg),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (todo.isCompleted || isArchivedRow) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        textDecoration = if (todo.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (item.scheduleBadgeText != null) {
                        val badgeBg = when (item.urgency) {
                            TodoCardUrgency.OVERDUE -> StatusError.copy(alpha = 0.13f)
                            TodoCardUrgency.TODAY -> StatusWarning.copy(alpha = 0.15f)
                            TodoCardUrgency.FUTURE -> StatusSkyBlue.copy(alpha = 0.15f)
                            TodoCardUrgency.NONE, TodoCardUrgency.COMPLETED -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        val badgeFg = when (item.urgency) {
                            TodoCardUrgency.OVERDUE -> StatusError
                            TodoCardUrgency.TODAY -> if (isDarkSurface) StatusWarning else StatusWarningTextLight
                            TodoCardUrgency.FUTURE -> if (isDarkSurface) StatusSkyBlue else StatusSkyBlueTextLight
                            TodoCardUrgency.NONE, TodoCardUrgency.COMPLETED -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Row(
                            modifier = Modifier
                                .height(20.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(badgeBg)
                                .padding(horizontal = 7.dp),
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
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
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
                            .then(
                                if (!isSelectionMode && !isDraggingAnyTodo) Modifier.clickable(onClick = onToggleExpand)
                                else Modifier
                            )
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
                        if (!isSelectionMode) {
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = if (isExpanded) "收起子任务" else "展开子任务",
                                tint = pillFg,
                                modifier = Modifier
                                    .size(15.dp)
                                    .rotate(chevronRotation)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                }

                // 右侧统一 34dp 槽位：常态为「更多 ···」，多选态平滑切换为多选方框
                Box(
                    modifier = Modifier.size(34.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelectionMode) {
                        TodoBatchSelectionCheckbox(selected = isSelected)
                    } else {
                        IconButton(
                            onClick = onMoreClick,
                            enabled = !isDraggingAnyTodo,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreHoriz,
                                contentDescription = "更多操作",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 多选态专属右侧 1/3 勾选点击热区：左侧 2/3 不响应点击防误触，单手点选右侧依然舒适顺手
            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxWidth(1f / 3f)
                        .fillMaxHeight()
                        .clip(
                            if (isArchivedRow) RoundedCornerShape(0.dp)
                            else RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)
                        )
                        .clickable(onClick = onCardClick)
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
        val exitAnim = if (motion.level == AnimationLevel.NONE || isDraggingAnyTodo) {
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
                        highlightQuery = highlightQuery,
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
 * 独立圆角底色 + 严格 44dp 单行等高的子任务行组件，上下间距 8dp 彻底消除挤在一起误点与高低参差。
 */
@Composable
private fun SpacedSubtaskItemRow(
    subtask: TodoSubtask,
    isDragging: Boolean = false,
    highlightQuery: String = "",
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
            .height(44.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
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

        val highlightBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
        val highlightFg = MaterialTheme.colorScheme.primary
        Text(
            text = buildSearchHighlightedText(subtask.title, highlightQuery, highlightBg, highlightFg),
            style = MaterialTheme.typography.bodyMedium,
            color = if (subtask.isCompleted) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            textDecoration = if (subtask.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TodoRoundCheckbox(
    checked: Boolean,
    urgency: TodoCardUrgency
) {
    val ringColor = when {
        checked -> StatusSuccess
        urgency == TodoCardUrgency.OVERDUE -> StatusError
        urgency == TodoCardUrgency.TODAY -> StatusWarning
        urgency == TodoCardUrgency.FUTURE -> StatusSkyBlue
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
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
private fun TodoBatchSelectionCheckbox(
    selected: Boolean
) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .then(
                if (selected) {
                    Modifier.background(MaterialTheme.colorScheme.primary)
                } else {
                    Modifier.border(
                        width = 1.8.dp,
                        color = MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(6.dp)
                    )
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选中",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

private fun buildSearchHighlightedText(
    text: String,
    query: String,
    highlightBackground: Color,
    highlightForeground: Color
): AnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var cursor = 0
        while (cursor < text.length) {
            val matchIndex = text.indexOf(q, startIndex = cursor, ignoreCase = true)
            if (matchIndex < 0) {
                append(text.substring(cursor))
                break
            }
            if (matchIndex > cursor) {
                append(text.substring(cursor, matchIndex))
            }
            withStyle(
                SpanStyle(
                    background = highlightBackground,
                    color = highlightForeground,
                    fontWeight = FontWeight.SemiBold
                )
            ) {
                append(text.substring(matchIndex, matchIndex + q.length))
            }
            cursor = matchIndex + q.length
        }
    }
}

@Composable
private fun EmptySearchTodoCard(
    query: String,
    onClearQuery: () -> Unit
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
        Text(
            text = "未找到匹配「$query」的待办",
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "已同时检索全部待办标题与子任务内容，可尝试更换关键词或切换上方筛选标签。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = onClearQuery,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("清除搜索词")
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
