package com.ahxin.nuntia.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderLogDao {

    @Query("SELECT * FROM reminder_logs ORDER BY triggered_at DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 500): Flow<List<ReminderLogEntity>>

    @Query("SELECT * FROM reminder_logs WHERE triggered_at >= :sinceMillis ORDER BY triggered_at DESC")
    fun observeLogsSince(sinceMillis: Long): Flow<List<ReminderLogEntity>>

    @Query("SELECT * FROM reminder_logs WHERE triggered_at >= :sinceMillis ORDER BY triggered_at DESC, id DESC")
    suspend fun getLogsSince(sinceMillis: Long): List<ReminderLogEntity>

    @Query(
        "SELECT * FROM reminder_logs WHERE triggered_at >= :sinceMillis ORDER BY triggered_at DESC, id DESC LIMIT :limit OFFSET :offset"
    )
    suspend fun getLogsSincePaged(
        sinceMillis: Long,
        limit: Int,
        offset: Int
    ): List<ReminderLogEntity>

    @Query(
        "SELECT * FROM reminder_logs WHERE triggered_at >= :sinceMillis AND result = :result ORDER BY triggered_at DESC, id DESC LIMIT :limit OFFSET :offset"
    )
    suspend fun getLogsSinceByResultPaged(
        sinceMillis: Long,
        result: ReminderLogResult,
        limit: Int,
        offset: Int
    ): List<ReminderLogEntity>

    @Insert
    suspend fun insert(log: ReminderLogEntity): Long

    @Query("DELETE FROM reminder_logs WHERE triggered_at < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)

    @Query(
        "DELETE FROM reminder_logs WHERE id NOT IN (SELECT id FROM reminder_logs ORDER BY triggered_at DESC LIMIT :maxRows)"
    )
    suspend fun pruneExceedingCount(maxRows: Int = 5000)

    @Query("DELETE FROM reminder_logs")
    suspend fun deleteAll()
}
