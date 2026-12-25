package com.ahxin.nuntia.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahxin.nuntia.core.common.NuntiaClock
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.scheduler.AlarmRescheduler
import com.ahxin.nuntia.core.scheduler.PlannedAlarmSlot
import com.ahxin.nuntia.core.scheduler.PlannedSlotSourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 单个闹钟槽位内部挂载的任务/待办渲染项。
 */
data class AlarmSlotSourceUiModel(
    val type: PlannedSlotSourceType,
    val uiMode: ReminderUiMode,
    val title: String
)

/**
 * 闹钟槽可视化卡片单条渲染模型（携带同秒合并的全部明细）。
 */
data class AlarmSlotCardUiModel(
    val slotIndex: Int,
    val triggerAtMillis: Long,
    val timeText: String,
    val dateLabel: String,
    val countdownText: String,
    val sources: List<AlarmSlotSourceUiModel>
) {
    val primarySource: AlarmSlotSourceUiModel
        get() = sources.firstOrNull() ?: AlarmSlotSourceUiModel(
            type = PlannedSlotSourceType.CRON_TASK,
            uiMode = ReminderUiMode.FULLSCREEN_FLASH,
            title = "定时提醒"
        )

    val extraSourceCount: Int
        get() = (sources.size - 1).coerceAtLeast(0)
}

/**
 * 闹钟预览界面状态。
 */
data class AlarmSlotPreviewUiState(
    val isLoading: Boolean = true,
    val isRescheduling: Boolean = false,
    val slots: List<AlarmSlotCardUiModel> = emptyList(),
    val generation: Int = 0
)

/**
 * 闹钟预览页 ViewModel。
 *
 * @description 负责读取当前全局 4 槽闹钟规划详情并将其映射为极简横轴卡片模型（含同秒合批全部来源与提醒形态图标），并在纯数据层执行「重排闹钟」（彻底与 Compose 动画协程解耦，避免 `viewModelScope` 缺少 `MonotonicFrameClock` 导致崩溃）。
 * @author Ahxin
 * @date 2026-12-25
 */
class AlarmSlotPreviewViewModel(
    private val alarmRescheduler: AlarmRescheduler,
    private val clock: NuntiaClock
) : ViewModel() {

    private val _uiState = MutableStateFlow(AlarmSlotPreviewUiState())
    val uiState: StateFlow<AlarmSlotPreviewUiState> = _uiState.asStateFlow()

    init {
        loadSlots()
    }

    fun loadSlots() {
        viewModelScope.launch {
            val planned = withContext(Dispatchers.IO) {
                runCatching { alarmRescheduler.inspectUpcomingSlots() }.getOrDefault(emptyList())
            }
            val now = clock.nowMillis()
            val zone = clock.currentZoneId()
            _uiState.update { current ->
                current.copy(
                    isLoading = false,
                    slots = planned.map { mapSlotToUiModel(it, now, zone) },
                    generation = current.generation + 1
                )
            }
        }
    }

    /**
     * 在 `Dispatchers.IO` 强制重排全部闹钟槽并刷新状态与动画代次（不包含任何 UI 动画挂起调用）。
     */
    fun rescheduleAlarms() {
        if (_uiState.value.isRescheduling) return
        _uiState.update { it.copy(isRescheduling = true) }
        viewModelScope.launch {
            try {
                val planned = withContext(Dispatchers.IO) {
                    runCatching { alarmRescheduler.forceRescheduleAndInspectSlots() }
                        .getOrElse { alarmRescheduler.inspectUpcomingSlots() }
                }
                val now = clock.nowMillis()
                val zone = clock.currentZoneId()
                _uiState.update { current ->
                    current.copy(
                        isLoading = false,
                        isRescheduling = false,
                        slots = planned.map { mapSlotToUiModel(it, now, zone) },
                        generation = current.generation + 1
                    )
                }
            } finally {
                _uiState.update { current ->
                    if (current.isRescheduling) current.copy(isRescheduling = false) else current
                }
            }
        }
    }

    companion object {
        private const val MINUTE_MS = 60_000L
        private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
        private val SHORT_DATE_FMT = DateTimeFormatter.ofPattern("MM/dd")

        internal fun mapSlotToUiModel(
            slot: PlannedAlarmSlot,
            nowMillis: Long,
            zone: ZoneId
        ): AlarmSlotCardUiModel {
            val zdt = Instant.ofEpochMilli(slot.triggerAtMillis).atZone(zone)
            val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            val targetDate = zdt.toLocalDate()
            val dateLabel = formatShortDateLabel(targetDate, today)
            val countdown = formatSlotCountdown(slot.triggerAtMillis - nowMillis)
            val mappedSources = slot.sources.map { src ->
                AlarmSlotSourceUiModel(
                    type = src.type,
                    uiMode = src.uiMode,
                    title = src.title
                )
            }.ifEmpty {
                listOf(
                    AlarmSlotSourceUiModel(
                        type = PlannedSlotSourceType.CRON_TASK,
                        uiMode = ReminderUiMode.FULLSCREEN_FLASH,
                        title = "定时提醒"
                    )
                )
            }
            return AlarmSlotCardUiModel(
                slotIndex = slot.slotIndex,
                triggerAtMillis = slot.triggerAtMillis,
                timeText = zdt.format(TIME_FMT),
                dateLabel = dateLabel,
                countdownText = countdown,
                sources = mappedSources
            )
        }

        private fun formatShortDateLabel(targetDate: LocalDate, today: LocalDate): String = when (targetDate) {
            today -> "今天"
            today.plusDays(1) -> "明天"
            today.plusDays(2) -> "后天"
            else -> targetDate.format(SHORT_DATE_FMT)
        }

        private fun formatSlotCountdown(deltaMs: Long): String {
            if (deltaMs <= 0L) return "即将触发"
            val totalMinutes = ((deltaMs + MINUTE_MS - 1L) / MINUTE_MS).coerceAtLeast(1L)
            return when {
                totalMinutes < 60L -> "${totalMinutes} 分钟后"
                totalMinutes < 24L * 60L -> {
                    val h = totalMinutes / 60L
                    val m = totalMinutes % 60L
                    if (m == 0L) "${h} 小时后" else "${h} 小时 ${m} 分后"
                }
                else -> {
                    val d = totalMinutes / (24L * 60L)
                    "${d} 天后"
                }
            }
        }
    }
}
