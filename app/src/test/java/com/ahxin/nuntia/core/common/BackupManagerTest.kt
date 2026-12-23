package com.ahxin.nuntia.core.common

import com.ahxin.nuntia.core.common.backup.BackupManager
import com.ahxin.nuntia.core.common.backup.toEntity
import com.ahxin.nuntia.core.common.backup.toUserPreferences
import com.ahxin.nuntia.core.database.AudioChannel
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.DismissGestureType
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.RepeatMode
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.database.TodoSubtask
import com.ahxin.nuntia.core.datastore.UserPreferences
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManagerTest {

    private val backupManager = BackupManager()

    @Test
    fun `round-trips 5-field tasks and custom DND + theme + keepAlive preferences via JSON`() {
        val tasks = listOf(
            CronTaskEntity(
                id = 1L,
                uuid = "uuid-eye-care",
                title = "20-20-20 护眼",
                content = "看远处",
                cronExpr = "*/20 9-22 * * *",
                repeatMode = RepeatMode.FINITE,
                repeatCount = 2,
                audioChannel = AudioChannel.NOTIFICATION,
                uiMode = ReminderUiMode.TRANSIENT_OVERLAY
            ),
            CronTaskEntity(
                id = 2L,
                uuid = "uuid-med",
                title = "早起服药",
                cronExpr = "0 8 * * *",
                bypassDnd = true,
                repeatMode = RepeatMode.INFINITE,
                audioChannel = AudioChannel.ALARM,
                uiMode = ReminderUiMode.FULLSCREEN_FLASH
            )
        )
        val prefs = UserPreferences(
            privacyAccepted = true,
            themeMode = ThemeMode.DARK,
            dynamicColor = true,
            animationLevel = AnimationLevel.FAST,
            keepAliveServiceEnabled = false,
            dndEnabled = true,
            dndStartMinute = 22 * 60 + 45,
            dndEndMinute = 7 * 60 + 15,
            dismissGestureType = DismissGestureType.LONG_PRESS,
            reduceFlashMotion = true
        )

        val todos = listOf(
            TodoItemEntity(
                id = 10L,
                uuid = "uuid-todo-exam",
                title = "下午期末考试",
                subtasksJson = TodoItemEntity.encodeSubtasks(
                    listOf(
                        TodoSubtask(id = "sub-1", title = "带准考证", isCompleted = true),
                        TodoSubtask(id = "sub-2", title = "带 2B 铅笔", isCompleted = false)
                    )
                ),
                reminderAt = 1_766_500_000_000L
            )
        )

        val json = backupManager.exportToJson(tasks, prefs, todos = todos, nowMillis = 123456789L)
        val decoded = backupManager.decodeFromJson(json).getOrThrow()

        assertEquals(2, decoded.schemaVersion)
        assertEquals(2, decoded.tasks.size)
        assertEquals(1, decoded.todos.size)
        assertEquals("uuid-eye-care", decoded.tasks[0].uuid)
        assertEquals("0 8 * * *", decoded.tasks[1].cronExpr)
        assertEquals("uuid-todo-exam", decoded.todos[0].uuid)
        assertEquals(2, decoded.todos[0].subtasks.size)

        val restoredTodo = decoded.todos[0].toEntity(nowMillis = 999L)
        assertEquals(ReminderUiMode.FULLSCREEN_FLASH, restoredTodo.uiMode)
        assertEquals(2, restoredTodo.parseSubtasks().size)
        assertTrue(restoredTodo.parseSubtasks()[0].isCompleted)
        assertFalse(restoredTodo.parseSubtasks()[1].isCompleted)

        val restoredTask = decoded.tasks[1].toEntity(nowMillis = 999L)
        assertTrue(restoredTask.bypassDnd)
        assertTrue(restoredTask.useAlarmClock)
        assertEquals(ReminderUiMode.FULLSCREEN_FLASH, restoredTask.uiMode)

        val restoredPrefs = decoded.preferences!!.toUserPreferences()
        assertEquals(ThemeMode.DARK, restoredPrefs.themeMode)
        assertTrue(restoredPrefs.dynamicColor)
        assertEquals(AnimationLevel.FAST, restoredPrefs.animationLevel)
        assertFalse(restoredPrefs.keepAliveServiceEnabled)
        assertEquals(22 * 60 + 45, restoredPrefs.dndStartMinute)
        assertEquals(7 * 60 + 15, restoredPrefs.dndEndMinute)
        assertEquals(DismissGestureType.LONG_PRESS, restoredPrefs.dismissGestureType)
    }

    @Test
    fun `imports legacy backup json containing deprecated alarm clock toggle fields safely`() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "exportedAtMillis": 123456789,
              "tasks": [
                {
                  "uuid": "uuid-legacy-1",
                  "title": "旧版喝水",
                  "cronExpr": "0 9-21 * * *",
                  "useAlarmClock": false
                }
              ],
              "preferences": {
                "themeMode": "DARK",
                "keepAliveServiceEnabled": true,
                "preferAlarmClockScheduling": false
              }
            }
        """.trimIndent()

        val decoded = backupManager.decodeFromJson(legacyJson).getOrThrow()
        assertEquals(1, decoded.tasks.size)
        val restoredTask = decoded.tasks.first().toEntity(nowMillis = 999L)
        assertTrue(restoredTask.useAlarmClock)
        val restoredPrefs = decoded.preferences!!.toUserPreferences()
        assertEquals(ThemeMode.DARK, restoredPrefs.themeMode)
        assertTrue(restoredPrefs.keepAliveServiceEnabled)
    }
}
