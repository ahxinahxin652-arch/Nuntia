package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.database.ReminderUiMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderQueueManagerTest {

    private fun item(id: Long, mode: ReminderUiMode) = QueuedReminder(
        taskId = id,
        title = "Task $id",
        content = "",
        uiMode = mode,
        scheduledAt = 1000L,
        triggeredAt = 1100L
    )

    @Test
    fun `downgrades incoming finite reminders while Mode C fullscreen is active`() {
        val queue = ReminderQueueManager()

        val first = queue.enqueue(item(1L, ReminderUiMode.FULLSCREEN_FLASH))
        assertTrue(first is QueueEnqueueDecision.StartImmediately)

        val incomingOverlay = queue.enqueue(item(2L, ReminderUiMode.TRANSIENT_OVERLAY))
        assertTrue(incomingOverlay is QueueEnqueueDecision.DowngradeToSilentNotification)

        val incomingSilent = queue.enqueue(item(3L, ReminderUiMode.NONE))
        assertTrue(incomingSilent is QueueEnqueueDecision.DowngradeToSilentNotification)

        // Incoming second Mode C should be stacked and served after first dismisses
        val incomingFullscreen = queue.enqueue(item(4L, ReminderUiMode.FULLSCREEN_FLASH))
        assertTrue(incomingFullscreen is QueueEnqueueDecision.Enqueued)

        val next = queue.completeActiveAndPollNext()
        assertEquals(4L, next?.taskId)
        assertNull(queue.completeActiveAndPollNext())
        assertTrue(queue.isIdle())
    }

    @Test
    fun `queues finite reminders in FIFO order and prioritizes fullscreen next`() {
        val queue = ReminderQueueManager()

        assertTrue(queue.enqueue(item(1L, ReminderUiMode.TRANSIENT_OVERLAY)) is QueueEnqueueDecision.StartImmediately)
        assertTrue(queue.enqueue(item(2L, ReminderUiMode.NONE)) is QueueEnqueueDecision.Enqueued)
        assertTrue(queue.enqueue(item(3L, ReminderUiMode.TRANSIENT_OVERLAY)) is QueueEnqueueDecision.Enqueued)
        assertTrue(queue.enqueue(item(4L, ReminderUiMode.FULLSCREEN_FLASH)) is QueueEnqueueDecision.Enqueued)

        // Mode C takes priority over pending finite items
        assertEquals(4L, queue.completeActiveAndPollNext()?.taskId)
        assertEquals(2L, queue.completeActiveAndPollNext()?.taskId)
        assertEquals(3L, queue.completeActiveAndPollNext()?.taskId)
        assertNull(queue.completeActiveAndPollNext())
    }

    @Test
    fun `two-phase execution token lease prevents double-tap or racing completion from swallowing next queued task`() {
        val queue = ReminderQueueManager()

        // Simulate real HyperOS log #031: Mode B (eye care) starts, Mode A (water) is queued in same batch
        val startDecision = queue.enqueue(item(1L, ReminderUiMode.TRANSIENT_OVERLAY)) as QueueEnqueueDecision.StartImmediately
        val token1 = startDecision.token
        assertEquals(1L, token1)
        assertTrue(queue.enqueue(item(2L, ReminderUiMode.NONE)) is QueueEnqueueDecision.Enqueued)

        // First tap claims completion of token 1
        val claimed = queue.tryClaimActiveCompletion(token1)
        assertNotNull(claimed)
        assertEquals(token1, claimed!!.token)
        assertEquals(1L, claimed.item.taskId)

        // Re-entrant second tap, external intent, or racing normal coroutine completion MUST fail to claim
        assertNull(queue.tryClaimActiveCompletion(token1))
        assertNull(queue.tryClaimActiveCompletion(null))
        assertNull(queue.currentActiveToken())

        // During 1s QUEUE_GAP_MS before polling next, queue must NOT report idle (keeps WakeLock & service alive)
        assertFalse(queue.isIdle())

        // Advance queue once -> starts Task 2 with fresh token 2
        val nextLease = queue.completeClaimedAndPollNext(token1)
        assertNotNull(nextLease)
        assertEquals(2L, nextLease!!.item.taskId)
        assertEquals(2L, nextLease.token)

        // Any delayed stale callback still holding token 1 must NEVER cancel or advance Task 2 (token 2)
        assertNull(queue.tryClaimActiveCompletion(token1))
        assertNull(queue.completeClaimedAndPollNext(token1))
        assertEquals(2L, queue.currentActive()?.taskId)
        assertEquals(2L, queue.currentActiveToken())

        // Task 2 finishes normally
        val claimed2 = queue.tryClaimActiveCompletion(nextLease.token)
        assertNotNull(claimed2)
        assertNull(queue.completeClaimedAndPollNext(nextLease.token))
        assertTrue(queue.isIdle())
    }

    @Test
    fun `mode C simultaneous timeout and user dismiss only claims once and allows incoming finite task during teardown`() {
        val queue = ReminderQueueManager()

        val startC = queue.enqueue(item(10L, ReminderUiMode.FULLSCREEN_FLASH)) as QueueEnqueueDecision.StartImmediately
        val tokenC = startC.token

        // User swipe dismisses Mode C first
        val winner = queue.tryClaimActiveCompletion(expectedToken = null)
        assertNotNull(winner)
        assertEquals(tokenC, winner!!.token)

        // Timeout coroutine firing at exact same millisecond loses the race and becomes no-op
        assertNull(queue.tryClaimActiveCompletion(expectedToken = tokenC))

        // Finite task arriving after Mode C completion is already claimed is queued normally instead of downgraded
        val incomingDuringTeardown = queue.enqueue(item(11L, ReminderUiMode.TRANSIENT_OVERLAY))
        assertTrue(incomingDuringTeardown is QueueEnqueueDecision.Enqueued)

        val next = queue.completeClaimedAndPollNext(tokenC)
        assertEquals(11L, next?.item?.taskId)
    }
}
