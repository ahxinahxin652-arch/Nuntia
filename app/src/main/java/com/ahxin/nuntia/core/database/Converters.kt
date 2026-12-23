package com.ahxin.nuntia.core.database

import androidx.room.TypeConverter

class NuntiaConverters {
    @TypeConverter
    fun fromRepeatMode(value: RepeatMode): String = value.name

    @TypeConverter
    fun toRepeatMode(value: String): RepeatMode =
        runCatching { RepeatMode.valueOf(value) }.getOrDefault(RepeatMode.FINITE)

    @TypeConverter
    fun fromAudioType(value: AudioType): String = value.name

    @TypeConverter
    fun toAudioType(value: String): AudioType =
        runCatching { AudioType.valueOf(value) }.getOrDefault(AudioType.BUILT_IN)

    @TypeConverter
    fun fromAudioChannel(value: AudioChannel): String = value.name

    @TypeConverter
    fun toAudioChannel(value: String): AudioChannel =
        runCatching { AudioChannel.valueOf(value) }.getOrDefault(AudioChannel.NOTIFICATION)

    @TypeConverter
    fun fromVibrationPattern(value: VibrationPattern): String = value.name

    @TypeConverter
    fun toVibrationPattern(value: String): VibrationPattern =
        runCatching { VibrationPattern.valueOf(value) }.getOrDefault(VibrationPattern.SHORT)

    @TypeConverter
    fun fromUiMode(value: ReminderUiMode): String = value.name

    @TypeConverter
    fun toUiMode(value: String): ReminderUiMode =
        runCatching { ReminderUiMode.valueOf(value) }.getOrDefault(ReminderUiMode.TRANSIENT_OVERLAY)

    @TypeConverter
    fun fromPopupDismissMode(value: PopupDismissMode): String = value.name

    @TypeConverter
    fun toPopupDismissMode(value: String): PopupDismissMode =
        runCatching { PopupDismissMode.valueOf(value) }.getOrDefault(PopupDismissMode.FIXED_DURATION)

    @TypeConverter
    fun fromLogResult(value: ReminderLogResult): String = value.name

    @TypeConverter
    fun toLogResult(value: String): ReminderLogResult =
        runCatching { ReminderLogResult.valueOf(value) }.getOrDefault(ReminderLogResult.AUTO_COMPLETED)

    @TypeConverter
    fun fromReminderSourceType(value: ReminderSourceType): String = value.name

    @TypeConverter
    fun toReminderSourceType(value: String): ReminderSourceType =
        runCatching { ReminderSourceType.valueOf(value) }.getOrDefault(ReminderSourceType.CRON_TASK)
}
