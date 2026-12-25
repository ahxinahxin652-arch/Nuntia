package com.ahxin.nuntia.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * 待办事项数据访问接口（`todo_items`）。
 *
 * @description 提供待办列表实时订阅、待调度单次提醒查询、父子级联完成状态更新、触发消费标记及自定义音频引用检索。
 * @author Ahxin
 * @date 2026-12-22
 */
@Dao
interface TodoDao {

    @Query("SELECT * FROM todo_items WHERE is_deleted = 0 ORDER BY is_completed ASC, sort_order ASC, created_at DESC")
    fun observeActiveTodos(): Flow<List<TodoItemEntity>>

    @Query("SELECT * FROM todo_items WHERE is_deleted = 0 ORDER BY is_completed ASC, sort_order ASC, created_at DESC")
    suspend fun getAllActiveTodos(): List<TodoItemEntity>

    @Query(
        "SELECT * FROM todo_items WHERE is_deleted = 0 AND is_completed = 0 AND reminder_fired = 0 AND reminder_at IS NOT NULL"
    )
    suspend fun getPendingReminderTodos(): List<TodoItemEntity>

    @Query("SELECT * FROM todo_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TodoItemEntity?

    @Query("SELECT * FROM todo_items WHERE uuid = :uuid LIMIT 1")
    suspend fun getByUuid(uuid: String): TodoItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(todo: TodoItemEntity): Long

    @Update
    suspend fun update(todo: TodoItemEntity)

    @Query(
        "UPDATE todo_items SET reminder_fired = :fired, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateReminderFired(id: Long, fired: Boolean, updatedAt: Long)

    @Query(
        "UPDATE todo_items SET subtasks_json = :subtasksJson, is_completed = :completed, completed_at = :completedAt, reminder_fired = :reminderFired, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateCompletionAndSubtasks(
        id: Long,
        subtasksJson: String,
        completed: Boolean,
        completedAt: Long?,
        reminderFired: Boolean,
        updatedAt: Long
    )

    @Query(
        "UPDATE todo_items SET is_pinned = :isPinned, pinned_at = :pinnedAt, sort_order = :sortOrder, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updatePinned(id: Long, isPinned: Boolean, pinnedAt: Long?, sortOrder: Int, updatedAt: Long)

    @Query(
        "UPDATE todo_items SET sort_order = :sortOrder, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateSortOrder(id: Long, sortOrder: Int, updatedAt: Long)

    @Transaction
    suspend fun updateSortOrdersInTransaction(orderedIds: List<Long>, updatedAt: Long) {
        orderedIds.forEachIndexed { index, id ->
            updateSortOrder(id = id, sortOrder = (index + 1) * 10, updatedAt = updatedAt)
        }
    }

    @Query(
        "UPDATE todo_items SET subtasks_json = :subtasksJson, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateSubtasksJson(id: Long, subtasksJson: String, updatedAt: Long)

    @Query(
        "UPDATE todo_items SET is_deleted = 1, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun softDelete(id: Long, updatedAt: Long)

    @Query(
        "UPDATE todo_items SET is_deleted = 1, updated_at = :updatedAt WHERE id IN (:ids)"
    )
    suspend fun softDeleteByIds(ids: List<Long>, updatedAt: Long)

    @Query(
        "UPDATE todo_items SET is_deleted = 0, updated_at = :updatedAt WHERE id IN (:ids)"
    )
    suspend fun restoreDeletedByIds(ids: List<Long>, updatedAt: Long)

    @Query(
        "SELECT DISTINCT audio_uri FROM todo_items WHERE is_deleted = 0 AND audio_type = 'CUSTOM_FILE' AND audio_uri IS NOT NULL"
    )
    suspend fun getReferencedCustomAudioPaths(): List<String>
}
