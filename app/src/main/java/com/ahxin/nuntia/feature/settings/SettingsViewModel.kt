package com.ahxin.nuntia.feature.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahxin.nuntia.core.common.AudioCacheStats
import com.ahxin.nuntia.core.common.AudioFileManager
import com.ahxin.nuntia.core.database.CallConflictPolicy
import com.ahxin.nuntia.core.database.DismissGestureType
import com.ahxin.nuntia.core.database.LatencyDiagnostics
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.TaskRepository
import com.ahxin.nuntia.core.database.VolumeKeyAction
import com.ahxin.nuntia.core.datastore.UserPreferences
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val preferences: UserPreferences = UserPreferences(),
    val diagnostics: LatencyDiagnostics = LatencyDiagnostics(0, 0, 0, 0, 0),
    val audioStats: AudioCacheStats = AudioCacheStats(0, 0L)
)

/**
 * 设置中心 ViewModel。
 *
 * @description 管理主题外观、动态取色、后台常驻守护服务实时启停、自定义睡眠免打扰时段（变更后自动重算闹钟）、交互偏好、孤儿音频清理及 SAF JSON 离线备份导入导出。
 * @author Ahxin
 * @date 2026-11-24
 */
class SettingsViewModel(
    private val prefsRepo: UserPreferencesRepository,
    private val taskRepository: TaskRepository,
    private val logRepository: LogRepository,
    private val audioFileManager: AudioFileManager
) : ViewModel() {

    private val audioStatsFlow = MutableStateFlow(AudioCacheStats(0, 0L))

    val uiState: StateFlow<SettingsUiState> = combine(
        prefsRepo.preferencesFlow,
        logRepository.observeSevenDayDiagnostics(),
        audioStatsFlow
    ) { prefs, diag, audio ->
        SettingsUiState(
            preferences = prefs,
            diagnostics = diag,
            audioStats = audio
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        refreshAudioStats()
    }

    fun refreshAudioStats() {
        viewModelScope.launch {
            audioStatsFlow.value = audioFileManager.getCacheStats()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDynamicColor(enabled) }
    }

    fun setAnimationLevel(level: AnimationLevel) {
        viewModelScope.launch { prefsRepo.setAnimationLevel(level) }
    }

    fun setKeepAliveServiceEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setKeepAliveServiceEnabled(enabled)
            if (enabled) {
                com.ahxin.nuntia.core.scheduler.ReminderForegroundService.syncDaemon(context)
            } else {
                com.ahxin.nuntia.core.scheduler.ReminderForegroundService.stopDaemon(context)
            }
        }
    }

    fun setPreferAlarmClockScheduling(prefer: Boolean) {
        viewModelScope.launch {
            prefsRepo.setPreferAlarmClockScheduling(prefer)
            taskRepository.recalculateAllAndReschedule()
        }
    }

    fun setDndConfig(enabled: Boolean, startMinute: Int, endMinute: Int) {
        viewModelScope.launch {
            prefsRepo.setDndConfig(enabled, startMinute, endMinute)
            taskRepository.recalculateAllAndReschedule()
        }
    }

    fun setDismissGesture(type: DismissGestureType) {
        viewModelScope.launch { prefsRepo.setDismissGestureType(type) }
    }

    fun setReduceFlashMotion(reduce: Boolean) {
        viewModelScope.launch { prefsRepo.setReduceFlashMotion(reduce) }
    }

    fun setCallConflictPolicy(policy: CallConflictPolicy) {
        viewModelScope.launch { prefsRepo.setCallConflictPolicy(policy) }
    }

    fun setVolumeKeyAction(action: VolumeKeyAction) {
        viewModelScope.launch { prefsRepo.setVolumeKeyAction(action) }
    }

    fun setAllowFullscreenWhenUnlocked(allow: Boolean) {
        viewModelScope.launch { prefsRepo.setAllowFullscreenWhenUnlocked(allow) }
    }

    fun cleanupOrphanAudio(onResult: (String) -> Unit) {
        viewModelScope.launch {
            val removed = taskRepository.cleanupOrphanAudio()
            refreshAudioStats()
            onResult(if (removed > 0) "已清理 $removed 个未引用音频文件" else "当前无冗余音频文件")
        }
    }

    fun exportBackupToUri(context: Context, uri: Uri, onResult: (String) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val json = taskRepository.exportBackupJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }.onSuccess {
                onResult("备份文件导出成功")
            }.onFailure { err ->
                onResult("导出失败：${err.message}")
            }
        }
    }

    fun importBackupFromUri(context: Context, uri: Uri, onResult: (String) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("无法读取备份文件")
                }
                taskRepository.importBackupJson(raw).getOrThrow()
            }.onSuccess { count ->
                onResult("已成功导入恢复 $count 条任务并重算闹钟")
            }.onFailure { err ->
                onResult("导入失败：${err.message}")
            }
        }
    }
}
