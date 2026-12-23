package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.database.DismissGestureType
import com.ahxin.nuntia.core.database.ReminderSourceType
import com.ahxin.nuntia.core.database.TodoSubtask
import com.ahxin.nuntia.core.database.VolumeKeyAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ActiveFullscreenAlert(
    val taskId: Long,
    val title: String,
    val content: String,
    val startedAtMillis: Long,
    val timeoutDurationMs: Long,
    val snoozeDurationMs: Long,
    val currentSnoozeCount: Int,
    val maxSnoozeCount: Int,
    val dismissGestureType: DismissGestureType,
    val reduceFlashMotion: Boolean,
    val volumeKeyAction: VolumeKeyAction,
    val isMuted: Boolean = false,
    val sourceType: ReminderSourceType = ReminderSourceType.CRON_TASK,
    val todoSubtasks: List<TodoSubtask> = emptyList()
)

/**
 * 强提醒全屏界面（模式 C）跨组件实时状态容器。
 *
 * @description 通过 StateFlow 在 ReminderForegroundService 与 ReminderAlertActivity 之间同步当前响铃任务、静音状态、超时倒计时与手势偏好，服务关闭时自动通知界面销毁。
 * @author Ahxin
 * @date 2026-11-24
 */
class ReminderAlertStateHolder {
    private val _activeAlert = MutableStateFlow<ActiveFullscreenAlert?>(null)
    val activeAlert: StateFlow<ActiveFullscreenAlert?> = _activeAlert.asStateFlow()

    fun show(alert: ActiveFullscreenAlert) {
        _activeAlert.value = alert
    }

    fun markMuted() {
        _activeAlert.value = _activeAlert.value?.copy(isMuted = true)
    }

    fun clear() {
        _activeAlert.value = null
    }
}
