package com.ahxin.nuntia.feature.todo.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahxin.nuntia.core.audio.AudioVibrationEngine
import com.ahxin.nuntia.core.common.AudioFileManager
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.database.AudioChannel
import com.ahxin.nuntia.core.database.AudioType
import com.ahxin.nuntia.core.database.BuiltInSound
import com.ahxin.nuntia.core.database.PopupDismissMode
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.RepeatMode
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.database.TodoRepository
import com.ahxin.nuntia.core.database.TodoSubtask
import com.ahxin.nuntia.core.database.VibrationPattern
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import com.ahxin.nuntia.feature.cron.editor.ReminderStylePreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID

/**
 * 待办编辑页快捷时间预设项。
 */
enum class QuickTodoTimePreset {
    ONE_HOUR_LATER,
    TODAY_SLOT,
    TOMORROW_MORNING,
    TOMORROW_AFTERNOON
}

/**
 * 待办事项新建与编辑页 UI 状态模型。
 *
 * @description 对齐定时任务编辑页视觉与配置架构，默认启用单次准点提醒与「强闹钟（模式 C + 闹钟通道 + 穿透免打扰）」，并支持多条有序子任务增删勾选及完整声音与细节调优。
 * @author Ahxin
 * @date 2026-12-22
 */
data class TodoEditorUiState(
    val todoId: Long = 0L,
    val uuid: String? = null,
    val title: String = "",
    val subtasks: List<TodoSubtask> = emptyList(),
    val hasReminder: Boolean = true,
    val reminderAtMillis: Long = 0L,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    // 默认采用强闹钟提醒配置（针对重要单次事件场景）
    val repeatMode: RepeatMode = RepeatMode.INFINITE,
    val repeatCount: Int = 2,
    val repeatIntervalMs: Long = 1_000L,
    val uiMode: ReminderUiMode = ReminderUiMode.FULLSCREEN_FLASH,
    val showSilentNotification: Boolean = true,
    val popupDismissMode: PopupDismissMode = PopupDismissMode.FIXED_DURATION,
    val popupDurationMs: Long = 3_000L,
    val autoStopTimeoutMs: Long = 300_000L,
    val audioType: AudioType = AudioType.BUILT_IN,
    val audioUri: String? = BuiltInSound.ALARM_BELL.key,
    val audioChannel: AudioChannel = AudioChannel.ALARM,
    val volumeRatio: Float = 1.0f,
    val fadeInMs: Long = 0L,
    val vibrateEnabled: Boolean = true,
    val vibrationPattern: VibrationPattern = VibrationPattern.LONG,
    val bypassDnd: Boolean = true,
    val newlyAddedSubtaskId: String? = null,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
) {
    val canSave: Boolean
        get() = title.isNotBlank() && !isSaving

    val reminderStyle: ReminderStylePreset
        get() = when {
            repeatMode == RepeatMode.INFINITE || uiMode == ReminderUiMode.FULLSCREEN_FLASH ->
                ReminderStylePreset.STRONG_ALARM
            uiMode == ReminderUiMode.TRANSIENT_OVERLAY ->
                ReminderStylePreset.TRANSIENT_POPUP
            else ->
                ReminderStylePreset.LIGHT_BANNER
        }
}

/**
 * 待办事项新建与编辑页 ViewModel。
 *
 * @description 管理标题与有序子任务编辑、单次提醒日期时间选择与快捷预设、三档提醒方式（默认强闹钟）切换、内置/本地 SAF 音频试听导入，以及保存重排或 5 秒测试提醒。
 * @author Ahxin
 * @date 2026-12-22
 */
class TodoEditorViewModel(
    private val todoRepository: TodoRepository,
    private val audioFileManager: AudioFileManager,
    private val audioEngine: AudioVibrationEngine,
    private val alarmRescheduler: AlarmRescheduler,
    private val clock: NuntiaClock
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        TodoEditorUiState(reminderAtMillis = computeDefaultNextHourMillis())
    )
    val uiState: StateFlow<TodoEditorUiState> = _uiState.asStateFlow()

    private var loadedTodoId: Long = -1L

    fun loadTodo(todoId: Long) {
        if (loadedTodoId == todoId) return
        loadedTodoId = todoId
        if (todoId <= 0L) {
            _uiState.update {
                it.copy(reminderAtMillis = computeDefaultNextHourMillis())
            }
            return
        }
        viewModelScope.launch {
            val todo = todoRepository.getById(todoId) ?: return@launch
            _uiState.update {
                it.copy(
                    todoId = todo.id,
                    uuid = todo.uuid,
                    title = todo.title,
                    subtasks = todo.parseSubtasks(),
                    hasReminder = todo.reminderAt != null,
                    reminderAtMillis = todo.reminderAt ?: computeDefaultNextHourMillis(),
                    isCompleted = todo.isCompleted,
                    completedAt = todo.completedAt,
                    repeatMode = todo.repeatMode,
                    repeatCount = todo.repeatCount,
                    repeatIntervalMs = todo.repeatIntervalMs,
                    uiMode = todo.uiMode,
                    showSilentNotification = todo.showSilentNotification,
                    popupDismissMode = todo.popupDismissMode,
                    popupDurationMs = todo.popupDurationMs,
                    autoStopTimeoutMs = todo.autoStopTimeoutMs,
                    audioType = todo.audioType,
                    audioUri = todo.audioUri,
                    audioChannel = todo.audioChannel,
                    volumeRatio = todo.volumeRatio,
                    fadeInMs = todo.fadeInMs,
                    vibrateEnabled = todo.vibrateEnabled,
                    vibrationPattern = todo.vibrationPattern,
                    bypassDnd = todo.bypassDnd
                )
            }
        }
    }

    fun nowMillis(): Long = clock.nowMillis()

    fun currentZoneId() = clock.currentZoneId()

    fun updateTitle(value: String) {
        _uiState.update { it.copy(title = value.take(60), errorMessage = null) }
    }

    fun addSubtask() {
        val newSub = TodoSubtask(
            id = UUID.randomUUID().toString(),
            title = "",
            isCompleted = false
        )
        _uiState.update {
            it.copy(
                subtasks = it.subtasks + newSub,
                newlyAddedSubtaskId = newSub.id
            )
        }
    }

    fun consumeNewlyAddedSubtaskFocus() {
        _uiState.update { it.copy(newlyAddedSubtaskId = null) }
    }

    fun updateSubtaskTitle(subtaskId: String, text: String) {
        val sanitized = text.replace("\n", " ").take(80)
        _uiState.update { current ->
            current.copy(
                subtasks = current.subtasks.map { sub ->
                    if (sub.id == subtaskId) sub.copy(title = sanitized) else sub
                }
            )
        }
    }

    fun toggleSubtaskCompleted(subtaskId: String) {
        _uiState.update { current ->
            current.copy(
                subtasks = current.subtasks.map { sub ->
                    if (sub.id == subtaskId) sub.copy(isCompleted = !sub.isCompleted) else sub
                }
            )
        }
    }

    fun removeSubtask(subtaskId: String) {
        _uiState.update { current ->
            current.copy(
                subtasks = current.subtasks.filterNot { it.id == subtaskId }
            )
        }
    }

    fun setHasReminder(enabled: Boolean) {
        _uiState.update { current ->
            val targetMillis = if (enabled && current.reminderAtMillis <= clock.nowMillis()) {
                computeDefaultNextHourMillis()
            } else {
                current.reminderAtMillis
            }
            current.copy(hasReminder = enabled, reminderAtMillis = targetMillis)
        }
    }

    fun applyQuickTimePreset(preset: QuickTodoTimePreset) {
        val zone = clock.currentZoneId()
        val nowZdt = Instant.ofEpochMilli(clock.nowMillis()).atZone(zone)
        val targetZdt: ZonedDateTime = when (preset) {
            QuickTodoTimePreset.ONE_HOUR_LATER ->
                nowZdt.plusHours(1).withSecond(0).withNano(0)
            QuickTodoTimePreset.TODAY_SLOT -> {
                val afternoon = nowZdt.withHour(15).withMinute(0).withSecond(0).withNano(0)
                val evening = nowZdt.withHour(20).withMinute(0).withSecond(0).withNano(0)
                val lateNight = nowZdt.withHour(22).withMinute(0).withSecond(0).withNano(0)
                when {
                    nowZdt.plusMinutes(15).isBefore(afternoon) -> afternoon
                    nowZdt.plusMinutes(15).isBefore(evening) -> evening
                    nowZdt.plusMinutes(10).isBefore(lateNight) -> lateNight
                    else -> nowZdt.plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0)
                }
            }
            QuickTodoTimePreset.TOMORROW_MORNING ->
                nowZdt.plusDays(1).withHour(8).withMinute(0).withSecond(0).withNano(0)
            QuickTodoTimePreset.TOMORROW_AFTERNOON ->
                nowZdt.plusDays(1).withHour(14).withMinute(0).withSecond(0).withNano(0)
        }
        _uiState.update {
            it.copy(
                hasReminder = true,
                reminderAtMillis = targetZdt.toInstant().toEpochMilli()
            )
        }
    }

    fun todaySlotLabel(): String {
        val nowZdt = Instant.ofEpochMilli(clock.nowMillis()).atZone(clock.currentZoneId())
        val afternoon = nowZdt.withHour(15).withMinute(0).withSecond(0).withNano(0)
        val evening = nowZdt.withHour(20).withMinute(0).withSecond(0).withNano(0)
        val lateNight = nowZdt.withHour(22).withMinute(0).withSecond(0).withNano(0)
        return when {
            nowZdt.plusMinutes(15).isBefore(afternoon) -> "今天 15:00"
            nowZdt.plusMinutes(15).isBefore(evening) -> "今晚 20:00"
            nowZdt.plusMinutes(10).isBefore(lateNight) -> "今晚 22:00"
            else -> "明早 09:00"
        }
    }

    /**
     * 处理 Material 3 DatePicker 返回的 UTC 零点毫秒值，结合当前已选时分安全合成目标时间戳。
     */
    fun updateDateFromUtcPicker(selectedUtcDateMillis: Long) {
        val zone = clock.currentZoneId()
        val pickedDate: LocalDate = Instant.ofEpochMilli(selectedUtcDateMillis)
            .atZone(ZoneOffset.UTC)
            .toLocalDate()
        val existingLocalTime = Instant.ofEpochMilli(_uiState.value.reminderAtMillis)
            .atZone(zone)
            .toLocalTime()
            .withSecond(0)
            .withNano(0)
        val mergedMillis = ZonedDateTime.of(pickedDate, existingLocalTime, zone)
            .toInstant()
            .toEpochMilli()
        _uiState.update { it.copy(hasReminder = true, reminderAtMillis = mergedMillis) }
    }

    fun updateTimeOfDay(hour: Int, minute: Int) {
        val zone = clock.currentZoneId()
        val existingDate = Instant.ofEpochMilli(_uiState.value.reminderAtMillis)
            .atZone(zone)
            .toLocalDate()
        val mergedMillis = ZonedDateTime.of(
            existingDate,
            LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59)),
            zone
        ).toInstant().toEpochMilli()
        _uiState.update { it.copy(hasReminder = true, reminderAtMillis = mergedMillis) }
    }

    fun selectReminderStyle(preset: ReminderStylePreset) {
        _uiState.update { current ->
            val wasStrong = current.reminderStyle == ReminderStylePreset.STRONG_ALARM
            when (preset) {
                ReminderStylePreset.LIGHT_BANNER -> current.copy(
                    repeatMode = RepeatMode.FINITE,
                    uiMode = ReminderUiMode.NONE,
                    repeatCount = if (wasStrong) 1 else current.repeatCount.coerceAtLeast(1),
                    audioChannel = if (wasStrong && current.audioChannel == AudioChannel.ALARM) {
                        AudioChannel.NOTIFICATION
                    } else {
                        current.audioChannel
                    },
                    audioUri = if (wasStrong && current.audioType == AudioType.BUILT_IN && current.audioUri == BuiltInSound.ALARM_BELL.key) {
                        BuiltInSound.WATER_DROP.key
                    } else {
                        current.audioUri
                    },
                    vibrationPattern = if (wasStrong && current.vibrationPattern != VibrationPattern.SHORT) {
                        VibrationPattern.SHORT
                    } else {
                        current.vibrationPattern
                    }
                )
                ReminderStylePreset.TRANSIENT_POPUP -> current.copy(
                    repeatMode = RepeatMode.FINITE,
                    uiMode = ReminderUiMode.TRANSIENT_OVERLAY,
                    repeatCount = if (wasStrong) 2 else current.repeatCount.coerceAtLeast(1),
                    audioChannel = if (wasStrong && current.audioChannel == AudioChannel.ALARM) {
                        AudioChannel.NOTIFICATION
                    } else {
                        current.audioChannel
                    },
                    audioUri = if (wasStrong && current.audioType == AudioType.BUILT_IN && current.audioUri == BuiltInSound.ALARM_BELL.key) {
                        BuiltInSound.WATER_DROP.key
                    } else {
                        current.audioUri
                    },
                    vibrationPattern = if (wasStrong && current.vibrationPattern != VibrationPattern.SHORT) {
                        VibrationPattern.SHORT
                    } else {
                        current.vibrationPattern
                    }
                )
                ReminderStylePreset.STRONG_ALARM -> current.copy(
                    repeatMode = RepeatMode.INFINITE,
                    uiMode = ReminderUiMode.FULLSCREEN_FLASH,
                    audioChannel = AudioChannel.ALARM,
                    audioType = if (current.audioType == AudioType.NONE) AudioType.BUILT_IN else current.audioType,
                    audioUri = if (current.audioType == AudioType.NONE || (current.audioType == AudioType.BUILT_IN && current.audioUri == BuiltInSound.WATER_DROP.key)) {
                        BuiltInSound.ALARM_BELL.key
                    } else {
                        current.audioUri
                    },
                    vibrateEnabled = true,
                    vibrationPattern = if (!wasStrong) VibrationPattern.LONG else current.vibrationPattern
                )
            }
        }
    }

    fun setRepeatCount(count: Int) {
        _uiState.update { it.copy(repeatCount = count.coerceIn(1, 10)) }
    }

    fun setRepeatIntervalMs(ms: Long) {
        _uiState.update { it.copy(repeatIntervalMs = ms) }
    }

    fun setPopupDismissMode(mode: PopupDismissMode) {
        _uiState.update { it.copy(popupDismissMode = mode) }
    }

    fun setPopupDurationMs(ms: Long) {
        _uiState.update { it.copy(popupDurationMs = ms.coerceIn(1_000L, 5_000L)) }
    }

    fun setAutoStopTimeoutMs(ms: Long) {
        _uiState.update { it.copy(autoStopTimeoutMs = ms) }
    }

    fun setBuiltInSound(sound: BuiltInSound) {
        _uiState.update { it.copy(audioType = AudioType.BUILT_IN, audioUri = sound.key) }
        audioEngine.previewSound(AudioType.BUILT_IN, sound.key, _uiState.value.audioChannel, _uiState.value.volumeRatio)
    }

    fun setSilentAudio() {
        audioEngine.stopAll()
        _uiState.update { it.copy(audioType = AudioType.NONE, audioUri = null) }
    }

    fun importCustomAudio(uri: Uri, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            audioFileManager.importFromSafUri(uri)
                .onSuccess { relativeName ->
                    _uiState.update { it.copy(audioType = AudioType.CUSTOM_FILE, audioUri = relativeName) }
                    audioEngine.previewSound(AudioType.CUSTOM_FILE, relativeName, _uiState.value.audioChannel, _uiState.value.volumeRatio)
                    onMessage("已导入本地音频")
                }
                .onFailure { err ->
                    onMessage(err.message ?: "音频导入失败")
                }
        }
    }

    fun setAudioChannel(channel: AudioChannel) {
        _uiState.update { it.copy(audioChannel = channel) }
    }

    fun setVibrateEnabled(enabled: Boolean) {
        _uiState.update { it.copy(vibrateEnabled = enabled) }
    }

    fun setVibrationPattern(pattern: VibrationPattern) {
        _uiState.update { it.copy(vibrationPattern = pattern) }
    }

    fun setBypassDnd(bypass: Boolean) {
        _uiState.update { it.copy(bypassDnd = bypass) }
    }

    fun setShowSilentNotification(show: Boolean) {
        _uiState.update { it.copy(showSilentNotification = show) }
    }

    fun save(onSaved: (Long) -> Unit) {
        val s = _uiState.value
        if (!s.canSave) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            val entity = buildEntity(s)
            todoRepository.saveTodo(entity)
                .onSuccess { savedId ->
                    _uiState.update { it.copy(todoId = savedId, isSaving = false) }
                    onSaved(savedId)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isSaving = false, errorMessage = err.message) }
                }
        }
    }

    fun saveAndTestFiveSeconds(onResult: (String) -> Unit) {
        save { savedId ->
            val exact = alarmRescheduler.scheduleTodoTestTrigger(savedId, delayMs = 5_000L)
            onResult(
                if (exact) "已保存并排程 5 秒后测试提醒"
                else "已保存并排程 5 秒后测试（未开精确闹钟可能略有延迟）"
            )
        }
    }

    private fun buildEntity(s: TodoEditorUiState): TodoItemEntity {
        val cleanedSubtasks = s.subtasks
            .map { it.copy(title = it.title.trim()) }
            .filter { it.title.isNotBlank() }

        val reopenedByNewSubtasks = s.isCompleted &&
            cleanedSubtasks.isNotEmpty() &&
            cleanedSubtasks.any { !it.isCompleted }

        return TodoItemEntity(
            id = s.todoId,
            uuid = s.uuid ?: UUID.randomUUID().toString(),
            title = s.title.trim(),
            subtasksJson = TodoItemEntity.encodeSubtasks(cleanedSubtasks),
            reminderAt = if (s.hasReminder) s.reminderAtMillis else null,
            bypassDnd = s.bypassDnd,
            repeatMode = s.repeatMode,
            repeatCount = s.repeatCount,
            repeatIntervalMs = s.repeatIntervalMs,
            audioType = s.audioType,
            audioUri = s.audioUri,
            audioChannel = s.audioChannel,
            volumeRatio = s.volumeRatio,
            fadeInMs = s.fadeInMs,
            vibrateEnabled = s.vibrateEnabled,
            vibrationPattern = s.vibrationPattern,
            uiMode = s.uiMode,
            showSilentNotification = s.showSilentNotification,
            popupDismissMode = s.popupDismissMode,
            popupDurationMs = s.popupDurationMs,
            autoStopTimeoutMs = s.autoStopTimeoutMs,
            isCompleted = if (reopenedByNewSubtasks) false else s.isCompleted,
            completedAt = if (reopenedByNewSubtasks) null else s.completedAt
        )
    }

    private fun computeDefaultNextHourMillis(): Long {
        val zone = clock.currentZoneId()
        val nowZdt = Instant.ofEpochMilli(clock.nowMillis()).atZone(zone)
        val rounded = nowZdt.plusHours(1)
            .withMinute(if (nowZdt.minute < 30) 0 else 30)
            .withSecond(0)
            .withNano(0)
        return rounded.toInstant().toEpochMilli()
    }

    override fun onCleared() {
        audioEngine.stopAll()
        super.onCleared()
    }
}
