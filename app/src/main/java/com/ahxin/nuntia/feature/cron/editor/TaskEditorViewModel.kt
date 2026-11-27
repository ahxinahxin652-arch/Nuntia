package com.ahxin.nuntia.feature.cron.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahxin.nuntia.core.audio.AudioVibrationEngine
import com.ahxin.nuntia.core.common.AudioFileManager
import com.ahxin.nuntia.core.cron.CronDescriber
import com.ahxin.nuntia.core.cron.CronParser
import com.ahxin.nuntia.core.cron.CronPresetTemplate
import com.ahxin.nuntia.core.cron.CronValidationResult
import com.ahxin.nuntia.core.cron.CronValidator
import com.ahxin.nuntia.core.database.AudioChannel
import com.ahxin.nuntia.core.database.AudioType
import com.ahxin.nuntia.core.database.BuiltInSound
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.PopupDismissMode
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.RepeatMode
import com.ahxin.nuntia.core.database.TaskRepository
import com.ahxin.nuntia.core.database.VibrationPattern
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 任务新建与编辑页 UI 状态模型。
 *
 * @description 聚合任务文案、5 位 Cron 校验结果与未来 5 次预览、音频/震动/界面形态合法联动及保存状态。
 * @author Ahxin
 * @date 2026-11-24
 */
data class TaskEditorUiState(
    val taskId: Long = 0L,
    val uuid: String? = null,
    val title: String = "",
    val content: String = "",
    val cronExpr: String = "*/20 9-22 * * *",
    val isVisualMode: Boolean = false,
    val validation: CronValidationResult = CronValidationResult.SyntaxError(""),
    val previewStrings: List<String> = emptyList(),
    val repeatMode: RepeatMode = RepeatMode.FINITE,
    val repeatCount: Int = 2,
    val repeatIntervalMs: Long = 1_000L,
    val uiMode: ReminderUiMode = ReminderUiMode.TRANSIENT_OVERLAY,
    val showSilentNotification: Boolean = true,
    val popupDismissMode: PopupDismissMode = PopupDismissMode.FIXED_DURATION,
    val popupDurationMs: Long = 3_000L,
    val autoStopTimeoutMs: Long = 300_000L,
    val snoozeDurationMs: Long = 300_000L,
    val maxSnoozeCount: Int = 3,
    val audioType: AudioType = AudioType.BUILT_IN,
    val audioUri: String? = BuiltInSound.WATER_DROP.key,
    val audioChannel: AudioChannel = AudioChannel.NOTIFICATION,
    val volumeRatio: Float = 1.0f,
    val fadeInMs: Long = 0L,
    val vibrateEnabled: Boolean = true,
    val vibrationPattern: VibrationPattern = VibrationPattern.SHORT,
    val bypassDnd: Boolean = false,
    val useAlarmClock: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
) {
    val canSave: Boolean
        get() = title.isNotBlank() && validation is CronValidationResult.Valid && !isSaving
}

/**
 * 任务新建与编辑页 ViewModel。
 *
 * @description 负责加载已有任务（自动将历史 6 位表达式平滑规整为 5 位）、实时校验 5 位 Cron、试听与导入音频、强制约束重复模式与界面形态组合，以及保存后触发闹钟重算或 5 秒测试。
 * @author Ahxin
 * @date 2026-11-24
 */
class TaskEditorViewModel(
    private val taskRepository: TaskRepository,
    private val cronValidator: CronValidator,
    private val audioFileManager: AudioFileManager,
    private val audioEngine: AudioVibrationEngine,
    private val alarmRescheduler: AlarmRescheduler
) : ViewModel() {

    private val _uiState = MutableStateFlow(TaskEditorUiState())
    val uiState: StateFlow<TaskEditorUiState> = _uiState.asStateFlow()

    init {
        revalidate(_uiState.value.cronExpr)
    }

    fun loadTask(taskId: Long) {
        if (taskId <= 0L) {
            revalidate(_uiState.value.cronExpr)
            return
        }
        viewModelScope.launch {
            val task = taskRepository.getById(taskId) ?: return@launch
            val normalizedCron = CronParser.normalizeToFiveField(task.cronExpr)
            _uiState.update {
                it.copy(
                    taskId = task.id,
                    uuid = task.uuid,
                    title = task.title,
                    content = task.content,
                    cronExpr = normalizedCron,
                    repeatMode = task.repeatMode,
                    repeatCount = task.repeatCount,
                    repeatIntervalMs = task.repeatIntervalMs,
                    uiMode = task.uiMode,
                    showSilentNotification = task.showSilentNotification,
                    popupDismissMode = task.popupDismissMode,
                    popupDurationMs = task.popupDurationMs,
                    autoStopTimeoutMs = task.autoStopTimeoutMs,
                    snoozeDurationMs = task.snoozeDurationMs,
                    maxSnoozeCount = task.maxSnoozeCount,
                    audioType = task.audioType,
                    audioUri = task.audioUri,
                    audioChannel = task.audioChannel,
                    volumeRatio = task.volumeRatio,
                    fadeInMs = task.fadeInMs,
                    vibrateEnabled = task.vibrateEnabled,
                    vibrationPattern = task.vibrationPattern,
                    bypassDnd = task.bypassDnd,
                    useAlarmClock = task.useAlarmClock
                )
            }
            revalidate(normalizedCron)
        }
    }

    fun updateTitle(value: String) {
        _uiState.update { it.copy(title = value.take(40), errorMessage = null) }
    }

    fun updateContent(value: String) {
        _uiState.update { it.copy(content = value.take(200)) }
    }

    fun toggleVisualMode() {
        _uiState.update { it.copy(isVisualMode = !it.isVisualMode) }
    }

    fun updateCronExpr(expr: String) {
        _uiState.update { it.copy(cronExpr = expr, errorMessage = null) }
        revalidate(expr)
    }

    fun applyPreset(preset: CronPresetTemplate) {
        _uiState.update {
            it.copy(
                title = preset.title,
                content = preset.content,
                cronExpr = preset.cronExpr,
                repeatMode = if (preset.isInfinite) RepeatMode.INFINITE else RepeatMode.FINITE,
                repeatCount = if (preset.isInfinite) 1 else 2,
                uiMode = when {
                    preset.isInfinite -> ReminderUiMode.FULLSCREEN_FLASH
                    preset.useOverlay -> ReminderUiMode.TRANSIENT_OVERLAY
                    else -> ReminderUiMode.NONE
                },
                audioType = AudioType.BUILT_IN,
                audioUri = if (preset.isInfinite) BuiltInSound.ALARM_BELL.key else BuiltInSound.WATER_DROP.key,
                audioChannel = if (preset.isInfinite) AudioChannel.ALARM else AudioChannel.NOTIFICATION,
                bypassDnd = preset.bypassDnd,
                useAlarmClock = preset.isInfinite
            )
        }
        revalidate(preset.cronExpr)
    }

    fun setRepeatMode(mode: RepeatMode) {
        _uiState.update { current ->
            val nextUi = when (mode) {
                RepeatMode.INFINITE -> ReminderUiMode.FULLSCREEN_FLASH
                RepeatMode.FINITE -> if (current.uiMode == ReminderUiMode.FULLSCREEN_FLASH) {
                    ReminderUiMode.TRANSIENT_OVERLAY
                } else {
                    current.uiMode
                }
            }
            current.copy(
                repeatMode = mode,
                uiMode = nextUi,
                useAlarmClock = if (mode == RepeatMode.INFINITE) true else current.useAlarmClock,
                audioChannel = if (mode == RepeatMode.INFINITE) AudioChannel.ALARM else current.audioChannel
            )
        }
    }

    fun setRepeatCount(count: Int) {
        _uiState.update { it.copy(repeatCount = count.coerceIn(1, 10)) }
    }

    fun setRepeatIntervalMs(ms: Long) {
        _uiState.update { it.copy(repeatIntervalMs = ms) }
    }

    fun setUiMode(mode: ReminderUiMode) {
        _uiState.update { current ->
            if (current.repeatMode == RepeatMode.INFINITE && mode != ReminderUiMode.FULLSCREEN_FLASH) return@update current
            if (current.repeatMode == RepeatMode.FINITE && mode == ReminderUiMode.FULLSCREEN_FLASH) return@update current
            current.copy(uiMode = mode)
        }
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

    fun setSnoozeDurationMs(ms: Long) {
        _uiState.update { it.copy(snoozeDurationMs = ms) }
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
                    onMessage("已导入本地音频至安全私有目录")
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

    fun setUseAlarmClock(use: Boolean) {
        _uiState.update { current ->
            if (current.repeatMode == RepeatMode.INFINITE) current else current.copy(useAlarmClock = use)
        }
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
            taskRepository.saveTask(entity)
                .onSuccess { savedId ->
                    _uiState.update { it.copy(taskId = savedId, isSaving = false) }
                    onSaved(savedId)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isSaving = false, errorMessage = err.message) }
                }
        }
    }

    fun saveAndTestFiveSeconds(onResult: (String) -> Unit) {
        save { savedId ->
            val exact = alarmRescheduler.scheduleTestTrigger(savedId, delayMs = 5_000L)
            onResult(
                if (exact) "已保存并排程 5 秒后测试触发，现在可锁屏或切到其他应用观察效果"
                else "已保存并排程测试（尚未授予精确闹钟权限，可能略有延迟）"
            )
        }
    }

    private fun buildEntity(s: TaskEditorUiState): CronTaskEntity = CronTaskEntity(
        id = s.taskId,
        uuid = s.uuid ?: java.util.UUID.randomUUID().toString(),
        title = s.title.trim(),
        content = s.content.trim(),
        cronExpr = CronParser.normalizeToFiveField(s.cronExpr),
        isEnabled = true,
        bypassDnd = s.bypassDnd,
        useAlarmClock = s.useAlarmClock,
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
        snoozeDurationMs = s.snoozeDurationMs,
        maxSnoozeCount = s.maxSnoozeCount
    )

    private fun revalidate(expr: String) {
        val result = cronValidator.validate(expr)
        val previews = when (result) {
            is CronValidationResult.Valid -> result.nextExecutions.map { CronDescriber.formatPreview(it) }
            is CronValidationResult.SyntaxError -> emptyList()
        }
        _uiState.update { it.copy(validation = result, previewStrings = previews) }
    }

    override fun onCleared() {
        audioEngine.stopAll()
        super.onCleared()
    }
}
