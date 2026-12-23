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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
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
 * @description 订阅活跃任务与全局偏好，采用整分钟边界对齐的冷流驱动倒计时（退后台 5 秒自动冻结零耗电、前台唤醒降频 60 倍），处理任务启停、跳过下一次、软删除、5 秒测试触发、全局临时暂停及预设模板快捷创建。
 * @author Ahxin
 * @date 2026-11-24
 */
class HomeViewModel(
    private val taskRepository: TaskRepository,
    private val prefsRepo: UserPreferencesRepository,
    private val alarmRescheduler: AlarmRescheduler,
    private val clock: NuntiaClock
) : ViewModel() {

    @Volatile
    private var latestEnabledTasks: List<CronTaskEntity> = emptyList()

    @Volatile
    private var lastSelfHealAttemptAt: Long = 0L

    /**
     * 省电冷流时钟：挂载在 SharingStarted.WhileSubscribed(5_000) 下，退后台自动冻结；
     * 前台运行时精准对齐下一整分钟跳变边界（或近期到点自愈宽限边界），彻底消除每秒无谓重组耗电。
     */
    private val ticker = flow {
        while (true) {
            val now = clock.nowMillis()
            emit(now)
            maybeTriggerSelfHeal(now)
            delay(computeNextTickDelayMs(now, latestEnabledTasks))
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
        private const val MINUTE_MS = 60_000L
        private const val BOUNDARY_PAD_MS = 150L

        /**
         * 计算下一次 UI 刷新等待毫秒数：精准对齐到下一整分钟跳变点；
         * 若有任务正处于 0~5s 到点宽限期内，则提前在宽限期结束瞬间补检一次以触发前台自愈。
         */
        internal fun computeNextTickDelayMs(
            nowMillis: Long,
            enabledTasks: List<CronTaskEntity>
        ): Long {
            val msUntilNextMinute = (MINUTE_MS - (nowMillis % MINUTE_MS)) + BOUNDARY_PAD_MS
            var minDelay = msUntilNextMinute
            for (task in enabledTasks) {
                val target = task.effectiveNextTriggerAt() ?: continue
                if (target in (nowMillis - STALE_GRACE_MS)..nowMillis) {
                    val graceEndDelay = (target + STALE_GRACE_MS - nowMillis) + BOUNDARY_PAD_MS
                    if (graceEndDelay < minDelay) {
                        minDelay = graceEndDelay
                    }
                } else if (target > nowMillis) {
                    val remModMin = (target - nowMillis) % MINUTE_MS
                    val nextStepDelay = (if (remModMin == 0L) MINUTE_MS else remModMin) + BOUNDARY_PAD_MS
                    if (nextStepDelay < minDelay) {
                        minDelay = nextStepDelay
                    }
                }
            }
            return minDelay.coerceIn(500L, MINUTE_MS + BOUNDARY_PAD_MS)
        }

        /**
         * 格式化下一次触发倒计时（精确到分钟、不显示秒数，小于 1 分钟统一显示「1 分钟后」）。
         */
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
            if (diffMs <= 0L) {
                return "即将触发"
            }
            // 向上取整至整分钟：1ms..60_000ms 统一显示「1 分钟后」，消除秒数跳动导致的宽度抖动
            val totalMinutes = ((diffMs + MINUTE_MS - 1L) / MINUTE_MS).coerceAtLeast(1L)
            return when {
                totalMinutes < 60L -> "${totalMinutes} 分钟后"
                totalMinutes < 24L * 60L -> {
                    val h = totalMinutes / 60L
                    val m = totalMinutes % 60L
                    if (m == 0L) "${h} 小时后" else "${h} 小时 ${m} 分后"
                }
                else -> {
                    val d = totalMinutes / (24L * 60L)
                    val h = (totalMinutes % (24L * 60L)) / 60L
                    if (h == 0L) "${d} 天后" else "${d} 天 ${h} 小时后"
                }
            }
        }
    }
}
