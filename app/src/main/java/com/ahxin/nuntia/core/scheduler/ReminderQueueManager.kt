package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot

data class QueuedReminder(
    val taskId: Long,
    val title: String,
    val content: String,
    val uiMode: ReminderUiMode,
    val scheduledAt: Long,
    val triggeredAt: Long,
    val isTestTrigger: Boolean = false,
    val dispatchPath: String = TriggerEnvSnapshot.DISPATCH_HOT,
    val envSnapshotJson: String? = null
) {
    val priority: Int
        get() = when (uiMode) {
            ReminderUiMode.FULLSCREEN_FLASH -> 3
            ReminderUiMode.TRANSIENT_OVERLAY -> 2
            ReminderUiMode.NONE -> 1
        }
}

sealed class QueueEnqueueDecision {
    data class StartImmediately(val item: QueuedReminder) : QueueEnqueueDecision()
    data class Enqueued(val item: QueuedReminder) : QueueEnqueueDecision()
    data class DowngradeToSilentNotification(val item: QueuedReminder, val reason: String) : QueueEnqueueDecision()
}

/**
 * 并发提醒冲突仲裁与轻量队列管理器。
 *
 * @description 按优先级（模式 C 全屏 > 模式 B 轻弹窗 > 模式 A 无界面）仲裁同分钟或前序未结束时到达的多条提醒：模式 C 期间低优提醒自动降级为静默通知，同级有限提醒按 FIFO 依次播报避免混音。
 * @author Ahxin
 * @date 2026-11-24
 */
class ReminderQueueManager {
    private var active: QueuedReminder? = null
    private val pendingFullscreen = ArrayDeque<QueuedReminder>()
    private val pendingFinite = ArrayDeque<QueuedReminder>()

    @Synchronized
    fun currentActive(): QueuedReminder? = active

    @Synchronized
    fun isIdle(): Boolean = active == null && pendingFullscreen.isEmpty() && pendingFinite.isEmpty()

    @Synchronized
    fun enqueue(item: QueuedReminder): QueueEnqueueDecision {
        val current = active
        if (current == null) {
            active = item
            return QueueEnqueueDecision.StartImmediately(item)
        }

        if (current.uiMode == ReminderUiMode.FULLSCREEN_FLASH) {
            return if (item.uiMode == ReminderUiMode.FULLSCREEN_FLASH) {
                pendingFullscreen.addLast(item)
                QueueEnqueueDecision.Enqueued(item)
            } else {
                QueueEnqueueDecision.DowngradeToSilentNotification(
                    item = item,
                    reason = "当前正在展示强提醒全屏页，低优先级提醒降级为通知栏提示"
                )
            }
        }

        // Current is finite (Mode A or B)
        if (item.uiMode == ReminderUiMode.FULLSCREEN_FLASH) {
            pendingFullscreen.addLast(item)
        } else {
            pendingFinite.addLast(item)
        }
        return QueueEnqueueDecision.Enqueued(item)
    }

    @Synchronized
    fun completeActiveAndPollNext(): QueuedReminder? {
        active = null
        val next = pendingFullscreen.removeFirstOrNull() ?: pendingFinite.removeFirstOrNull()
        active = next
        return next
    }

    @Synchronized
    fun clear() {
        active = null
        pendingFullscreen.clear()
        pendingFinite.clear()
    }
}
