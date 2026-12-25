package com.ahxin.nuntia.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahxin.nuntia.core.common.NuntiaClock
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
 * 闹钟槽可视化卡片单条渲染模型。
 */
data class AlarmSlotCardUiModel(
    val slotIndex: Int,
    val triggerAtMillis: Long,
    val timeText: String,
    val dateLabel: String,
    val countdownText: String,
    val sourceType: PlannedSlotSourceType,
    val primaryTitle: String,
    val extraSourceCount: Int
)

/**
 * 闹钟槽预览界面状态。
 */
data class AlarmSlotPreviewUiState(
    val isLoading: Boolean = true,
    val isRescheduling: Boolean = false,
    val slots: List<AlarmSlotCardUiModel> = emptyList(),
    val generation: Int = 0
)

/**
 * 闹钟槽可视化预览页 ViewModel。
 *
 * @description 负责读取当前全局 4 槽闹钟规划详情并将其映射为极简横轴卡片模型，支持用户主动触发「重排闹钟」（底层调用 `AlarmRescheduler.forceRescheduleAndInspectSlots()` 强制重算并重新挂槽）后驱动新一轮可视化入场动画。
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
                alarmRescheduler.inspectUpcomingSlots()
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
     * 强制重排全部闹钟槽并在完成后刷新可视化数据与动画代次。
     */
    fun rescheduleAlarms(onBeforeCommit: suspend () -> Unit = {}) {
        if (_uiState.value.isRescheduling) return
        _uiState.update { it.copy(isRescheduling = true) }
        viewModelScope.launch {
            onBeforeCommit()
            val planned = withContext(Dispatchers.IO) {
                alarmRescheduler.forceRescheduleAndInspectSlots()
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
            val firstSource = slot.sources.firstOrNull()
            return AlarmSlotCardUiModel(
                slotIndex = slot.slotIndex,
                triggerAtMillis = slot.triggerAtMillis,
                timeText = zdt.format(TIME_FMT),
                dateLabel = dateLabel,
                countdownText = countdown,
                sourceType = firstSource?.type ?: PlannedSlotSourceType.CRON_TASK,
                primaryTitle = firstSource?.title ?: "定时提醒",
                extraSourceCount = (slot.sources.size - 1).coerceAtLeast(0)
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
