package com.ahxin.nuntia.core.database

enum class ReminderSourceType {
    CRON_TASK,
    TODO_ITEM
}

enum class RepeatMode {
    FINITE,
    INFINITE
}

enum class AudioType {
    NONE,
    BUILT_IN,
    CUSTOM_FILE
}

enum class AudioChannel {
    ALARM,
    NOTIFICATION,
    MEDIA
}

enum class VibrationPattern {
    SHORT,
    LONG,
    RHYTHM
}

enum class ReminderUiMode {
    NONE,
    TRANSIENT_OVERLAY,
    FULLSCREEN_FLASH
}

enum class PopupDismissMode {
    FIXED_DURATION,
    FOLLOW_AUDIO
}

enum class ReminderLogResult {
    AUTO_COMPLETED,
    USER_DISMISSED,
    SNOOZED,
    TIMEOUT,
    SKIPPED,
    DEGRADED,
    MISSED,
    FAILED
}

enum class DismissGestureType {
    SWIPE_RIGHT,
    LONG_PRESS
}

enum class VolumeKeyAction {
    MUTE_ONLY,
    SNOOZE
}

enum class CallConflictPolicy {
    VIBRATE_ONLY,
    SKIP
}

enum class BuiltInSound(
    val key: String,
    val displayName: String,
    val isShortSound: Boolean,
    val clipDurationMs: Long
) {
    WATER_DROP("water_drop", "清澈水滴", true, 280L),
    WOODEN_FISH("wooden_fish", "清脆木鱼", true, 220L),
    WIND_CHIME("wind_chime", "柔和风铃", true, 750L),
    SOFT_DING("soft_ding", "轻柔叮咚", true, 650L),
    ALARM_BELL("alarm_bell", "强穿透闹铃", false, 1_400L);

    companion object {
        fun fromKey(key: String?): BuiltInSound =
            entries.firstOrNull { it.key == key } ?: WATER_DROP
    }
}
