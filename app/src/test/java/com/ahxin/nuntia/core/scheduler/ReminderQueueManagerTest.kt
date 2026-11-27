package com.ahxin.nuntia.core.scheduler

import com.ahxin.nuntia.core.database.ReminderUiMode
import org.junit.Assert.assertEquals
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
}
