package com.ahxin.nuntia.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 闹钟槽横轴可视化拓扑坐标算法单元测试。
 *
 * @description 校验 0~4 个槽位时的节点顺序、上下交替排布与零交叉对称性。
 * @author Ahxin
 * @date 2026-12-25
 */
class AlarmSlotPreviewTopologyTest {

    @Test
    fun `empty count returns empty topology`() {
        assertTrue(computeAlarmSlotTopology(0).isEmpty())
    }

    @Test
    fun `one to four slots alternate top and bottom cleanly with ascending dot positions`() {
        for (count in 1..4) {
            val nodes = computeAlarmSlotTopology(count)
            assertEquals(count, nodes.size)
            assertTrue("Dots should be strictly left-to-right", nodes.zipWithNext().all { (a, b) -> a.dotXFraction < b.dotXFraction })
            assertTrue("First slot should always anchor to top", nodes[0].isTop)
            nodes.forEachIndexed { idx, node ->
                assertEquals(idx, node.slotIndex)
                assertEquals(idx % 2 == 0, node.isTop)
            }
        }
        val four = computeAlarmSlotTopology(4)
        assertTrue(four[0].isTop)
        assertFalse(four[1].isTop)
        assertTrue(four[2].isTop)
        assertFalse(four[3].isTop)
    }
}
