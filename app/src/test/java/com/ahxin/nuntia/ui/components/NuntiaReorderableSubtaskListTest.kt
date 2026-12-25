package com.ahxin.nuntia.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 可复用子任务拖拽排序纯算法单元测试。
 *
 * @description 校验列表元素移动、可变行高下的跨中线目标槽位计算以及按压命中索引判定，保障待办 Tab 与待办编辑页复用同一套核心逻辑的准确性。
 * @author Ahxin
 * @date 2026-12-24
 */
class NuntiaReorderableSubtaskListTest {

    @Test
    fun reorderListMovesForwardBackwardAndIgnoresInvalidIndices() {
        val base = listOf("A", "B", "C", "D")
        assertEquals(listOf("B", "C", "A", "D"), reorderList(base, 0, 2))
        assertEquals(listOf("D", "A", "B", "C"), reorderList(base, 3, 0))
        assertEquals(base, reorderList(base, 1, 1))
        assertEquals(base, reorderList(base, -1, 2))
        assertEquals(base, reorderList(base, 1, 9))
    }

    @Test
    fun computeDragTargetIndexTracksMidpointsAcrossVariableHeights() {
        // 3 行：高 50, 80, 50，间距 10 -> tops = [0, 60, 150], centers = [25, 100, 175]
        val heights = listOf(50f, 80f, 50f)
        val spacing = 10f

        // 第 0 项中心 25，向下拖 70 -> 中心 95 < 100（未跨过第 1 项中心），仍为 0
        assertEquals(0, computeDragTargetIndex(0, 70f, heights, spacing))
        // 向下拖 80 -> 中心 105 > 100，跨至 1
        assertEquals(1, computeDragTargetIndex(0, 80f, heights, spacing))
        // 向下拖 160 -> 中心 185 > 175，跨至 2
        assertEquals(2, computeDragTargetIndex(0, 160f, heights, spacing))

        // 第 2 项中心 175，向上拖 -80 -> 中心 95 < 100，跨至 1
        assertEquals(1, computeDragTargetIndex(2, -80f, heights, spacing))
        // 向上拖 -160 -> 中心 15 < 25，跨至 0
        assertEquals(0, computeDragTargetIndex(2, -160f, heights, spacing))
    }

    @Test
    fun hitTestRowIndexLocatesRowAndReturnsNullInGap() {
        val heights = listOf(46f, 46f, 46f)
        val spacing = 8f
        assertEquals(0, hitTestRowIndex(20f, heights, spacing))
        assertNull(hitTestRowIndex(50f, heights, spacing)) // 46..54 间距内
        assertEquals(1, hitTestRowIndex(60f, heights, spacing))
        assertEquals(2, hitTestRowIndex(120f, heights, spacing))
        assertNull(hitTestRowIndex(200f, heights, spacing))
    }

    @Test
    fun applyOptimisticKeyOrderReordersImmediatelyAndFallsBackOnMembershipChange() {
        val items = listOf("A", "B", "C")
        assertEquals(
            listOf("B", "C", "A"),
            applyOptimisticKeyOrder(items, listOf("B", "C", "A")) { it }
        )
        // 上游列表长度或键集合发生变化时安全回退
        assertEquals(
            items,
            applyOptimisticKeyOrder(items, listOf("B", "A")) { it }
        )
        assertEquals(
            items,
            applyOptimisticKeyOrder(items, listOf("B", "C", "Z")) { it }
        )
    }
}
