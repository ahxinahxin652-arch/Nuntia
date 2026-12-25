package com.ahxin.nuntia.feature.todo.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.database.TodoRepository
import com.ahxin.nuntia.core.database.TodoSubtask
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import com.ahxin.nuntia.ui.components.formatTwelveHourTime
import com.ahxin.nuntia.ui.components.reorderList
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 待办列表顶部快捷筛选维度。
 */
enum class TodoFilter(val label: String) {
    ALL("全部"),
    OVERDUE("已逾期"),
    TODAY("今日"),
    CHECKLIST("纯清单")
}

/**
 * 待办列表极简三分组枚举（置顶 / 待完成 / 已完成）。
 */
enum class TodoSectionBucket(val title: String) {
    PINNED("置顶"),
    PENDING("待完成"),
    COMPLETED("已完成")
}

/**
 * 待办卡片四态紧迫度配色枚举。
 */
enum class TodoCardUrgency {
    OVERDUE,
    TODAY,
    FUTURE,
    NONE,
    COMPLETED
}

/**
 * 格式化待办列表卡片上的提醒时间徽章（方案 T2）：
 * - 非当前年份：精简展示 `yyyy年MM月dd日`（如 `2013年05月08日`、`2033年05月18日`），清爽绝不截断；
 * - 当前年份内：展示 `今天/昨天/明天/后天/MM月dd日 + 上午/下午 hh:mm`。
 */
fun formatTodoScheduleBadge(
    timestampMs: Long,
    zone: ZoneId,
    today: LocalDate
): String {
    val zdt = Instant.ofEpochMilli(timestampMs).atZone(zone)
    val targetDate = zdt.toLocalDate()
    if (targetDate.year != today.year) {
        return targetDate.format(TODO_CROSS_YEAR_FMT)
    }
    val timeLabel = formatTwelveHourTime(zdt.hour, zdt.minute).fullLabel
    return when (targetDate) {
        today -> "今天 $timeLabel"
        today.minusDays(1) -> "昨天 $timeLabel"
        today.plusDays(1) -> "明天 $timeLabel"
        today.plusDays(2) -> "后天 $timeLabel"
        else -> "${targetDate.format(TODO_MONTH_DAY_FMT)} $timeLabel"
    }
}

private val TODO_CROSS_YEAR_FMT = DateTimeFormatter.ofPattern("yyyy年MM月dd日")
private val TODO_MONTH_DAY_FMT = DateTimeFormatter.ofPattern("MM月dd日")

/**
 * 单条待办卡片 UI 渲染模型。
 */
data class TodoCardUiModel(
    val entity: TodoItemEntity,
    val subtasks: List<TodoSubtask>,
    val completedSubtaskCount: Int,
    val totalSubtaskCount: Int,
    val bucket: TodoSectionBucket,
    val urgency: TodoCardUrgency,
    val isOverdue: Boolean,
    val scheduleBadgeText: String?
)

/**
 * 撤销动作类型：支持「完成撤销」与「批量删除撤销」两类快照恢复。
 */
enum class TodoUndoKind {
    NONE,
    COMPLETION,
    BATCH_DELETE
}

/**
 * 待办操作反馈（支持「撤销」快照恢复）。
 */
data class TodoSnackbarEvent(
    val message: String,
    val undoKind: TodoUndoKind = TodoUndoKind.NONE
) {
    val withUndo: Boolean get() = undoKind != TodoUndoKind.NONE
}

/**
 * 判断单条待办（标题或任意子任务）是否命中搜索关键词（不区分大小写）。
 */
internal fun matchesTodoSearchQuery(
    entity: TodoItemEntity,
    subtasks: List<TodoSubtask>,
    query: String
): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    if (entity.title.contains(q, ignoreCase = true)) return true
    return subtasks.any { it.title.contains(q, ignoreCase = true) }
}

/**
 * 判断待办是否存在命中搜索关键词的子任务，用于搜索态自动临时展开并高亮。
 */
internal fun hasMatchingSubtaskForQuery(
    subtasks: List<TodoSubtask>,
    query: String
): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return false
    return subtasks.any { it.title.contains(q, ignoreCase = true) }
}

/**
 * 待办清单主页聚合 UI 状态（极简三分组 + 搜索过滤 + 多选批量管理）。
 */
data class TodoListUiState(
    val isLoading: Boolean = true,
    val filter: TodoFilter = TodoFilter.ALL,
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
    val pinnedItems: List<TodoCardUiModel> = emptyList(),
    val pendingItems: List<TodoCardUiModel> = emptyList(),
    val completedItems: List<TodoCardUiModel> = emptyList(),
    val expandedTodoIds: Set<Long> = emptySet(),
    val autoExpandedSearchTodoIds: Set<Long> = emptySet(),
    val isCompletedSectionExpanded: Boolean = false,
    val autoExpandCompletedForSearch: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedTodoIds: Set<Long> = emptySet(),
    val isDraggingTodo: Boolean = false,
    val totalUncompletedCount: Int = 0,
    val overdueCount: Int = 0,
    val todayCount: Int = 0,
    val checklistCount: Int = 0,
    val earliestCountdown: String? = null
) {
    val hasAnyActiveOrCompletedInFilter: Boolean
        get() = pinnedItems.isNotEmpty() ||
            pendingItems.isNotEmpty() ||
            (filter == TodoFilter.ALL && completedItems.isNotEmpty())
}

private data class LocalViewSelectionState(
    val filter: TodoFilter = TodoFilter.ALL,
    val isSearchActive: Boolean = false,
    val searchQuery: String = "",
    val expandedTodoIds: Set<Long> = emptySet(),
    val completedExpanded: Boolean = false,
    val isSelectionMode: Boolean = false,
    val selectedTodoIds: Set<Long> = emptySet(),
    val isDraggingTodo: Boolean = false
)

/**
 * 待办事项列表页 ViewModel。
 *
 * @description 驱动极简三分组（置顶 / 待完成 / 已完成）待办列表与方案 S1 排序（有提醒按提醒时间升序优先，随时清单按创建时间倒序沉底）、组内长按拖拽排序持久化、Google Keep 风格长按多选批量删除（多选态下仍可随时拖拽排序）以及基于快照的一键撤销恢复。
 * @author Ahxin
 * @date 2026-12-22
 */
class TodoViewModel(
    private val todoRepository: TodoRepository,
    private val alarmRescheduler: AlarmRescheduler,
    private val clock: NuntiaClock
) : ViewModel() {

    companion object {
        private const val MINUTE_MS = 60_000L
        private const val BOUNDARY_PAD_MS = 150L
    }

    private val selectionState = MutableStateFlow(LocalViewSelectionState())
    private val snackbarChannel = Channel<TodoSnackbarEvent>(Channel.BUFFERED)
    val snackbarEvents: Flow<TodoSnackbarEvent> = snackbarChannel.receiveAsFlow()

    @Volatile
    private var lastCompletionUndoSnapshot: TodoItemEntity? = null

    @Volatile
    private var lastBatchDeleteSnapshots: List<TodoItemEntity> = emptyList()

    @Volatile
    private var latestActiveTodos: List<TodoItemEntity> = emptyList()

    /**
     * 省电冷流时钟：挂载在 SharingStarted.WhileSubscribed(5_000) 下，退后台自动冻结；
     * 前台运行时仅在下一整分钟跳变边界或最近未完成待办到期瞬间唤醒（无未来提醒待办时对齐至次日 00:00）。
     */
    private val ticker = flow {
        while (true) {
            val now = clock.nowMillis()
            emit(now)
            delay(computeNextTickDelayMs(now, latestActiveTodos, clock.currentZoneId()))
        }
    }

    val uiState: StateFlow<TodoListUiState> = combine(
        todoRepository.observeActiveTodos().onEach { latestActiveTodos = it },
        selectionState,
        ticker
    ) { todos, sel, now ->
        val zone = clock.currentZoneId()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

        val sortedPinnedEntities = TodoListSorter.sortPinned(
            todos.filter { !it.isCompleted && it.isPinned }
        )
        val sortedPendingEntities = TodoListSorter.sortPendingS1(
            todos.filter { !it.isCompleted && !it.isPinned }
        )
        val sortedCompletedEntities = TodoListSorter.sortCompleted(
            todos.filter { it.isCompleted }
        )

        val allPinned = sortedPinnedEntities.map { mapToCardUiModel(it, TodoSectionBucket.PINNED, now, zone, today) }
        val allPending = sortedPendingEntities.map { mapToCardUiModel(it, TodoSectionBucket.PENDING, now, zone, today) }
        val allCompleted = sortedCompletedEntities.map { mapToCardUiModel(it, TodoSectionBucket.COMPLETED, now, zone, today) }

        val allUncompleted = allPinned + allPending
        val overdueCount = allUncompleted.count { it.isOverdue }
        val todayCount = allUncompleted.count { isTodayFuture(it, zone, today) }
        val checklistCount = allUncompleted.count { it.entity.reminderAt == null }

        val earliestFuture = todos
            .filter { !it.isCompleted && it.reminderAt != null && it.reminderAt >= now }
            .minOfOrNull { it.reminderAt!! }
        val earliestCountdown = earliestFuture?.let { formatFutureCountdown(it - now) }

        fun matchesFilter(item: TodoCardUiModel): Boolean = when (sel.filter) {
            TodoFilter.ALL -> true
            TodoFilter.OVERDUE -> item.isOverdue
            TodoFilter.TODAY -> isTodayFuture(item, zone, today)
            TodoFilter.CHECKLIST -> item.entity.reminderAt == null
        }

        val activeQuery = if (sel.isSearchActive) sel.searchQuery.trim() else ""
        fun matchesSearch(item: TodoCardUiModel): Boolean =
            matchesTodoSearchQuery(item.entity, item.subtasks, activeQuery)

        val filteredPinned = allPinned.filter { matchesFilter(it) && matchesSearch(it) }
        val filteredPending = allPending.filter { matchesFilter(it) && matchesSearch(it) }
        val filteredCompleted = if (sel.filter == TodoFilter.ALL) {
            allCompleted.filter(::matchesSearch)
        } else {
            emptyList()
        }

        val autoExpandedSearchIds = if (activeQuery.isEmpty()) {
            emptySet()
        } else {
            buildSet {
                filteredPinned.forEach { if (hasMatchingSubtaskForQuery(it.subtasks, activeQuery)) add(it.entity.id) }
                filteredPending.forEach { if (hasMatchingSubtaskForQuery(it.subtasks, activeQuery)) add(it.entity.id) }
                filteredCompleted.forEach { if (hasMatchingSubtaskForQuery(it.subtasks, activeQuery)) add(it.entity.id) }
            }
        }

        val visibleIds = buildSet {
            filteredPinned.forEach { add(it.entity.id) }
            filteredPending.forEach { add(it.entity.id) }
            filteredCompleted.forEach { add(it.entity.id) }
        }
        val activeSelectedIds = sel.selectedTodoIds.intersect(visibleIds)

        TodoListUiState(
            isLoading = false,
            filter = sel.filter,
            isSearchActive = sel.isSearchActive,
            searchQuery = sel.searchQuery,
            pinnedItems = filteredPinned,
            pendingItems = filteredPending,
            completedItems = filteredCompleted,
            expandedTodoIds = sel.expandedTodoIds,
            autoExpandedSearchTodoIds = autoExpandedSearchIds,
            isCompletedSectionExpanded = sel.completedExpanded,
            autoExpandCompletedForSearch = activeQuery.isNotEmpty() && filteredCompleted.isNotEmpty(),
            isSelectionMode = sel.isSelectionMode && visibleIds.isNotEmpty(),
            selectedTodoIds = activeSelectedIds,
            isDraggingTodo = sel.isDraggingTodo,
            totalUncompletedCount = allUncompleted.size,
            overdueCount = overdueCount,
            todayCount = todayCount,
            checklistCount = checklistCount,
            earliestCountdown = earliestCountdown
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = TodoListUiState(isLoading = true)
    )

    fun selectFilter(filter: TodoFilter) {
        selectionState.update { it.copy(filter = filter) }
    }

    /**
     * 进入待办搜索态（自动退出多选与拖拽锁定，不影响原有展开记录）。
     */
    fun openSearch() {
        selectionState.update {
            it.copy(
                isSearchActive = true,
                isSelectionMode = false,
                selectedTodoIds = emptySet(),
                isDraggingTodo = false
            )
        }
    }

    /**
     * 更新待办搜索关键词（实时过滤标题与子任务）。
     */
    fun updateSearchQuery(query: String) {
        selectionState.update { it.copy(searchQuery = query) }
    }

    /**
     * 退出待办搜索态并清空关键词，恢复常态列表展示。
     */
    fun closeSearch() {
        selectionState.update {
            it.copy(
                isSearchActive = false,
                searchQuery = ""
            )
        }
    }

    fun toggleExpanded(todoId: Long) {
        selectionState.update { current ->
            if (current.isDraggingTodo || current.isSelectionMode) return@update current
            val next = if (todoId in current.expandedTodoIds) {
                current.expandedTodoIds - todoId
            } else {
                current.expandedTodoIds + todoId
            }
            current.copy(expandedTodoIds = next)
        }
    }

    /**
     * 更新待办组拖拽激活状态：起拖瞬间立即禁止任何待办条展开，收尾自动解锁。
     */
    fun setDraggingTodo(dragging: Boolean) {
        selectionState.update { current ->
            if (current.isDraggingTodo == dragging) current
            else current.copy(isDraggingTodo = dragging)
        }
    }

    /**
     * 拖拽排序真正开始移动时永久清空全部展开记录，结束拖拽后绝不恢复此前展开的待办条。
     */
    fun collapseAllExpandedTodos() {
        selectionState.update { current ->
            if (current.expandedTodoIds.isEmpty()) current
            else current.copy(expandedTodoIds = emptySet())
        }
    }

    fun toggleCompletedSection() {
        selectionState.update { current ->
            if (current.isDraggingTodo) current
            else current.copy(completedExpanded = !current.completedExpanded)
        }
    }

    fun enterSelectionMode(initialTodoId: Long) {
        selectionState.update { current ->
            current.copy(
                isSelectionMode = true,
                isDraggingTodo = false,
                selectedTodoIds = current.selectedTodoIds + initialTodoId
            )
        }
    }

    fun toggleSelection(todoId: Long) {
        selectionState.update { current ->
            val next = if (todoId in current.selectedTodoIds) {
                current.selectedTodoIds - todoId
            } else {
                current.selectedTodoIds + todoId
            }
            current.copy(
                isSelectionMode = next.isNotEmpty(),
                isDraggingTodo = false,
                selectedTodoIds = next
            )
        }
    }

    fun clearSelection() {
        selectionState.update {
            it.copy(isSelectionMode = false, selectedTodoIds = emptySet())
        }
    }

    fun deleteSelectedTodos() {
        val ids = uiState.value.selectedTodoIds.toList()
        if (ids.isEmpty()) return
        clearSelection()
        viewModelScope.launch {
            val deleted = todoRepository.deleteTodos(ids)
            if (deleted.isNotEmpty()) {
                lastBatchDeleteSnapshots = deleted
                selectionState.update { it.copy(expandedTodoIds = it.expandedTodoIds - ids.toSet()) }
                snackbarChannel.trySend(
                    TodoSnackbarEvent(
                        message = "已删除 ${deleted.size} 项待办",
                        undoKind = TodoUndoKind.BATCH_DELETE
                    )
                )
            }
        }
    }

    fun toggleTodoCompleted(todo: TodoItemEntity) {
        viewModelScope.launch {
            if (!todo.isCompleted) {
                val snapshot = todoRepository.completeTodoAndAllSubtasks(todo.id)
                if (snapshot != null) {
                    lastCompletionUndoSnapshot = snapshot
                    val subCount = snapshot.parseSubtasks().size
                    val msg = if (subCount > 0) {
                        "已完成「${snapshot.title}」（含 $subCount 项子任务）"
                    } else {
                        "已完成「${snapshot.title}」"
                    }
                    snackbarChannel.trySend(TodoSnackbarEvent(message = msg, undoKind = TodoUndoKind.COMPLETION))
                }
            } else {
                todoRepository.reopenTodo(todo.id)
            }
        }
    }

    fun toggleSubtask(todoId: Long, subtaskId: String) {
        viewModelScope.launch {
            val outcome = todoRepository.toggleSubtask(todoId, subtaskId) ?: return@launch
            if (outcome.autoCompletedParent) {
                lastCompletionUndoSnapshot = outcome.previousSnapshot
                snackbarChannel.trySend(
                    TodoSnackbarEvent(
                        message = "「${outcome.previousSnapshot.title}」子任务已全部完成，自动归入已完成",
                        undoKind = TodoUndoKind.COMPLETION
                    )
                )
            }
        }
    }

    fun performUndo(kind: TodoUndoKind) {
        when (kind) {
            TodoUndoKind.COMPLETION -> {
                val snapshot = lastCompletionUndoSnapshot ?: return
                lastCompletionUndoSnapshot = null
                viewModelScope.launch { todoRepository.restoreSnapshot(snapshot) }
            }
            TodoUndoKind.BATCH_DELETE -> {
                val snapshots = lastBatchDeleteSnapshots
                if (snapshots.isEmpty()) return
                lastBatchDeleteSnapshots = emptyList()
                viewModelScope.launch { todoRepository.restoreDeletedTodos(snapshots) }
            }
            TodoUndoKind.NONE -> Unit
        }
    }

    fun togglePinned(todo: TodoItemEntity) {
        viewModelScope.launch {
            val nextPinned = !todo.isPinned
            todoRepository.setPinned(todo.id, nextPinned)
            snackbarChannel.trySend(
                TodoSnackbarEvent(
                    message = if (nextPinned) "已置顶「${todo.title}」" else "已取消置顶「${todo.title}」"
                )
            )
        }
    }

    /**
     * 组内拖拽排序（仅限置顶或待完成分组，在常态与多选态下均可触发）。
     */
    fun reorderTodosInBucket(bucket: TodoSectionBucket, fromIndex: Int, toIndex: Int) {
        if (bucket == TodoSectionBucket.COMPLETED) return
        val currentList = when (bucket) {
            TodoSectionBucket.PINNED -> uiState.value.pinnedItems
            TodoSectionBucket.PENDING -> uiState.value.pendingItems
            TodoSectionBucket.COMPLETED -> return
        }
        val reordered = reorderList(currentList, fromIndex, toIndex)
        if (reordered == currentList) return
        val orderedIds = reordered.map { it.entity.id }
        viewModelScope.launch {
            todoRepository.reorderTodosInGroup(orderedIds)
        }
    }

    fun reorderSubtasks(todoId: Long, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            todoRepository.reorderSubtasks(todoId, fromIndex, toIndex)
        }
    }

    fun deleteTodo(todo: TodoItemEntity) {
        viewModelScope.launch {
            val deleted = todoRepository.deleteTodos(listOf(todo.id))
            if (deleted.isNotEmpty()) {
                lastBatchDeleteSnapshots = deleted
                selectionState.update { it.copy(expandedTodoIds = it.expandedTodoIds - todo.id) }
                snackbarChannel.trySend(
                    TodoSnackbarEvent(
                        message = "已删除「${todo.title}」",
                        undoKind = TodoUndoKind.BATCH_DELETE
                    )
                )
            }
        }
    }

    fun triggerFiveSecondTest(todoId: Long): Boolean =
        alarmRescheduler.scheduleTodoTestTrigger(todoId, delayMs = 5_000L)

    private fun isTodayFuture(item: TodoCardUiModel, zone: ZoneId, today: LocalDate): Boolean {
        val ts = item.entity.reminderAt ?: return false
        if (item.isOverdue) return false
        return Instant.ofEpochMilli(ts).atZone(zone).toLocalDate() == today
    }

    private fun mapToCardUiModel(
        entity: TodoItemEntity,
        bucket: TodoSectionBucket,
        now: Long,
        zone: ZoneId,
        today: LocalDate
    ): TodoCardUiModel {
        val subtasks = entity.parseSubtasks()
        val doneSubs = subtasks.count { it.isCompleted }
        val reminderAt = entity.reminderAt
        val isOverdue = !entity.isCompleted && reminderAt != null && reminderAt < now
        val urgency = when {
            entity.isCompleted -> TodoCardUrgency.COMPLETED
            reminderAt == null -> TodoCardUrgency.NONE
            isOverdue -> TodoCardUrgency.OVERDUE
            Instant.ofEpochMilli(reminderAt).atZone(zone).toLocalDate() == today -> TodoCardUrgency.TODAY
            else -> TodoCardUrgency.FUTURE
        }
        val scheduleText = reminderAt?.let { formatTodoScheduleBadge(it, zone, today) }

        return TodoCardUiModel(
            entity = entity,
            subtasks = subtasks,
            completedSubtaskCount = doneSubs,
            totalSubtaskCount = subtasks.size,
            bucket = bucket,
            urgency = urgency,
            isOverdue = isOverdue,
            scheduleBadgeText = scheduleText
        )
    }

    private fun computeNextTickDelayMs(
        nowMillis: Long,
        todos: List<TodoItemEntity>,
        zone: ZoneId
    ): Long {
        val nextMidnight = Instant.ofEpochMilli(nowMillis)
            .atZone(zone)
            .toLocalDate()
            .plusDays(1)
            .atStartOfDay(zone)
            .toInstant()
            .toEpochMilli()
        val earliestFuture = todos
            .filter { !it.isCompleted && it.reminderAt != null && it.reminderAt > nowMillis }
            .minOfOrNull { it.reminderAt!! }

        if (earliestFuture == null) {
            return ((nextMidnight - nowMillis) + BOUNDARY_PAD_MS).coerceAtLeast(1_000L)
        }
        val untilDue = (earliestFuture - nowMillis) + BOUNDARY_PAD_MS
        val untilNextMinute = (MINUTE_MS - (nowMillis % MINUTE_MS)) + BOUNDARY_PAD_MS
        val untilMidnight = (nextMidnight - nowMillis) + BOUNDARY_PAD_MS
        return minOf(untilDue, untilNextMinute, untilMidnight).coerceIn(500L, MINUTE_MS + BOUNDARY_PAD_MS)
    }

    private fun formatFutureCountdown(deltaMs: Long): String {
        val totalMinutes = ((deltaMs + MINUTE_MS - 1L) / MINUTE_MS).coerceAtLeast(1L)
        return when {
            totalMinutes < 60L -> "${totalMinutes} 分钟后"
            totalMinutes < 24L * 60L -> {
                val h = totalMinutes / 60L
                val m = totalMinutes % 60L
                if (m == 0L) "${h} 小时后" else "${h} 小时 ${m} 分后"
            }
            else -> "${totalMinutes / (24L * 60L)} 天后"
        }
    }
}
