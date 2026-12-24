package com.ahxin.nuntia.feature.todo.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.database.TodoRepository
import com.ahxin.nuntia.core.database.TodoSubtask
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import com.ahxin.nuntia.ui.components.formatTwelveHourTime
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
 * 待办列表时间紧迫度分组枚举。
 */
enum class TodoSectionBucket(val title: String) {
    PINNED("已置顶"),
    OVERDUE("已逾期"),
    TODAY("今天"),
    UPCOMING("即将到来"),
    CHECKLIST("随时清单"),
    COMPLETED("已完成")
}

/**
 * 单条待办卡片 UI 渲染模型。
 */
data class TodoCardUiModel(
    val entity: TodoItemEntity,
    val subtasks: List<TodoSubtask>,
    val completedSubtaskCount: Int,
    val totalSubtaskCount: Int,
    val bucket: TodoSectionBucket,
    val isOverdue: Boolean,
    val scheduleBadgeText: String?
)

/**
 * 待办操作反馈（支持「撤销」快照恢复）。
 */
data class TodoSnackbarEvent(
    val message: String,
    val withUndo: Boolean = false
)

/**
 * 待办清单主页聚合 UI 状态。
 */
data class TodoListUiState(
    val isLoading: Boolean = true,
    val filter: TodoFilter = TodoFilter.ALL,
    val pinnedItems: List<TodoCardUiModel> = emptyList(),
    val overdueItems: List<TodoCardUiModel> = emptyList(),
    val todayItems: List<TodoCardUiModel> = emptyList(),
    val upcomingItems: List<TodoCardUiModel> = emptyList(),
    val checklistItems: List<TodoCardUiModel> = emptyList(),
    val completedItems: List<TodoCardUiModel> = emptyList(),
    val expandedTodoIds: Set<Long> = emptySet(),
    val isCompletedSectionExpanded: Boolean = false,
    val totalUncompletedCount: Int = 0,
    val overdueCount: Int = 0,
    val todayCount: Int = 0,
    val checklistCount: Int = 0,
    val earliestCountdown: String? = null
) {
    val hasAnyActiveOrCompletedInFilter: Boolean
        get() = pinnedItems.isNotEmpty() ||
            overdueItems.isNotEmpty() ||
            todayItems.isNotEmpty() ||
            upcomingItems.isNotEmpty() ||
            checklistItems.isNotEmpty() ||
            (filter == TodoFilter.ALL && completedItems.isNotEmpty())
}

private data class LocalViewSelectionState(
    val filter: TodoFilter = TodoFilter.ALL,
    val expandedTodoIds: Set<Long> = emptySet(),
    val completedExpanded: Boolean = false
)

/**
 * 待办事项列表页 ViewModel。
 *
 * @description 负责驱动按时间紧迫度（已逾期 / 今天 / 即将到来 / 随时清单 / 已完成）分组的待办列表、子任务手风琴展开状态保持、父项一键全完成与子任务全满自动归入已完成，以及基于实体快照的一键撤销恢复。
 * @author Ahxin
 * @date 2026-12-22
 */
class TodoViewModel(
    private val todoRepository: TodoRepository,
    private val alarmRescheduler: AlarmRescheduler,
    private val clock: NuntiaClock
) : ViewModel() {

    companion object {
        private val MONTH_DAY_FMT = DateTimeFormatter.ofPattern("MM月dd日")
        private const val MINUTE_MS = 60_000L
        private const val BOUNDARY_PAD_MS = 150L
    }

    private val selectionState = MutableStateFlow(LocalViewSelectionState())
    private val snackbarChannel = Channel<TodoSnackbarEvent>(Channel.BUFFERED)
    val snackbarEvents: Flow<TodoSnackbarEvent> = snackbarChannel.receiveAsFlow()

    @Volatile
    private var lastUndoSnapshot: TodoItemEntity? = null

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

        val mapped = todos.map { entity -> mapToCardUiModel(entity, now, zone, today) }

        val allPinned = mapped
            .filter { it.bucket == TodoSectionBucket.PINNED }
            .sortedWith(
                compareBy<TodoCardUiModel> { !it.isOverdue }
                    .thenBy { it.entity.reminderAt ?: Long.MAX_VALUE }
                    .thenByDescending { it.entity.updatedAt }
            )
        val allOverdue = mapped
            .filter { it.bucket == TodoSectionBucket.OVERDUE }
            .sortedBy { it.entity.reminderAt ?: Long.MAX_VALUE }
        val allToday = mapped
            .filter { it.bucket == TodoSectionBucket.TODAY }
            .sortedBy { it.entity.reminderAt ?: Long.MAX_VALUE }
        val allUpcoming = mapped
            .filter { it.bucket == TodoSectionBucket.UPCOMING }
            .sortedBy { it.entity.reminderAt ?: Long.MAX_VALUE }
        val allChecklist = mapped
            .filter { it.bucket == TodoSectionBucket.CHECKLIST }
            .sortedByDescending { it.entity.createdAt }
        val allCompleted = mapped
            .filter { it.bucket == TodoSectionBucket.COMPLETED }
            .sortedByDescending { it.entity.completedAt ?: it.entity.updatedAt }

        val earliestFuture = todos
            .filter { !it.isCompleted && it.reminderAt != null && it.reminderAt >= now }
            .minOfOrNull { it.reminderAt!! }
        val earliestCountdown = earliestFuture?.let { formatFutureCountdown(it - now) }

        val pinnedOverdue = allPinned.filter { it.isOverdue }
        val pinnedToday = allPinned.filter { item ->
            val ts = item.entity.reminderAt
            ts != null && !item.isOverdue && Instant.ofEpochMilli(ts).atZone(zone).toLocalDate() == today
        }
        val pinnedChecklist = allPinned.filter { it.entity.reminderAt == null }

        val filteredPinned = when (sel.filter) {
            TodoFilter.ALL -> allPinned
            TodoFilter.OVERDUE -> pinnedOverdue
            TodoFilter.TODAY -> pinnedToday
            TodoFilter.CHECKLIST -> pinnedChecklist
        }
        val filteredOverdue = when (sel.filter) {
            TodoFilter.ALL, TodoFilter.OVERDUE -> allOverdue
            else -> emptyList()
        }
        val filteredToday = when (sel.filter) {
            TodoFilter.ALL, TodoFilter.TODAY -> allToday
            else -> emptyList()
        }
        val filteredUpcoming = when (sel.filter) {
            TodoFilter.ALL -> allUpcoming
            else -> emptyList()
        }
        val filteredChecklist = when (sel.filter) {
            TodoFilter.ALL, TodoFilter.CHECKLIST -> allChecklist
            else -> emptyList()
        }
        val filteredCompleted = when (sel.filter) {
            TodoFilter.ALL -> allCompleted
            else -> emptyList()
        }

        TodoListUiState(
            isLoading = false,
            filter = sel.filter,
            pinnedItems = filteredPinned,
            overdueItems = filteredOverdue,
            todayItems = filteredToday,
            upcomingItems = filteredUpcoming,
            checklistItems = filteredChecklist,
            completedItems = filteredCompleted,
            expandedTodoIds = sel.expandedTodoIds,
            isCompletedSectionExpanded = sel.completedExpanded,
            totalUncompletedCount = allPinned.size + allOverdue.size + allToday.size + allUpcoming.size + allChecklist.size,
            overdueCount = allOverdue.size + pinnedOverdue.size,
            todayCount = allToday.size + pinnedToday.size,
            checklistCount = allChecklist.size + pinnedChecklist.size,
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

    fun toggleExpanded(todoId: Long) {
        selectionState.update { current ->
            val next = if (todoId in current.expandedTodoIds) {
                current.expandedTodoIds - todoId
            } else {
                current.expandedTodoIds + todoId
            }
            current.copy(expandedTodoIds = next)
        }
    }

    fun toggleCompletedSection() {
        selectionState.update { it.copy(completedExpanded = !it.completedExpanded) }
    }

    fun toggleTodoCompleted(todo: TodoItemEntity) {
        viewModelScope.launch {
            if (!todo.isCompleted) {
                val snapshot = todoRepository.completeTodoAndAllSubtasks(todo.id)
                if (snapshot != null) {
                    lastUndoSnapshot = snapshot
                    val subCount = snapshot.parseSubtasks().size
                    val msg = if (subCount > 0) {
                        "已完成「${snapshot.title}」（含 $subCount 项子任务）"
                    } else {
                        "已完成「${snapshot.title}」"
                    }
                    snackbarChannel.trySend(TodoSnackbarEvent(message = msg, withUndo = true))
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
                lastUndoSnapshot = outcome.previousSnapshot
                snackbarChannel.trySend(
                    TodoSnackbarEvent(
                        message = "「${outcome.previousSnapshot.title}」子任务已全部完成，自动归入已完成",
                        withUndo = true
                    )
                )
            }
        }
    }

    fun undoLastCompletion() {
        val snapshot = lastUndoSnapshot ?: return
        lastUndoSnapshot = null
        viewModelScope.launch {
            todoRepository.restoreSnapshot(snapshot)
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

    fun reorderSubtasks(todoId: Long, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            todoRepository.reorderSubtasks(todoId, fromIndex, toIndex)
        }
    }

    fun deleteTodo(todo: TodoItemEntity) {
        viewModelScope.launch {
            todoRepository.deleteTodo(todo.id)
            selectionState.update { it.copy(expandedTodoIds = it.expandedTodoIds - todo.id) }
            snackbarChannel.trySend(TodoSnackbarEvent(message = "已删除「${todo.title}」"))
        }
    }

    fun triggerFiveSecondTest(todoId: Long): Boolean =
        alarmRescheduler.scheduleTodoTestTrigger(todoId, delayMs = 5_000L)

    private fun mapToCardUiModel(
        entity: TodoItemEntity,
        now: Long,
        zone: ZoneId,
        today: LocalDate
    ): TodoCardUiModel {
        val subtasks = entity.parseSubtasks()
        val doneSubs = subtasks.count { it.isCompleted }
        val reminderAt = entity.reminderAt

        val bucket: TodoSectionBucket
        val isOverdue: Boolean
        val scheduleText: String?

        if (entity.isCompleted) {
            bucket = TodoSectionBucket.COMPLETED
            isOverdue = false
            scheduleText = reminderAt?.let { ts ->
                formatAbsoluteSchedule(ts, zone, today)
            }
        } else if (entity.isPinned) {
            bucket = TodoSectionBucket.PINNED
            isOverdue = reminderAt != null && reminderAt < now
            scheduleText = reminderAt?.let { ts ->
                formatAbsoluteSchedule(ts, zone, today)
            }
        } else if (reminderAt == null) {
            bucket = TodoSectionBucket.CHECKLIST
            isOverdue = false
            scheduleText = null
        } else if (reminderAt < now) {
            bucket = TodoSectionBucket.OVERDUE
            isOverdue = true
            scheduleText = formatAbsoluteSchedule(reminderAt, zone, today)
        } else {
            isOverdue = false
            val targetZdt = Instant.ofEpochMilli(reminderAt).atZone(zone)
            val targetDate = targetZdt.toLocalDate()
            bucket = if (targetDate == today) TodoSectionBucket.TODAY else TodoSectionBucket.UPCOMING
            scheduleText = formatAbsoluteSchedule(reminderAt, zone, today)
        }

        return TodoCardUiModel(
            entity = entity,
            subtasks = subtasks,
            completedSubtaskCount = doneSubs,
            totalSubtaskCount = subtasks.size,
            bucket = bucket,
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

    private fun formatAbsoluteSchedule(timestampMs: Long, zone: ZoneId, today: LocalDate): String {
        val zdt = Instant.ofEpochMilli(timestampMs).atZone(zone)
        val timeLabel = formatTwelveHourTime(zdt.hour, zdt.minute).fullLabel
        return when (zdt.toLocalDate()) {
            today -> "今天 $timeLabel"
            today.minusDays(1) -> "昨天 $timeLabel"
            today.plusDays(1) -> "明天 $timeLabel"
            today.plusDays(2) -> "后天 $timeLabel"
            else -> "${zdt.format(MONTH_DAY_FMT)} $timeLabel"
        }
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
