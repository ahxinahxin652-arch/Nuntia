package com.ahxin.nuntia.core.common

import com.ahxin.nuntia.core.common.backup.BackupManager
import com.ahxin.nuntia.core.common.backup.toEntity
import com.ahxin.nuntia.core.common.backup.toUserPreferences
import com.ahxin.nuntia.core.database.AudioChannel
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.DismissGestureType
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.RepeatMode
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
                uiMode = ReminderUiMode.FULLSCREEN_FLASH,
                useAlarmClock = true
            )
        )
        val prefs = UserPreferences(
            privacyAccepted = true,
            themeMode = ThemeMode.DARK,
            dynamicColor = true,
            animationLevel = AnimationLevel.FAST,
            keepAliveServiceEnabled = false,
            preferAlarmClockScheduling = false,
            dndEnabled = true,
            dndStartMinute = 22 * 60 + 45,
            dndEndMinute = 7 * 60 + 15,
            dismissGestureType = DismissGestureType.LONG_PRESS,
            reduceFlashMotion = true
        )

        val json = backupManager.exportToJson(tasks, prefs, nowMillis = 123456789L)
        val decoded = backupManager.decodeFromJson(json).getOrThrow()

        assertEquals(1, decoded.schemaVersion)
        assertEquals(2, decoded.tasks.size)
        assertEquals("uuid-eye-care", decoded.tasks[0].uuid)
        assertEquals("0 8 * * *", decoded.tasks[1].cronExpr)

        val restoredTask = decoded.tasks[1].toEntity(nowMillis = 999L)
        assertTrue(restoredTask.bypassDnd)
        assertTrue(restoredTask.useAlarmClock)
        assertEquals(ReminderUiMode.FULLSCREEN_FLASH, restoredTask.uiMode)

        val restoredPrefs = decoded.preferences!!.toUserPreferences()
        assertEquals(ThemeMode.DARK, restoredPrefs.themeMode)
        assertTrue(restoredPrefs.dynamicColor)
        assertEquals(AnimationLevel.FAST, restoredPrefs.animationLevel)
        assertFalse(restoredPrefs.keepAliveServiceEnabled)
        assertFalse(restoredPrefs.preferAlarmClockScheduling)
        assertEquals(22 * 60 + 45, restoredPrefs.dndStartMinute)
        assertEquals(7 * 60 + 15, restoredPrefs.dndEndMinute)
        assertEquals(DismissGestureType.LONG_PRESS, restoredPrefs.dismissGestureType)
    }
}
