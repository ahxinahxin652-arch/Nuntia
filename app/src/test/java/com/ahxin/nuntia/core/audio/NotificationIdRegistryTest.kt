package com.ahxin.nuntia.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationIdRegistryTest {

    @Test
    fun `allocates strictly fresh IDs and returns previous ID for cancellation on repeat triggers`() {
        val registry = NotificationIdRegistry(initialSeed = 10_000)

        val (prev1, id1) = registry.allocateNextForTask(taskId = 1L)
        assertNull(prev1)
        assertEquals(10_001, id1)

        val (prev2, id2) = registry.allocateNextForTask(taskId = 1L)
        assertEquals(id1, prev2)
        assertNotEquals(id1, id2)
        assertEquals(10_002, id2)

        // Independent task gets its own clean ID without cancelling task 1
        val (prevOther, idOther) = registry.allocateNextForTask(taskId = 2L)
        assertNull(prevOther)
        assertEquals(10_003, idOther)

        val (prev3, id3) = registry.allocateNextForTask(taskId = 1L)
        assertEquals(id2, prev3)
        assertEquals(10_004, id3)
    }

    @Test
    fun `time-based dynamic seed avoids ID collision across process restarts and generates deterministic task tags`() {
        val t1 = 1_766_000_000_000L
        val t2After44MinKill = t1 + 44L * 60L * 1_000L

        val seed1 = NotificationIdRegistry.defaultTimeBasedSeed(t1)
        val seed2 = NotificationIdRegistry.defaultTimeBasedSeed(t2After44MinKill)

        assertTrue(seed1 >= 20_000)
        assertTrue(seed2 >= 20_000)
        assertNotEquals(seed1, seed2)

        val preKillRegistry = NotificationIdRegistry(initialSeed = seed1)
        val (_, preKillNotifId) = preKillRegistry.allocateNextForTask(taskId = 1L)

        val postRestartRegistry = NotificationIdRegistry(initialSeed = seed2)
        val (_, postRestartNotifId) = postRestartRegistry.allocateNextForTask(taskId = 2L)

        // Restarted process allocating for Task 2 must NEVER collide with Task 1's unread notification ID
        assertNotEquals(preKillNotifId, postRestartNotifId)

        assertEquals("nuntia_task_1", NotificationIdRegistry.notificationTagForTask(1L))
        assertEquals("nuntia_task_2", NotificationIdRegistry.notificationTagForTask(2L))
    }

    @Test
    fun `isolates CronTask and TodoItem namespaces even when database row IDs are identical`() {
        val registry = NotificationIdRegistry(initialSeed = 30_000)

        val (prevTask, taskNotifId) = registry.allocateNext(
            com.ahxin.nuntia.core.database.ReminderSourceType.CRON_TASK,
            itemId = 1L
        )
        val (prevTodo, todoNotifId) = registry.allocateNext(
            com.ahxin.nuntia.core.database.ReminderSourceType.TODO_ITEM,
            itemId = 1L
        )

        assertNull(prevTask)
        assertNull(prevTodo)
        assertNotEquals(taskNotifId, todoNotifId)
        assertNotEquals(
            NotificationIdRegistry.notificationTag(com.ahxin.nuntia.core.database.ReminderSourceType.CRON_TASK, 1L),
            NotificationIdRegistry.notificationTag(com.ahxin.nuntia.core.database.ReminderSourceType.TODO_ITEM, 1L)
        )
        assertEquals(
            "nuntia_todo_1",
            NotificationIdRegistry.notificationTag(com.ahxin.nuntia.core.database.ReminderSourceType.TODO_ITEM, 1L)
        )
    }
}
