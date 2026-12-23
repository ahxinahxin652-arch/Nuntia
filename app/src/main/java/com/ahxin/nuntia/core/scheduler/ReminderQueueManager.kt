package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.database.ReminderSourceType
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
    val envSnapshotJson: String? = null,
    val sourceType: ReminderSourceType = ReminderSourceType.CRON_TASK
) {
    val priority: Int
        get() = when (uiMode) {
            ReminderUiMode.FULLSCREEN_FLASH -> 3
            ReminderUiMode.TRANSIENT_OVERLAY -> 2
            ReminderUiMode.NONE -> 1
        }
}

data class ActiveExecutionLease(
    val token: Long,
    val item: QueuedReminder
)

sealed class QueueEnqueueDecision {
    data class StartImmediately(
        val item: QueuedReminder,
        val token: Long = 0L
    ) : QueueEnqueueDecision()
    data class Enqueued(val item: QueuedReminder) : QueueEnqueueDecision()
    data class DowngradeToSilentNotification(val item: QueuedReminder, val reason: String) : QueueEnqueueDecision()
}

/**
 * 并发提醒冲突仲裁、执行令牌租约与轻量队列管理器。
 *
 * @description 按优先级（模式 C 全屏 > 模式 B 轻弹窗 > 模式 A 无界面）仲裁同分钟或前序未结束时到达的多条提醒，并为每次出队执行分配单调递增唯一令牌（`token`）与两阶段完成认领机制（`tryClaimActiveCompletion` -> `completeClaimedAndPollNext`），彻底杜绝轻触关闭、超时与自动结束并发重入误杀下一条队列任务。
 * @author Ahxin
 * @date 2026-11-24
 */
class ReminderQueueManager {
    private var nextTokenSequence: Long = 0L
    private var activeToken: Long = 0L
    private var active: QueuedReminder? = null
    private var activeCompletionClaimed: Boolean = false
    private val pendingFullscreen = ArrayDeque<QueuedReminder>()
    private val pendingFinite = ArrayDeque<QueuedReminder>()

    @Synchronized
    fun currentActive(): QueuedReminder? = active

    @Synchronized
    fun currentActiveToken(): Long? = if (active != null && !activeCompletionClaimed) activeToken else null

    @Synchronized
    fun isIdle(): Boolean = active == null && pendingFullscreen.isEmpty() && pendingFinite.isEmpty()

    @Synchronized
    fun enqueue(item: QueuedReminder): QueueEnqueueDecision {
        val current = active
        if (current == null) {
            val token = ++nextTokenSequence
            activeToken = token
            active = item
            activeCompletionClaimed = false
            return QueueEnqueueDecision.StartImmediately(item, token)
        }

        // 仅当模式 C 仍处于活跃展示未收尾态时才将低优提醒降级为通知；若模式 C 已认领收尾，则正常入队等待播报
        if (current.uiMode == ReminderUiMode.FULLSCREEN_FLASH && !activeCompletionClaimed) {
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

        // Current is finite (Mode A or B) or finishing Mode C
        if (item.uiMode == ReminderUiMode.FULLSCREEN_FLASH) {
            pendingFullscreen.addLast(item)
        } else {
            pendingFinite.addLast(item)
        }
        return QueueEnqueueDecision.Enqueued(item)
    }

    /**
     * 原子认领当前活跃提醒的收尾权：
     * - 若传入 [expectedToken]，仅当与当前活跃 `token` 严格一致且尚未被其他入口认领时才成功返回租约；
     * - 若 [expectedToken] 为 `null`（如外部通知栏/Activity Intent 动作），认领当前未收尾的活跃项；
     * - 任何二次重入调用均返回 `null`，保证单条提醒最多只触发一次日志写入与队列推进。
     */
    @Synchronized
    fun tryClaimActiveCompletion(expectedToken: Long? = null): ActiveExecutionLease? {
        val current = active ?: return null
        if (activeCompletionClaimed) return null
        if (expectedToken != null && expectedToken != activeToken) return null
        activeCompletionClaimed = true
        return ActiveExecutionLease(token = activeToken, item = current)
    }

    /**
     * 完成已认领 [claimedToken] 的收尾过渡（含间隔等待后），正式释放当前项并取出下一条待执行租约。
     */
    @Synchronized
    fun completeClaimedAndPollNext(claimedToken: Long): ActiveExecutionLease? {
        if (active == null || activeToken != claimedToken) return null
        return advanceToNextLocked()
    }

    @Synchronized
    fun completeActiveAndPollNext(): QueuedReminder? {
        return advanceToNextLocked()?.item
    }

    private fun advanceToNextLocked(): ActiveExecutionLease? {
        active = null
        activeCompletionClaimed = false
        val next = pendingFullscreen.removeFirstOrNull() ?: pendingFinite.removeFirstOrNull()
        return if (next != null) {
            val token = ++nextTokenSequence
            activeToken = token
            active = next
            ActiveExecutionLease(token = token, item = next)
        } else {
            activeToken = 0L
            null
        }
    }

    @Synchronized
    fun clear() {
        active = null
        activeToken = 0L
        activeCompletionClaimed = false
        pendingFullscreen.clear()
        pendingFinite.clear()
    }
}
