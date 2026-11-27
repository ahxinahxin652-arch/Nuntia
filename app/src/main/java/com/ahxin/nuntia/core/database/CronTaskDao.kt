package com.ahxin.nuntia.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CronTaskDao {

    @Query("SELECT * FROM cron_tasks WHERE is_deleted = 0 ORDER BY sort_order ASC, created_at DESC")
    fun observeActiveTasks(): Flow<List<CronTaskEntity>>

    @Query("SELECT * FROM cron_tasks WHERE is_deleted = 0 ORDER BY sort_order ASC, created_at DESC")
    suspend fun getAllActiveTasks(): List<CronTaskEntity>

    @Query("SELECT * FROM cron_tasks WHERE is_deleted = 0 AND is_enabled = 1")
    suspend fun getEnabledTasks(): List<CronTaskEntity>

    @Query("SELECT * FROM cron_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CronTaskEntity?

    @Query("SELECT * FROM cron_tasks WHERE uuid = :uuid LIMIT 1")
    suspend fun getByUuid(uuid: String): CronTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: CronTaskEntity): Long

    @Update
    suspend fun update(task: CronTaskEntity)

    @Query(
        "UPDATE cron_tasks SET next_trigger_at = :nextTriggerAt, skip_next = :skipNext, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateScheduleState(id: Long, nextTriggerAt: Long?, skipNext: Boolean, updatedAt: Long)

    @Query(
        "UPDATE cron_tasks SET snoozed_until = :snoozedUntil, snooze_count = :snoozeCount, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateSnoozeState(id: Long, snoozedUntil: Long?, snoozeCount: Int, updatedAt: Long)

    @Query(
        "UPDATE cron_tasks SET is_enabled = :enabled, next_trigger_at = :nextTriggerAt, snoozed_until = NULL, snooze_count = 0, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun setEnabled(id: Long, enabled: Boolean, nextTriggerAt: Long?, updatedAt: Long)

    @Query(
        "UPDATE cron_tasks SET is_deleted = 1, is_enabled = 0, next_trigger_at = NULL, snoozed_until = NULL, snooze_count = 0, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun softDelete(id: Long, updatedAt: Long)

    @Query("SELECT DISTINCT audio_uri FROM cron_tasks WHERE is_deleted = 0 AND audio_type = 'CUSTOM_FILE' AND audio_uri IS NOT NULL")
    suspend fun getReferencedCustomAudioPaths(): List<String>
}
