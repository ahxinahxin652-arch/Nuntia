package com.ahxin.nuntia.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * 定时提醒任务数据库实体表（`cron_tasks`）。
 *
 * @description 持久化 5 位 Cron 表达式、音频/震动策略、三态界面路由、Snooze 稍后提醒与免打扰穿透配置，并预留 uuid/软删除等未来多端同步字段。
 * @author Ahxin
 * @date 2026-11-24
 */
@Entity(
    tableName = "cron_tasks",
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["is_enabled", "is_deleted"])
    ]
)
data class CronTaskEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "uuid")
    val uuid: String = UUID.randomUUID().toString(),

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "content")
    val content: String = "",

    @ColumnInfo(name = "cron_expr")
    val cronExpr: String,

    @ColumnInfo(name = "is_enabled")
    val isEnabled: Boolean = true,

    @ColumnInfo(name = "skip_next")
    val skipNext: Boolean = false,

    @ColumnInfo(name = "bypass_dnd")
    val bypassDnd: Boolean = false,

    @ColumnInfo(name = "use_alarm_clock")
    val useAlarmClock: Boolean = false,

    @ColumnInfo(name = "repeat_mode")
    val repeatMode: RepeatMode = RepeatMode.FINITE,

    @ColumnInfo(name = "repeat_count")
    val repeatCount: Int = 1,

    @ColumnInfo(name = "repeat_interval_ms")
    val repeatIntervalMs: Long = 1_000L,

    @ColumnInfo(name = "audio_type")
    val audioType: AudioType = AudioType.BUILT_IN,

    @ColumnInfo(name = "audio_uri")
    val audioUri: String? = BuiltInSound.WATER_DROP.key,

    @ColumnInfo(name = "audio_channel")
    val audioChannel: AudioChannel = AudioChannel.NOTIFICATION,

    @ColumnInfo(name = "volume_ratio")
    val volumeRatio: Float = 1.0f,

    @ColumnInfo(name = "fade_in_ms")
    val fadeInMs: Long = 0L,

    @ColumnInfo(name = "vibrate_enabled")
    val vibrateEnabled: Boolean = true,

    @ColumnInfo(name = "vibration_pattern")
    val vibrationPattern: VibrationPattern = VibrationPattern.SHORT,

    @ColumnInfo(name = "ui_mode")
    val uiMode: ReminderUiMode = ReminderUiMode.TRANSIENT_OVERLAY,

    @ColumnInfo(name = "show_silent_notification")
    val showSilentNotification: Boolean = true,

    @ColumnInfo(name = "popup_dismiss_mode")
    val popupDismissMode: PopupDismissMode = PopupDismissMode.FIXED_DURATION,

    @ColumnInfo(name = "popup_duration_ms")
    val popupDurationMs: Long = 3_000L,

    @ColumnInfo(name = "auto_stop_timeout_ms")
    val autoStopTimeoutMs: Long = 300_000L,

    @ColumnInfo(name = "snooze_duration_ms")
    val snoozeDurationMs: Long = 300_000L,

    @ColumnInfo(name = "max_snooze_count")
    val maxSnoozeCount: Int = 3,

    @ColumnInfo(name = "snoozed_until")
    val snoozedUntil: Long? = null,

    @ColumnInfo(name = "snooze_count")
    val snoozeCount: Int = 0,

    @ColumnInfo(name = "next_trigger_at")
    val nextTriggerAt: Long? = null,

    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "is_deleted")
    val isDeleted: Boolean = false
) {
    /**
     * Enforces PRD repeat_mode x ui_mode invariants and sane bounds before persistence.
     */
    fun enforceConstraints(): CronTaskEntity {
        val validUiMode = when (repeatMode) {
            RepeatMode.INFINITE -> ReminderUiMode.FULLSCREEN_FLASH
            RepeatMode.FINITE -> if (uiMode == ReminderUiMode.FULLSCREEN_FLASH) {
                ReminderUiMode.TRANSIENT_OVERLAY
            } else {
                uiMode
            }
        }
        val enforcedAlarmClock = if (validUiMode == ReminderUiMode.FULLSCREEN_FLASH) true else useAlarmClock
        return copy(
            uiMode = validUiMode,
            useAlarmClock = enforcedAlarmClock,
            repeatCount = repeatCount.coerceIn(1, 10),
            repeatIntervalMs = repeatIntervalMs.coerceIn(300L, 10_000L),
            volumeRatio = volumeRatio.coerceIn(0.2f, 1.0f),
            fadeInMs = fadeInMs.coerceIn(0L, 5_000L),
            popupDurationMs = popupDurationMs.coerceIn(1_000L, 5_000L),
            autoStopTimeoutMs = autoStopTimeoutMs.coerceIn(60_000L, 600_000L),
            snoozeDurationMs = snoozeDurationMs.coerceIn(60_000L, 3_600_000L),
            maxSnoozeCount = maxSnoozeCount.coerceIn(0, 10)
        )
    }

    fun effectiveNextTriggerAt(): Long? {
        if (!isEnabled || isDeleted) return null
        return listOfNotNull(nextTriggerAt, snoozedUntil).minOrNull()
    }
}
