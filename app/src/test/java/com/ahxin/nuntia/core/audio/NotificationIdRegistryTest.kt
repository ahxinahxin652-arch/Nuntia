package com.ahxin.nuntia.core.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationIdRegistryTest {

    @Test
    fun `allocates strictly fresh IDs and returns previous ID for cancellation on repeat triggers`() {
        val registry = NotificationIdRegistry(initialSeed = 10_000)

        val (prev1, id1) = registry.allocateNextForTask(taskId = 1L)
        assertNull(prev1)
        assertEquals(10_001, id1)

        val (prev2, id2) = registry.allocateNextForTask(taskId = 1L)
        assertEquals(id1, prev2)
        assertNotEquals(id1, id2)
        assertEquals(10_002, id2)

        // Independent task gets its own clean ID without cancelling task 1
        val (prevOther, idOther) = registry.allocateNextForTask(taskId = 2L)
        assertNull(prevOther)
        assertEquals(10_003, idOther)

        val (prev3, id3) = registry.allocateNextForTask(taskId = 1L)
        assertEquals(id2, prev3)
        assertEquals(10_004, id3)
    }
}
