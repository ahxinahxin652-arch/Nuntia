package com.ahxin.nuntia.core.database

import com.ahxin.nuntia.core.audio.NotificationHelper
import com.ahxin.nuntia.core.common.AudioFileManager
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import kotlinx.coroutines.flow.Flow

/**
 * 子任务切换后的状态反馈结果。
 */
data class SubtaskToggleOutcome(
    val previousSnapshot: TodoItemEntity,
    val autoCompletedParent: Boolean
)

/**
 * 待办事项业务数据仓库。
 *
 * @description 封装待办事项与子任务的增删改查、父项一键级联全完成、子任务全满自动归入已完成、撤销快照恢复以及跨表孤儿音频联合回收，每次提醒状态变更后自动驱动全局 4 槽闹钟重调度。
 * @author Ahxin
 * @date 2026-12-22
 */
class TodoRepository(
    private val todoDao: TodoDao,
    private val taskDao: CronTaskDao,
    private val clock: NuntiaClock,
    private val audioFileManager: AudioFileManager? = null,
    private val notificationHelper: NotificationHelper? = null,
    private val alarmRescheduler: AlarmRescheduler
) {
    fun observeActiveTodos(): Flow<List<TodoItemEntity>> = todoDao.observeActiveTodos()

    suspend fun getById(id: Long): TodoItemEntity? = todoDao.getById(id)

    suspend fun saveTodo(rawTodo: TodoItemEntity): Result<Long> {
        val trimmedTitle = rawTodo.title.trim()
        if (trimmedTitle.isBlank()) {
            return Result.failure(IllegalArgumentException("请输入待办标题"))
        }

        val now = clock.nowMillis()
        val constrained = rawTodo.copy(title = trimmedTitle).enforceConstraints()
        val existing = if (constrained.id > 0L) todoDao.getById(constrained.id) else null

        val resolvedFired = when {
            constrained.reminderAt == null -> false
            constrained.isCompleted -> true
            existing == null -> constrained.reminderAt <= now
            existing.reminderAt != constrained.reminderAt -> constrained.reminderAt <= now
            constrained.reminderAt > now -> false
            else -> existing.reminderFired
        }

        val subs = constrained.parseSubtasks()
        val autoCompleteFromSubs = !constrained.isCompleted &&
            subs.isNotEmpty() &&
            subs.all { it.isCompleted }

        val finalCompleted = constrained.isCompleted || autoCompleteFromSubs
        val finalCompletedAt = when {
            finalCompleted -> existing?.completedAt ?: now
            else -> null
        }

        val resolvedPinnedAt = when {
            !constrained.isPinned -> null
            existing?.isPinned == true -> existing.pinnedAt ?: constrained.pinnedAt ?: now
            else -> constrained.pinnedAt ?: now
        }
        val resolvedSortOrder = when {
            existing == null -> 0
            existing.isPinned != constrained.isPinned -> 0
            else -> existing.sortOrder
        }

        val prepared = constrained.copy(
            reminderFired = if (finalCompleted) true else resolvedFired,
            isCompleted = finalCompleted,
            completedAt = finalCompletedAt,
            pinnedAt = resolvedPinnedAt,
            sortOrder = resolvedSortOrder,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now
        )

        val savedId = if (prepared.id == 0L) {
            todoDao.insert(prepared)
        } else {
            todoDao.update(prepared)
            prepared.id
        }

        if (finalCompleted) {
            notificationHelper?.cancelTodoNotifications(savedId)
        }
        cleanupOrphanAudio()
        alarmRescheduler.rescheduleNext()
        return Result.success(savedId)
    }

    /**
     * 一键完成指定待办及其名下全部子任务（供列表主勾选框、通知栏、轻弹窗与强闹钟完成按钮统一调用）。
     * 返回变更前的实体快照以支持列表页「撤销」恢复。
     */
    suspend fun completeTodoAndAllSubtasks(todoId: Long): TodoItemEntity? {
        val current = todoDao.getById(todoId) ?: return null
        val now = clock.nowMillis()
        val completedSubtasks = current.parseSubtasks().map { it.copy(isCompleted = true) }
        todoDao.updateCompletionAndSubtasks(
            id = todoId,
            subtasksJson = TodoItemEntity.encodeSubtasks(completedSubtasks),
            completed = true,
            completedAt = now,
            reminderFired = true,
            updatedAt = now
        )
        notificationHelper?.cancelTodoNotifications(todoId)
        alarmRescheduler.rescheduleNext()
        return current
    }

    /**
     * 将已完成的待办重新恢复为未完成状态；若其子任务此前全满，同步重置子任务勾选态以避免立即再次触发全满自动归档。
     */
    suspend fun reopenTodo(todoId: Long) {
        val current = todoDao.getById(todoId) ?: return
        val now = clock.nowMillis()
        val currentSubs = current.parseSubtasks()
        val reopenedSubs = if (currentSubs.isNotEmpty() && currentSubs.all { it.isCompleted }) {
            currentSubs.map { it.copy(isCompleted = false) }
        } else {
            currentSubs
        }
        val shouldRearm = current.reminderAt != null && current.reminderAt > now
        todoDao.updateCompletionAndSubtasks(
            id = todoId,
            subtasksJson = TodoItemEntity.encodeSubtasks(reopenedSubs),
            completed = false,
            completedAt = null,
            reminderFired = !shouldRearm,
            updatedAt = now
        )
        alarmRescheduler.rescheduleNext()
    }

    /**
     * 切换单条子任务完成态：
     * - 当所有子任务均勾选完成时，自动将父待办归入「已完成」并解除未触发闹钟；
     * - 当从已完成待办中取消勾选任一子任务时，自动将父待办恢复为未完成。
     */
    suspend fun toggleSubtask(todoId: Long, subtaskId: String): SubtaskToggleOutcome? {
        val current = todoDao.getById(todoId) ?: return null
        val subs = current.parseSubtasks()
        if (subs.none { it.id == subtaskId }) return null

        val now = clock.nowMillis()
        val updatedSubs = subs.map { sub ->
            if (sub.id == subtaskId) sub.copy(isCompleted = !sub.isCompleted) else sub
        }
        val allSubsCompleted = updatedSubs.isNotEmpty() && updatedSubs.all { it.isCompleted }
        val newCompleted = allSubsCompleted
        val newCompletedAt = if (newCompleted) (current.completedAt ?: now) else null
        val newReminderFired = when {
            newCompleted -> true
            current.isCompleted && current.reminderAt != null && current.reminderAt > now -> false
            else -> current.reminderFired
        }

        todoDao.updateCompletionAndSubtasks(
            id = todoId,
            subtasksJson = TodoItemEntity.encodeSubtasks(updatedSubs),
            completed = newCompleted,
            completedAt = newCompletedAt,
            reminderFired = newReminderFired,
            updatedAt = now
        )

        if (newCompleted) {
            notificationHelper?.cancelTodoNotifications(todoId)
        }
        if (newCompleted != current.isCompleted || newReminderFired != current.reminderFired) {
            alarmRescheduler.rescheduleNext()
        }
        return SubtaskToggleOutcome(
            previousSnapshot = current,
            autoCompletedParent = newCompleted && !current.isCompleted
        )
    }

    /**
     * 精确恢复待办及子任务至变更前快照（用于误触完成后的「撤销」操作）。
     */
    suspend fun restoreSnapshot(snapshot: TodoItemEntity) {
        val now = clock.nowMillis()
        val shouldRearm = !snapshot.isCompleted && snapshot.reminderAt != null && snapshot.reminderAt > now
        todoDao.updateCompletionAndSubtasks(
            id = snapshot.id,
            subtasksJson = snapshot.subtasksJson,
            completed = snapshot.isCompleted,
            completedAt = snapshot.completedAt,
            reminderFired = if (shouldRearm) false else snapshot.reminderFired,
            updatedAt = now
        )
        alarmRescheduler.rescheduleNext()
    }

    suspend fun setPinned(todoId: Long, pinned: Boolean) {
        val now = clock.nowMillis()
        // 置顶时重置 sortOrder=0 并写入最新 pinnedAt，保证后置顶的永远跃升至置顶组首条；取消置顶亦重置 sortOrder=0 回归 S1 自然位
        todoDao.updatePinned(
            id = todoId,
            isPinned = pinned,
            pinnedAt = if (pinned) now else null,
            sortOrder = 0,
            updatedAt = now
        )
    }

    /**
     * 固化待办分组内拖拽后的新顺序（按 10, 20, 30... 依次写入 sort_order）。
     */
    suspend fun reorderTodosInGroup(orderedTodoIds: List<Long>) {
        if (orderedTodoIds.size <= 1) return
        val now = clock.nowMillis()
        orderedTodoIds.forEachIndexed { index, id ->
            todoDao.updateSortOrder(
                id = id,
                sortOrder = (index + 1) * 10,
                updatedAt = now
            )
        }
    }

    /**
     * 批量软删除多条待办并返回删除前的实体快照列表以支持一键撤销。
     */
    suspend fun deleteTodos(todoIds: List<Long>): List<TodoItemEntity> {
        if (todoIds.isEmpty()) return emptyList()
        val snapshots = todoIds.mapNotNull { todoDao.getById(it) }
        if (snapshots.isEmpty()) return emptyList()
        val now = clock.nowMillis()
        val validIds = snapshots.map { it.id }
        todoDao.softDeleteByIds(validIds, now)
        validIds.forEach { notificationHelper?.cancelTodoNotifications(it) }
        cleanupOrphanAudio()
        alarmRescheduler.rescheduleNext()
        return snapshots
    }

    /**
     * 批量恢复刚才软删除的多条待办（用于批量删除后 Snackbar 一键撤销）。
     */
    suspend fun restoreDeletedTodos(snapshots: List<TodoItemEntity>) {
        if (snapshots.isEmpty()) return
        val now = clock.nowMillis()
        todoDao.restoreDeletedByIds(snapshots.map { it.id }, now)
        alarmRescheduler.rescheduleNext()
    }

    /**
     * 持久化调整指定待办名下子任务顺序（供待办 Tab 原地拖拽排序调用）。
     */
    suspend fun reorderSubtasks(todoId: Long, fromIndex: Int, toIndex: Int) {
        val current = todoDao.getById(todoId) ?: return
        val subs = current.parseSubtasks()
        if (fromIndex == toIndex || fromIndex !in subs.indices || toIndex !in subs.indices) return
        val mutable = subs.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        todoDao.updateSubtasksJson(
            id = todoId,
            subtasksJson = TodoItemEntity.encodeSubtasks(mutable),
            updatedAt = clock.nowMillis()
        )
    }

    suspend fun deleteTodo(todoId: Long) {
        todoDao.softDelete(todoId, clock.nowMillis())
        notificationHelper?.cancelTodoNotifications(todoId)
        cleanupOrphanAudio()
        alarmRescheduler.rescheduleNext()
    }

    suspend fun cleanupOrphanAudio(): Int {
        val manager = audioFileManager ?: return 0
        val refs = (
            taskDao.getReferencedCustomAudioPaths() +
                todoDao.getReferencedCustomAudioPaths()
            ).toSet()
        return manager.cleanupOrphans(refs)
    }
}
