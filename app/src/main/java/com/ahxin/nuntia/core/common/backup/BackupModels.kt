package com.ahxin.nuntia.core.common.backup

import com.ahxin.nuntia.core.database.AudioChannel
import com.ahxin.nuntia.core.database.AudioType
import com.ahxin.nuntia.core.database.BuiltInSound
import com.ahxin.nuntia.core.database.CallConflictPolicy
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.DismissGestureType
import com.ahxin.nuntia.core.database.PopupDismissMode
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.RepeatMode
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.database.TodoSubtask
import com.ahxin.nuntia.core.database.VibrationPattern
import com.ahxin.nuntia.core.database.VolumeKeyAction
import com.ahxin.nuntia.core.datastore.UserPreferences
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.ThemeMode
import kotlinx.serialization.Serializable

@Serializable
data class NuntiaBackupPayload(
    val schemaVersion: Int = 2,
    val exportedAtMillis: Long,
    val tasks: List<CronTaskBackupDto>,
    val todos: List<TodoItemBackupDto> = emptyList(),
    val preferences: PreferencesBackupDto? = null
)

@Serializable
data class TodoSubtaskBackupDto(
    val id: String,
    val title: String,
    val isCompleted: Boolean = false
)

@Serializable
data class TodoItemBackupDto(
    val uuid: String,
    val title: String,
    val subtasks: List<TodoSubtaskBackupDto> = emptyList(),
    val reminderAt: Long? = null,
    val reminderFired: Boolean = false,
    val bypassDnd: Boolean = true,
    val repeatMode: String = RepeatMode.INFINITE.name,
    val repeatCount: Int = 2,
    val repeatIntervalMs: Long = 1_000L,
    val audioType: String = AudioType.BUILT_IN.name,
    val audioUri: String? = BuiltInSound.ALARM_BELL.key,
    val audioChannel: String = AudioChannel.ALARM.name,
    val volumeRatio: Float = 1.0f,
    val fadeInMs: Long = 0L,
    val vibrateEnabled: Boolean = true,
    val vibrationPattern: String = VibrationPattern.LONG.name,
    val uiMode: String = ReminderUiMode.FULLSCREEN_FLASH.name,
    val showSilentNotification: Boolean = true,
    val popupDismissMode: String = PopupDismissMode.FIXED_DURATION.name,
    val popupDurationMs: Long = 3_000L,
    val autoStopTimeoutMs: Long = 300_000L,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val isPinned: Boolean = false,
    val pinnedAt: Long? = null,
    val sortOrder: Int = 0
)

@Serializable
data class CronTaskBackupDto(
    val uuid: String,
    val title: String,
    val content: String = "",
    val cronExpr: String,
    val isEnabled: Boolean = true,
    val bypassDnd: Boolean = false,
    val repeatMode: String = RepeatMode.FINITE.name,
    val repeatCount: Int = 1,
    val repeatIntervalMs: Long = 1_000L,
    val audioType: String = AudioType.BUILT_IN.name,
    val audioUri: String? = null,
    val audioChannel: String = AudioChannel.NOTIFICATION.name,
    val volumeRatio: Float = 1.0f,
    val fadeInMs: Long = 0L,
    val vibrateEnabled: Boolean = true,
    val vibrationPattern: String = VibrationPattern.SHORT.name,
    val uiMode: String = ReminderUiMode.TRANSIENT_OVERLAY.name,
    val showSilentNotification: Boolean = true,
    val popupDismissMode: String = PopupDismissMode.FIXED_DURATION.name,
    val popupDurationMs: Long = 3_000L,
    val autoStopTimeoutMs: Long = 300_000L,
    val snoozeDurationMs: Long = 300_000L,
    val maxSnoozeCount: Int = 3,
    val sortOrder: Int = 0
)

@Serializable
data class PreferencesBackupDto(
    val themeMode: String = ThemeMode.SYSTEM.name,
    val dynamicColor: Boolean = false,
    val animationLevel: String = AnimationLevel.STANDARD.name,
    val keepAliveServiceEnabled: Boolean = true,
    val dndEnabled: Boolean = true,
    val dndStartMinute: Int = 23 * 60 + 30,
    val dndEndMinute: Int = 8 * 60 + 30,
    val dismissGestureType: String = DismissGestureType.SWIPE_RIGHT.name,
    val reduceFlashMotion: Boolean = false,
    val volumeKeyAction: String = VolumeKeyAction.MUTE_ONLY.name,
    val callConflictPolicy: String = CallConflictPolicy.VIBRATE_ONLY.name,
    val allowFullscreenWhenUnlocked: Boolean = false
)

fun CronTaskEntity.toBackupDto(): CronTaskBackupDto = CronTaskBackupDto(
    uuid = uuid,
    title = title,
    content = content,
    cronExpr = cronExpr,
    isEnabled = isEnabled,
    bypassDnd = bypassDnd,
    repeatMode = repeatMode.name,
    repeatCount = repeatCount,
    repeatIntervalMs = repeatIntervalMs,
    audioType = audioType.name,
    audioUri = audioUri,
    audioChannel = audioChannel.name,
    volumeRatio = volumeRatio,
    fadeInMs = fadeInMs,
    vibrateEnabled = vibrateEnabled,
    vibrationPattern = vibrationPattern.name,
    uiMode = uiMode.name,
    showSilentNotification = showSilentNotification,
    popupDismissMode = popupDismissMode.name,
    popupDurationMs = popupDurationMs,
    autoStopTimeoutMs = autoStopTimeoutMs,
    snoozeDurationMs = snoozeDurationMs,
    maxSnoozeCount = maxSnoozeCount,
    sortOrder = sortOrder
)

fun CronTaskBackupDto.toEntity(existingId: Long = 0L, nowMillis: Long): CronTaskEntity = CronTaskEntity(
    id = existingId,
    uuid = uuid,
    title = title,
    content = content,
    cronExpr = cronExpr,
    isEnabled = isEnabled,
    bypassDnd = bypassDnd,
    useAlarmClock = true,
    repeatMode = runCatching { RepeatMode.valueOf(repeatMode) }.getOrDefault(RepeatMode.FINITE),
    repeatCount = repeatCount,
    repeatIntervalMs = repeatIntervalMs,
    audioType = runCatching { AudioType.valueOf(audioType) }.getOrDefault(AudioType.BUILT_IN),
    audioUri = audioUri,
    audioChannel = runCatching { AudioChannel.valueOf(audioChannel) }.getOrDefault(AudioChannel.NOTIFICATION),
    volumeRatio = volumeRatio,
    fadeInMs = fadeInMs,
    vibrateEnabled = vibrateEnabled,
    vibrationPattern = runCatching { VibrationPattern.valueOf(vibrationPattern) }.getOrDefault(VibrationPattern.SHORT),
    uiMode = runCatching { ReminderUiMode.valueOf(uiMode) }.getOrDefault(ReminderUiMode.TRANSIENT_OVERLAY),
    showSilentNotification = showSilentNotification,
    popupDismissMode = runCatching { PopupDismissMode.valueOf(popupDismissMode) }.getOrDefault(PopupDismissMode.FIXED_DURATION),
    popupDurationMs = popupDurationMs,
    autoStopTimeoutMs = autoStopTimeoutMs,
    snoozeDurationMs = snoozeDurationMs,
    maxSnoozeCount = maxSnoozeCount,
    sortOrder = sortOrder,
    createdAt = nowMillis,
    updatedAt = nowMillis,
    isDeleted = false
).enforceConstraints()

fun UserPreferences.toBackupDto(): PreferencesBackupDto = PreferencesBackupDto(
    themeMode = themeMode.name,
    dynamicColor = dynamicColor,
    animationLevel = animationLevel.name,
    keepAliveServiceEnabled = keepAliveServiceEnabled,
    dndEnabled = dndEnabled,
    dndStartMinute = dndStartMinute,
    dndEndMinute = dndEndMinute,
    dismissGestureType = dismissGestureType.name,
    reduceFlashMotion = reduceFlashMotion,
    volumeKeyAction = volumeKeyAction.name,
    callConflictPolicy = callConflictPolicy.name,
    allowFullscreenWhenUnlocked = allowFullscreenWhenUnlocked
)

fun TodoItemEntity.toBackupDto(): TodoItemBackupDto = TodoItemBackupDto(
    uuid = uuid,
    title = title,
    subtasks = parseSubtasks().map { TodoSubtaskBackupDto(id = it.id, title = it.title, isCompleted = it.isCompleted) },
    reminderAt = reminderAt,
    reminderFired = reminderFired,
    bypassDnd = bypassDnd,
    repeatMode = repeatMode.name,
    repeatCount = repeatCount,
    repeatIntervalMs = repeatIntervalMs,
    audioType = audioType.name,
    audioUri = audioUri,
    audioChannel = audioChannel.name,
    volumeRatio = volumeRatio,
    fadeInMs = fadeInMs,
    vibrateEnabled = vibrateEnabled,
    vibrationPattern = vibrationPattern.name,
    uiMode = uiMode.name,
    showSilentNotification = showSilentNotification,
    popupDismissMode = popupDismissMode.name,
    popupDurationMs = popupDurationMs,
    autoStopTimeoutMs = autoStopTimeoutMs,
    isCompleted = isCompleted,
    completedAt = completedAt,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
    sortOrder = sortOrder
)

fun TodoItemBackupDto.toEntity(existingId: Long = 0L, nowMillis: Long): TodoItemEntity = TodoItemEntity(
    id = existingId,
    uuid = uuid,
    title = title,
    subtasksJson = TodoItemEntity.encodeSubtasks(
        subtasks.map { TodoSubtask(id = it.id, title = it.title, isCompleted = it.isCompleted) }
    ),
    reminderAt = reminderAt,
    reminderFired = reminderFired || (reminderAt != null && reminderAt < nowMillis && isCompleted),
    bypassDnd = bypassDnd,
    repeatMode = runCatching { RepeatMode.valueOf(repeatMode) }.getOrDefault(RepeatMode.INFINITE),
    repeatCount = repeatCount,
    repeatIntervalMs = repeatIntervalMs,
    audioType = runCatching { AudioType.valueOf(audioType) }.getOrDefault(AudioType.BUILT_IN),
    audioUri = audioUri,
    audioChannel = runCatching { AudioChannel.valueOf(audioChannel) }.getOrDefault(AudioChannel.ALARM),
    volumeRatio = volumeRatio,
    fadeInMs = fadeInMs,
    vibrateEnabled = vibrateEnabled,
    vibrationPattern = runCatching { VibrationPattern.valueOf(vibrationPattern) }.getOrDefault(VibrationPattern.LONG),
    uiMode = runCatching { ReminderUiMode.valueOf(uiMode) }.getOrDefault(ReminderUiMode.FULLSCREEN_FLASH),
    showSilentNotification = showSilentNotification,
    popupDismissMode = runCatching { PopupDismissMode.valueOf(popupDismissMode) }.getOrDefault(PopupDismissMode.FIXED_DURATION),
    popupDurationMs = popupDurationMs,
    autoStopTimeoutMs = autoStopTimeoutMs,
    isCompleted = isCompleted,
    completedAt = completedAt,
    isPinned = isPinned,
    pinnedAt = pinnedAt,
    sortOrder = sortOrder,
    createdAt = nowMillis,
    updatedAt = nowMillis,
    isDeleted = false
).enforceConstraints()

fun PreferencesBackupDto.toUserPreferences(): UserPreferences = UserPreferences(
    privacyAccepted = true,
    themeMode = runCatching { ThemeMode.valueOf(themeMode) }.getOrDefault(ThemeMode.SYSTEM),
    dynamicColor = dynamicColor,
    animationLevel = runCatching { AnimationLevel.valueOf(animationLevel) }.getOrDefault(AnimationLevel.STANDARD),
    keepAliveServiceEnabled = keepAliveServiceEnabled,
    dndEnabled = dndEnabled,
    dndStartMinute = dndStartMinute.coerceIn(0, 23 * 60 + 59),
    dndEndMinute = dndEndMinute.coerceIn(0, 23 * 60 + 59),
    dismissGestureType = runCatching { DismissGestureType.valueOf(dismissGestureType) }.getOrDefault(DismissGestureType.SWIPE_RIGHT),
    reduceFlashMotion = reduceFlashMotion,
    volumeKeyAction = runCatching { VolumeKeyAction.valueOf(volumeKeyAction) }.getOrDefault(VolumeKeyAction.MUTE_ONLY),
    callConflictPolicy = runCatching { CallConflictPolicy.valueOf(callConflictPolicy) }.getOrDefault(CallConflictPolicy.VIBRATE_ONLY),
    allowFullscreenWhenUnlocked = allowFullscreenWhenUnlocked
)
