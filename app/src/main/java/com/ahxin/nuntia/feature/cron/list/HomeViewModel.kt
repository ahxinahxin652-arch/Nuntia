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
import com.ahxin.nuntia.core.scheduler.ScheduleSelfHealPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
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
    val autoStartVerified: Boolean = false,
    val backgroundPopupVerified: Boolean = false,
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

    @Volatile
    private var latestEnabledTasks: List<CronTaskEntity> = emptyList()

    @Volatile
    private var lastSelfHealAttemptAt: Long = 0L

    init {
        viewModelScope.launch {
            while (isActive) {
                val now = clock.nowMillis()
                ticker.value = now
                maybeTriggerSelfHeal(now)
                delay(1_000L)
            }
        }
    }

    private fun maybeTriggerSelfHeal(now: Long) {
        if (now - lastSelfHealAttemptAt < SELF_HEAL_COOLDOWN_MS) return
        val enabled = latestEnabledTasks
        if (enabled.isEmpty()) return
        val staleCutoff = now - STALE_GRACE_MS
        val hasStale = enabled.any { task ->
            val target = task.effectiveNextTriggerAt()
            target == null || target <= staleCutoff
        }
        if (!hasStale) return

        lastSelfHealAttemptAt = now
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { alarmRescheduler.rescheduleIfStaleOrUnregistered(graceMs = STALE_GRACE_MS) }
        }
    }

    val uiState: StateFlow<HomeUiState> = combine(
        taskRepository.observeActiveTasks().onEach { tasks ->
            latestEnabledTasks = tasks.filter { it.isEnabled }
        },
        prefsRepo.preferencesFlow,
        ticker
    ) { tasks, prefs, now ->
        val isInexactFallback = alarmRescheduler.isInexactFallbackActive()
        val items = tasks.map { task ->
            val semantic = CronParser.parseLenient(task.cronExpr)
                .map { CronDescriber.describe(it) }
                .getOrDefault(task.cronExpr)
            HomeTaskUiModel(
                entity = task,
                semanticSummary = semantic,
                nextCountdownText = formatCountdown(
                    targetMillis = task.effectiveNextTriggerAt(),
                    nowMillis = now,
                    enabled = task.isEnabled,
                    isInexactFallback = isInexactFallback
                )
            )
        }
        val activeTasks = tasks.filter { it.isEnabled }
        val earliest = activeTasks.mapNotNull { it.effectiveNextTriggerAt() }.minOrNull()
        HomeUiState(
            isLoading = false,
            tasks = items,
            activeCount = activeTasks.size,
            earliestCountdown = earliest?.let {
                formatCountdown(
                    targetMillis = it,
                    nowMillis = now,
                    enabled = true,
                    isInexactFallback = isInexactFallback
                )
            },
            globalPauseUntil = prefs.globalPauseUntil,
            autoStartVerified = prefs.autoStartVerified,
            backgroundPopupVerified = prefs.backgroundPopupVerified,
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
                useAlarmClock = true
            )
            taskRepository.saveTask(entity)
        }
    }

    companion object {
        private const val STALE_GRACE_MS = ScheduleSelfHealPolicy.DEFAULT_GRACE_MS
        private const val SELF_HEAL_COOLDOWN_MS = 10_000L

        fun formatCountdown(
            targetMillis: Long?,
            nowMillis: Long,
            enabled: Boolean,
            isInexactFallback: Boolean = false
        ): String {
            if (!enabled) return "已停用"
            if (targetMillis == null) return "未排程"
            val diffMs = targetMillis - nowMillis
            if (diffMs < -STALE_GRACE_MS) {
                return if (isInexactFallback) "等待系统唤醒…" else "同步排程中…"
            }
            if (diffMs < 1_000L) {
                return "即将触发"
            }
            val diffSec = diffMs / 1000L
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
