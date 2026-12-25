package com.ahxin.nuntia.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * 待办事项内置子任务模型（Checklist Item）。
 *
 * @description 支持单条待办携带多条有序核对子任务；当所有子任务均被勾选或用户在提醒通知/轻弹窗/强闹钟点击「已完成」时，支持父子级联完成。
 * @author Ahxin
 * @date 2026-12-22
 */
@Serializable
data class TodoSubtask(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val isCompleted: Boolean = false
)

/**
 * 待办事项数据库实体表（`todo_items`）。
 *
 * @description 面向单次重要事件与日常核对清单设计：支持无提醒纯清单与准点单次提醒（默认采用强闹钟模式 C），复用全局 4 槽 setAlarmClock 调度引擎与三态音频/界面触达配置，并通过 reminder_fired 区分「待触发」与「已触发未完成的逾期态」。
 * @author Ahxin
 * @date 2026-12-22
 */
@Entity(
    tableName = "todo_items",
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["is_completed", "is_deleted"])
    ]
)
data class TodoItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "uuid")
    val uuid: String = UUID.randomUUID().toString(),

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "subtasks_json")
    val subtasksJson: String = "[]",

    @ColumnInfo(name = "reminder_at")
    val reminderAt: Long? = null,

    @ColumnInfo(name = "reminder_fired")
    val reminderFired: Boolean = false,

    @ColumnInfo(name = "bypass_dnd")
    val bypassDnd: Boolean = true,

    @ColumnInfo(name = "repeat_mode")
    val repeatMode: RepeatMode = RepeatMode.INFINITE,

    @ColumnInfo(name = "repeat_count")
    val repeatCount: Int = 2,

    @ColumnInfo(name = "repeat_interval_ms")
    val repeatIntervalMs: Long = 1_000L,

    @ColumnInfo(name = "audio_type")
    val audioType: AudioType = AudioType.BUILT_IN,

    @ColumnInfo(name = "audio_uri")
    val audioUri: String? = BuiltInSound.ALARM_BELL.key,

    @ColumnInfo(name = "audio_channel")
    val audioChannel: AudioChannel = AudioChannel.ALARM,

    @ColumnInfo(name = "volume_ratio")
    val volumeRatio: Float = 1.0f,

    @ColumnInfo(name = "fade_in_ms")
    val fadeInMs: Long = 0L,

    @ColumnInfo(name = "vibrate_enabled")
    val vibrateEnabled: Boolean = true,

    @ColumnInfo(name = "vibration_pattern")
    val vibrationPattern: VibrationPattern = VibrationPattern.LONG,

    @ColumnInfo(name = "ui_mode")
    val uiMode: ReminderUiMode = ReminderUiMode.FULLSCREEN_FLASH,

    @ColumnInfo(name = "show_silent_notification")
    val showSilentNotification: Boolean = true,

    @ColumnInfo(name = "popup_dismiss_mode")
    val popupDismissMode: PopupDismissMode = PopupDismissMode.FIXED_DURATION,

    @ColumnInfo(name = "popup_duration_ms")
    val popupDurationMs: Long = 3_000L,

    @ColumnInfo(name = "auto_stop_timeout_ms")
    val autoStopTimeoutMs: Long = 300_000L,

    @ColumnInfo(name = "is_completed")
    val isCompleted: Boolean = false,

    @ColumnInfo(name = "completed_at")
    val completedAt: Long? = null,

    @ColumnInfo(name = "is_pinned", defaultValue = "0")
    val isPinned: Boolean = false,

    @ColumnInfo(name = "pinned_at")
    val pinnedAt: Long? = null,

    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false
) {
    fun parseSubtasks(): List<TodoSubtask> = Companion.decodeSubtasks(subtasksJson)

    fun enforceConstraints(): TodoItemEntity {
        val validUiMode = when (repeatMode) {
            RepeatMode.INFINITE -> ReminderUiMode.FULLSCREEN_FLASH
            RepeatMode.FINITE -> if (uiMode == ReminderUiMode.FULLSCREEN_FLASH) {
                ReminderUiMode.TRANSIENT_OVERLAY
            } else {
                uiMode
            }
        }
        val cleanedSubtasks = parseSubtasks()
            .map { it.copy(title = it.title.trim()) }
            .filter { it.title.isNotBlank() }
        return copy(
            title = title.trim(),
            subtasksJson = encodeSubtasks(cleanedSubtasks),
            uiMode = validUiMode,
            repeatCount = repeatCount.coerceIn(1, 10),
            repeatIntervalMs = repeatIntervalMs.coerceIn(300L, 10_000L),
            volumeRatio = volumeRatio.coerceIn(0.2f, 1.0f),
            fadeInMs = fadeInMs.coerceIn(0L, 5_000L),
            popupDurationMs = popupDurationMs.coerceIn(1_000L, 5_000L),
            autoStopTimeoutMs = autoStopTimeoutMs.coerceIn(60_000L, 600_000L)
        )
    }

    /**
     * 返回尚未触发且未完成的有效待调度时间戳；已完成、已删除或已触发过的单次待办不再参与闹钟槽位预埋。
     */
    fun effectivePendingTriggerAt(): Long? {
        if (isCompleted || isDeleted || reminderFired) return null
        return reminderAt
    }

    /**
     * 生成用于通知横幅/轻弹窗展示的紧凑子任务摘要文本。
     */
    fun buildSubtaskSummaryText(): String {
        val subs = parseSubtasks()
        if (subs.isEmpty()) return ""
        val preview = subs.joinToString(" · ") { it.title }
        return "子任务 (${subs.count { it.isCompleted }}/${subs.size})：$preview"
    }

    /**
     * 映射为 AudioVibrationEngine 可直接复用的音频参数载体实体，实现零重复音频播报代码。
     */
    fun toAudioCarrierTask(): CronTaskEntity = CronTaskEntity(
        id = id,
        uuid = uuid,
        title = title,
        content = buildSubtaskSummaryText(),
        cronExpr = "0 9 * * *",
        bypassDnd = bypassDnd,
        repeatMode = repeatMode,
        repeatCount = repeatCount,
        repeatIntervalMs = repeatIntervalMs,
        audioType = audioType,
        audioUri = audioUri,
        audioChannel = audioChannel,
        volumeRatio = volumeRatio,
        fadeInMs = fadeInMs,
        vibrateEnabled = vibrateEnabled,
        vibrationPattern = vibrationPattern,
        uiMode = uiMode,
        showSilentNotification = showSilentNotification,
        popupDismissMode = popupDismissMode,
        popupDurationMs = popupDurationMs,
        autoStopTimeoutMs = autoStopTimeoutMs,
        snoozeDurationMs = 300_000L,
        maxSnoozeCount = 0
    )

    companion object {
        private val subtaskJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun encodeSubtasks(subtasks: List<TodoSubtask>): String =
            runCatching { subtaskJson.encodeToString(subtasks) }.getOrDefault("[]")

        fun decodeSubtasks(raw: String?): List<TodoSubtask> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching { subtaskJson.decodeFromString<List<TodoSubtask>>(raw) }.getOrDefault(emptyList())
        }
    }
}
