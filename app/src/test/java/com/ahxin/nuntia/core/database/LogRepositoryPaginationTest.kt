package com.ahxin.nuntia.core.database

import com.ahxin.nuntia.core.common.NuntiaClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class LogRepositoryPaginationTest {

    private class FakeClock(private val now: Long) : NuntiaClock {
        override fun nowMillis(): Long = now
        override fun currentZoneId(): ZoneId = ZoneId.of("Asia/Shanghai")
    }

    private class FakeReminderLogDao(private val rows: List<ReminderLogEntity>) : ReminderLogDao {
        override fun observeRecentLogs(limit: Int): Flow<List<ReminderLogEntity>> = flowOf(rows.take(limit))
        override fun observeLogsSince(sinceMillis: Long): Flow<List<ReminderLogEntity>> =
            flowOf(rows.filter { it.triggeredAt >= sinceMillis })

        override suspend fun getLogsSince(sinceMillis: Long): List<ReminderLogEntity> =
            rows.filter { it.triggeredAt >= sinceMillis }
                .sortedWith(compareByDescending<ReminderLogEntity> { it.triggeredAt }.thenByDescending { it.id })

        override suspend fun getLogsSincePaged(sinceMillis: Long, limit: Int, offset: Int): List<ReminderLogEntity> =
            getLogsSince(sinceMillis).drop(offset).take(limit)

        override suspend fun getLogsSinceByResultPaged(
            sinceMillis: Long,
            result: ReminderLogResult,
            limit: Int,
            offset: Int
        ): List<ReminderLogEntity> =
            getLogsSince(sinceMillis).filter { it.result == result }.drop(offset).take(limit)

        override suspend fun insert(log: ReminderLogEntity): Long = log.id
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun pruneExceedingCount(maxRows: Int) = Unit
        override suspend fun deleteAll() = Unit
    }

    @Test
    fun `seven day logs paginate in batches of 50 and filter older records`() = runTest {
        val now = 1_764_200_000_000L
        val eightDaysAgo = now - 8L * 24L * 60L * 60L * 1000L

        val recentLogs = (1..120).map { idx ->
            ReminderLogEntity(
                id = idx.toLong(),
                taskId = 1L,
                taskTitleSnapshot = "任务 $idx",
                scheduledAt = now - idx * 60_000L,
                triggeredAt = now - idx * 60_000L + 20L,
                result = if (idx % 10 == 0) ReminderLogResult.MISSED else ReminderLogResult.AUTO_COMPLETED
            )
        }
        val expiredLog = ReminderLogEntity(
            id = 999L,
            taskId = 1L,
            taskTitleSnapshot = "8天前老日志",
            scheduledAt = eightDaysAgo,
            triggeredAt = eightDaysAgo + 10L,
            result = ReminderLogResult.AUTO_COMPLETED
        )

        val repo = LogRepository(FakeReminderLogDao(recentLogs + expiredLog), FakeClock(now))

        val (page1, hasMore1) = repo.getSevenDayLogsPage(filter = null, offset = 0, pageSize = 50)
        assertEquals(50, page1.size)
        assertTrue(hasMore1)

        val (page2, hasMore2) = repo.getSevenDayLogsPage(filter = null, offset = 50, pageSize = 50)
        assertEquals(50, page2.size)
        assertTrue(hasMore2)

        val (page3, hasMore3) = repo.getSevenDayLogsPage(filter = null, offset = 100, pageSize = 50)
        assertEquals(20, page3.size)
        assertFalse(hasMore3)

        val (missedPage, hasMoreMissed) = repo.getSevenDayLogsPage(
            filter = ReminderLogResult.MISSED,
            offset = 0,
            pageSize = 50
        )
        assertEquals(12, missedPage.size)
        assertFalse(hasMoreMissed)
    }
}
