package com.ahxin.nuntia.core.database

import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class TodoCascadeCompletionTest {

    private class MutableFakeClock(var currentMillis: Long) : NuntiaClock {
        override fun nowMillis(): Long = currentMillis
        override fun currentZoneId(): ZoneId = ZoneId.of("Asia/Shanghai")
    }

    private class FakeAlarmRescheduler : AlarmRescheduler {
        var rescheduleCount = 0
        var lastTestTodoId: Long? = null

        override suspend fun rescheduleNext() {
            rescheduleCount++
        }

        override suspend fun rescheduleIfStaleOrUnregistered(graceMs: Long): Boolean = false

        override fun scheduleTestTrigger(taskId: Long, delayMs: Long): Boolean = true

        override fun scheduleTodoTestTrigger(todoId: Long, delayMs: Long): Boolean {
            lastTestTodoId = todoId
            return true
        }

        override fun isInexactFallbackActive(): Boolean = false
    }

    private class EmptyFakeCronTaskDao : CronTaskDao {
        override fun observeActiveTasks(): Flow<List<CronTaskEntity>> = MutableStateFlow(emptyList())
        override suspend fun getAllActiveTasks(): List<CronTaskEntity> = emptyList()
        override suspend fun getEnabledTasks(): List<CronTaskEntity> = emptyList()
        override suspend fun getById(id: Long): CronTaskEntity? = null
        override suspend fun getByUuid(uuid: String): CronTaskEntity? = null
        override suspend fun getReferencedCustomAudioPaths(): List<String> = emptyList()
        override suspend fun insert(task: CronTaskEntity): Long = 1L
        override suspend fun update(task: CronTaskEntity) = Unit
        override suspend fun setEnabled(id: Long, enabled: Boolean, nextTriggerAt: Long?, updatedAt: Long) = Unit
        override suspend fun updateScheduleState(id: Long, nextTriggerAt: Long?, skipNext: Boolean, updatedAt: Long) = Unit
        override suspend fun updateSnoozeState(id: Long, snoozedUntil: Long?, snoozeCount: Int, updatedAt: Long) = Unit
        override suspend fun softDelete(id: Long, updatedAt: Long) = Unit
    }

    private class InMemoryTodoDao : TodoDao {
        private var nextId = 1L
        private val map = linkedMapOf<Long, TodoItemEntity>()
        private val flow = MutableStateFlow<List<TodoItemEntity>>(emptyList())

        override fun observeActiveTodos(): Flow<List<TodoItemEntity>> = flow

        override suspend fun getAllActiveTodos(): List<TodoItemEntity> =
            map.values.filter { !it.isDeleted }

        override suspend fun getPendingReminderTodos(): List<TodoItemEntity> =
            map.values.filter { !it.isDeleted && !it.isCompleted && !it.reminderFired && it.reminderAt != null }
                .sortedBy { it.reminderAt }

        override suspend fun getById(id: Long): TodoItemEntity? =
            map[id]?.takeIf { !it.isDeleted }

        override suspend fun getByUuid(uuid: String): TodoItemEntity? =
            map.values.firstOrNull { it.uuid == uuid }

        override suspend fun getReferencedCustomAudioPaths(): List<String> =
            map.values.filter { !it.isDeleted && it.audioType == AudioType.CUSTOM_FILE }
                .mapNotNull { it.audioUri }

        override suspend fun insert(todo: TodoItemEntity): Long {
            val id = if (todo.id > 0L) todo.id else nextId++
            map[id] = todo.copy(id = id)
            syncFlow()
            return id
        }

        override suspend fun update(todo: TodoItemEntity) {
            map[todo.id] = todo
            syncFlow()
        }

        override suspend fun updateCompletionAndSubtasks(
            id: Long,
            subtasksJson: String,
            completed: Boolean,
            completedAt: Long?,
            reminderFired: Boolean,
            updatedAt: Long
        ) {
            val cur = map[id] ?: return
            map[id] = cur.copy(
                subtasksJson = subtasksJson,
                isCompleted = completed,
                completedAt = completedAt,
                reminderFired = reminderFired,
                updatedAt = updatedAt
            )
            syncFlow()
        }

        override suspend fun updateReminderFired(id: Long, fired: Boolean, updatedAt: Long) {
            val cur = map[id] ?: return
            map[id] = cur.copy(reminderFired = fired, updatedAt = updatedAt)
            syncFlow()
        }

        override suspend fun updatePinned(id: Long, isPinned: Boolean, pinnedAt: Long?, sortOrder: Int, updatedAt: Long) {
            val cur = map[id] ?: return
            map[id] = cur.copy(isPinned = isPinned, pinnedAt = pinnedAt, sortOrder = sortOrder, updatedAt = updatedAt)
            syncFlow()
        }

        override suspend fun updateSortOrder(id: Long, sortOrder: Int, updatedAt: Long) {
            val cur = map[id] ?: return
            map[id] = cur.copy(sortOrder = sortOrder, updatedAt = updatedAt)
            syncFlow()
        }

        override suspend fun updateSubtasksJson(id: Long, subtasksJson: String, updatedAt: Long) {
            val cur = map[id] ?: return
            map[id] = cur.copy(subtasksJson = subtasksJson, updatedAt = updatedAt)
            syncFlow()
        }

        override suspend fun softDelete(id: Long, updatedAt: Long) {
            val cur = map[id] ?: return
            map[id] = cur.copy(isDeleted = true, updatedAt = updatedAt)
            syncFlow()
        }

        override suspend fun softDeleteByIds(ids: List<Long>, updatedAt: Long) {
            ids.forEach { id ->
                val cur = map[id] ?: return@forEach
                map[id] = cur.copy(isDeleted = true, updatedAt = updatedAt)
            }
            syncFlow()
        }

        override suspend fun restoreDeletedByIds(ids: List<Long>, updatedAt: Long) {
            ids.forEach { id ->
                val cur = map[id] ?: return@forEach
                map[id] = cur.copy(isDeleted = false, updatedAt = updatedAt)
            }
            syncFlow()
        }

        private fun syncFlow() {
            flow.value = getAllActiveTodosSnapshot()
        }

        private fun getAllActiveTodosSnapshot(): List<TodoItemEntity> =
            map.values.filter { !it.isDeleted }
    }

    @Test
    fun `default Todo uses Strong Alarm and filters blank subtasks on constraint enforcement`() {
        val raw = TodoItemEntity(
            title = "  下午四点半高数期末考  ",
            subtasksJson = TodoItemEntity.encodeSubtasks(
                listOf(
                    TodoSubtask(id = "1", title = " 带学生证 "),
                    TodoSubtask(id = "2", title = "   "),
                    TodoSubtask(id = "3", title = "带黑色签字笔")
                )
            ),
            reminderAt = 1_766_500_000_000L
        ).enforceConstraints()

        assertEquals("下午四点半高数期末考", raw.title)
        assertEquals(RepeatMode.INFINITE, raw.repeatMode)
        assertEquals(ReminderUiMode.FULLSCREEN_FLASH, raw.uiMode)
        assertEquals(AudioChannel.ALARM, raw.audioChannel)
        assertTrue(raw.bypassDnd)
        assertEquals(listOf("带学生证", "带黑色签字笔"), raw.parseSubtasks().map { it.title })
        assertEquals(1_766_500_000_000L, raw.effectivePendingTriggerAt())
        assertNull(raw.copy(reminderFired = true).effectivePendingTriggerAt())
        assertNull(raw.copy(isCompleted = true).effectivePendingTriggerAt())
    }

    @Test
    fun `parent completion cascades all subtasks true and undo snapshot restores exact partial progress`() = runTest {
        val now = 1_766_400_000_000L
        val futureRemindAt = now + 3_600_000L
        val clock = MutableFakeClock(now)
        val todoDao = InMemoryTodoDao()
        val rescheduler = FakeAlarmRescheduler()
        val repo = TodoRepository(
            todoDao = todoDao,
            taskDao = EmptyFakeCronTaskDao(),
            clock = clock,
            alarmRescheduler = rescheduler
        )

        val savedId = repo.saveTodo(
            TodoItemEntity(
                title = "出门办理护照",
                reminderAt = futureRemindAt,
                subtasksJson = TodoItemEntity.encodeSubtasks(
                    listOf(
                        TodoSubtask(id = "s1", title = "身份证原件", isCompleted = true),
                        TodoSubtask(id = "s2", title = "户口本", isCompleted = false),
                        TodoSubtask(id = "s3", title = "回执单", isCompleted = false)
                    )
                )
            )
        ).getOrThrow()

        // One-click complete (same entry point used by Notification / Overlay / Strong Alarm / List checkbox)
        val snapshot = repo.completeTodoAndAllSubtasks(savedId)
        assertNotNull(snapshot)

        val completed = repo.getById(savedId)!!
        assertTrue(completed.isCompleted)
        assertTrue(completed.reminderFired)
        assertNull(completed.effectivePendingTriggerAt())
        assertTrue(completed.parseSubtasks().all { it.isCompleted })

        // Undo restores exact 1/3 subtask state and re-arms future reminder
        repo.restoreSnapshot(snapshot!!)
        val restored = repo.getById(savedId)!!
        assertFalse(restored.isCompleted)
        assertFalse(restored.reminderFired)
        assertEquals(futureRemindAt, restored.effectivePendingTriggerAt())
        assertEquals(listOf(true, false, false), restored.parseSubtasks().map { it.isCompleted })
    }

    @Test
    fun `checking all subtasks automatically archives parent Todo and unchecking reopens it`() = runTest {
        val now = 1_766_400_000_000L
        val futureRemindAt = now + 7_200_000L
        val clock = MutableFakeClock(now)
        val todoDao = InMemoryTodoDao()
        val rescheduler = FakeAlarmRescheduler()
        val repo = TodoRepository(
            todoDao = todoDao,
            taskDao = EmptyFakeCronTaskDao(),
            clock = clock,
            alarmRescheduler = rescheduler
        )

        val savedId = repo.saveTodo(
            TodoItemEntity(
                title = "接孩子放学并买菜",
                reminderAt = futureRemindAt,
                subtasksJson = TodoItemEntity.encodeSubtasks(
                    listOf(
                        TodoSubtask(id = "a", title = "带雨伞", isCompleted = false),
                        TodoSubtask(id = "b", title = "买牛奶和鸡蛋", isCompleted = false)
                    )
                )
            )
        ).getOrThrow()

        // 1/2 checked -> parent stays uncompleted, alarm remains active
        val firstOutcome = repo.toggleSubtask(savedId, "a")!!
        assertFalse(firstOutcome.autoCompletedParent)
        assertFalse(repo.getById(savedId)!!.isCompleted)
        assertEquals(futureRemindAt, repo.getById(savedId)!!.effectivePendingTriggerAt())

        // 2/2 checked -> auto-archives parent Todo into completed and disarms pending alarm
        val secondOutcome = repo.toggleSubtask(savedId, "b")!!
        assertTrue(secondOutcome.autoCompletedParent)
        val autoArchived = repo.getById(savedId)!!
        assertTrue(autoArchived.isCompleted)
        assertTrue(autoArchived.reminderFired)
        assertNull(autoArchived.effectivePendingTriggerAt())

        // Unchecking 1 subtask from completed Todo reopens parent and re-arms future alarm
        val reopenOutcome = repo.toggleSubtask(savedId, "b")!!
        assertFalse(reopenOutcome.autoCompletedParent)
        val reopened = repo.getById(savedId)!!
        assertFalse(reopened.isCompleted)
        assertFalse(reopened.reminderFired)
        assertEquals(futureRemindAt, reopened.effectivePendingTriggerAt())
        assertEquals(listOf(true, false), reopened.parseSubtasks().map { it.isCompleted })
    }

    @Test
    fun `setPinned and reorderSubtasks persist order and pin flag accurately`() = runTest {
        val clock = MutableFakeClock(1_766_400_000_000L)
        val todoDao = InMemoryTodoDao()
        val rescheduler = FakeAlarmRescheduler()
        val repo = TodoRepository(
            todoDao = todoDao,
            taskDao = EmptyFakeCronTaskDao(),
            clock = clock,
            alarmRescheduler = rescheduler
        )
        val subs = listOf(
            TodoSubtask(id = "a", title = "第一项", isCompleted = false),
            TodoSubtask(id = "b", title = "第二项", isCompleted = true),
            TodoSubtask(id = "c", title = "第三项", isCompleted = false)
        )
        val id = repo.saveTodo(
            TodoItemEntity(
                title = "出门清单",
                subtasksJson = TodoItemEntity.encodeSubtasks(subs),
                reminderAt = null
            )
        ).getOrThrow()

        repo.setPinned(id, true)
        assertTrue(todoDao.getById(id)!!.isPinned)

        repo.reorderSubtasks(id, fromIndex = 0, toIndex = 2)
        assertEquals(listOf("b", "c", "a"), todoDao.getById(id)!!.parseSubtasks().map { it.id })

        repo.setPinned(id, false)
        assertFalse(todoDao.getById(id)!!.isPinned)
        assertNull(todoDao.getById(id)!!.pinnedAt)
    }

    @Test
    fun `reorderTodosInGroup and batch delete with undo work cleanly`() = runTest {
        val clock = MutableFakeClock(1_766_400_000_000L)
        val todoDao = InMemoryTodoDao()
        val rescheduler = FakeAlarmRescheduler()
        val repo = TodoRepository(
            todoDao = todoDao,
            taskDao = EmptyFakeCronTaskDao(),
            clock = clock,
            alarmRescheduler = rescheduler
        )
        val id1 = repo.saveTodo(TodoItemEntity(title = "第一条", reminderAt = null)).getOrThrow()
        val id2 = repo.saveTodo(TodoItemEntity(title = "第二条", reminderAt = null)).getOrThrow()
        val id3 = repo.saveTodo(TodoItemEntity(title = "第三条", reminderAt = null)).getOrThrow()

        repo.reorderTodosInGroup(listOf(id3, id1, id2))
        assertEquals(10, todoDao.getById(id3)!!.sortOrder)
        assertEquals(20, todoDao.getById(id1)!!.sortOrder)
        assertEquals(30, todoDao.getById(id2)!!.sortOrder)

        val deleted = repo.deleteTodos(listOf(id1, id3))
        assertEquals(2, deleted.size)
        assertNull(todoDao.getById(id1))
        assertNull(todoDao.getById(id3))
        assertNotNull(todoDao.getById(id2))

        repo.restoreDeletedTodos(deleted)
        assertNotNull(todoDao.getById(id1))
        assertNotNull(todoDao.getById(id3))
    }
}
