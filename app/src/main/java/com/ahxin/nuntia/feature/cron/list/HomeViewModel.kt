package com.ahxin.nuntia.feature.cron.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.cron.CronDescriber
import com.ahxin.nuntia.core.cron.CronParser
import com.ahxin.nuntia.core.cron.CronPresetTemplate
import com.ahxin.nuntia.core.database.AudioChannel
import com.ahxin.nuntia.core.database.AudioType
import com.ahxin.nuntia.core.database.BuiltInSound
import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.database.RepeatMode
import com.ahxin.nuntia.core.database.TaskRepository
import com.ahxin.nuntia.core.datastore.UserPreferences
import com.ahxin.nuntia.core.datastore.UserPreferencesRepository
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class HomeTaskUiModel(
    val entity: CronTaskEntity,
    val semanticSummary: String,
    val nextCountdownText: String
)

data class HomeUiState(
    val isLoading: Boolean = true,
    val tasks: List<HomeTaskUiModel> = emptyList(),
    val activeCount: Int = 0,
    val earliestCountdown: String? = null,
    val globalPauseUntil: Long? = null,
    val nowMillis: Long = System.currentTimeMillis()
) {
    val isGlobalPaused: Boolean
        get() = globalPauseUntil != null && globalPauseUntil > nowMillis
}

/**
 * 首页「任务列表」ViewModel。
 *
 * @description 订阅活跃任务与全局偏好，实时驱动每秒刷新的触发倒计时，处理任务启停、跳过下一次、软删除、5 秒测试触发、全局临时暂停及预设模板快捷创建。
 * @author Ahxin
 * @date 2026-11-24
 */
class HomeViewModel(
    private val taskRepository: TaskRepository,
    private val prefsRepo: UserPreferencesRepository,
    private val alarmRescheduler: AlarmRescheduler,
    private val clock: NuntiaClock
) : ViewModel() {

    private val ticker = MutableStateFlow(clock.nowMillis())

    init {
        viewModelScope.launch {
            while (isActive) {
                ticker.value = clock.nowMillis()
                delay(1_000L)
            }
        }
    }

    val uiState: StateFlow<HomeUiState> = combine(
        taskRepository.observeActiveTasks(),
        prefsRepo.preferencesFlow,
        ticker
    ) { tasks, prefs, now ->
        val items = tasks.map { task ->
            val semantic = CronParser.parseLenient(task.cronExpr)
                .map { CronDescriber.describe(it) }
                .getOrDefault(task.cronExpr)
            HomeTaskUiModel(
                entity = task,
                semanticSummary = semantic,
                nextCountdownText = formatCountdown(task.effectiveNextTriggerAt(), now, task.isEnabled)
            )
        }
        val activeTasks = tasks.filter { it.isEnabled }
        val earliest = activeTasks.mapNotNull { it.effectiveNextTriggerAt() }.minOrNull()
        HomeUiState(
            isLoading = false,
            tasks = items,
            activeCount = activeTasks.size,
            earliestCountdown = earliest?.let { formatCountdown(it, now, true) },
            globalPauseUntil = prefs.globalPauseUntil,
            nowMillis = now
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun toggleEnabled(taskId: Long, enabled: Boolean) {
        viewModelScope.launch {
            taskRepository.toggleEnabled(taskId, enabled)
        }
    }

    fun toggleSkipNext(taskId: Long) {
        viewModelScope.launch {
            taskRepository.toggleSkipNext(taskId)
        }
    }

    fun deleteTask(taskId: Long) {
        viewModelScope.launch {
            taskRepository.deleteTask(taskId)
        }
    }

    fun triggerFiveSecondTest(taskId: Long): Boolean =
        alarmRescheduler.scheduleTestTrigger(taskId, delayMs = 5_000L)

    fun setGlobalPauseMinutes(minutes: Int?) {
        viewModelScope.launch {
            val until = minutes?.let { clock.nowMillis() + it * 60_000L }
            prefsRepo.setGlobalPauseUntil(until)
            taskRepository.recalculateAllAndReschedule()
        }
    }

    fun addFromTemplate(template: CronPresetTemplate) {
        viewModelScope.launch {
            val entity = CronTaskEntity(
                title = template.title,
                content = template.content,
                cronExpr = template.cronExpr,
                repeatMode = if (template.isInfinite) RepeatMode.INFINITE else RepeatMode.FINITE,
                repeatCount = if (template.isInfinite) 1 else 2,
                audioType = AudioType.BUILT_IN,
                audioUri = if (template.isInfinite) BuiltInSound.ALARM_BELL.key else BuiltInSound.WATER_DROP.key,
                audioChannel = if (template.isInfinite) AudioChannel.ALARM else AudioChannel.NOTIFICATION,
                uiMode = when {
                    template.isInfinite -> ReminderUiMode.FULLSCREEN_FLASH
                    template.useOverlay -> ReminderUiMode.TRANSIENT_OVERLAY
                    else -> ReminderUiMode.NONE
                },
                bypassDnd = template.bypassDnd,
                useAlarmClock = template.isInfinite
            )
            taskRepository.saveTask(entity)
        }
    }

    companion object {
        fun formatCountdown(targetMillis: Long?, nowMillis: Long, enabled: Boolean): String {
            if (!enabled) return "已停用"
            if (targetMillis == null) return "未排程"
            val diffSec = ((targetMillis - nowMillis) / 1000L).coerceAtLeast(0L)
            return when {
                diffSec < 60L -> "${diffSec} 秒后"
                diffSec < 3600L -> {
                    val m = diffSec / 60L
                    val s = diffSec % 60L
                    if (m < 5L) "${m} 分 ${s} 秒后" else "${m} 分钟后"
                }
                diffSec < 86400L -> {
                    val h = diffSec / 3600L
                    val m = (diffSec % 3600L) / 60L
                    if (m == 0L) "${h} 小时后" else "${h} 小时 ${m} 分后"
                }
                else -> {
                    val d = diffSec / 86400L
                    val h = (diffSec % 86400L) / 3600L
                    "${d} 天 ${h} 小时后"
                }
            }
        }
    }
}
