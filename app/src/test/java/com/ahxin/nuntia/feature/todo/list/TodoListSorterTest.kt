package com.ahxin.nuntia.feature.todo.list

import com.ahxin.nuntia.core.database.TodoItemEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 待办极简三分组排序引擎（方案 S1）单元测试。
 *
 * @description 校验置顶后置顶在上、待完成方案 S1（有提醒按提醒时间升序优先，随时清单按创建时间倒序沉底）、手工拖拽固化 sortOrder 稳定保持以及已完成按完成时间倒序规则。
 * @author Ahxin
 * @date 2026-12-25
 */
class TodoListSorterTest {

    @Test
    fun sortPinnedPlacesMostRecentlyPinnedFirstAndPreservesManualOrder() {
        val oldPinned = TodoItemEntity(id = 1, title = "早置顶", isPinned = true, pinnedAt = 100L)
        val newPinned = TodoItemEntity(id = 2, title = "后置顶", isPinned = true, pinnedAt = 300L)
        val midPinned = TodoItemEntity(id = 3, title = "中置顶", isPinned = true, pinnedAt = 200L)

        assertEquals(
            listOf(2L, 3L, 1L),
            TodoListSorter.sortPinned(listOf(oldPinned, newPinned, midPinned)).map { it.id }
        )

        // 手工拖拽后：1(10) -> 2(20)，再新置顶一条 4(sortOrder=0) 应自动浮于最顶
        val dragged1 = oldPinned.copy(sortOrder = 10)
        val dragged2 = newPinned.copy(sortOrder = 20)
        val freshPin = TodoItemEntity(id = 4, title = "新置顶", isPinned = true, pinnedAt = 500L, sortOrder = 0)
        assertEquals(
            listOf(4L, 1L, 2L),
            TodoListSorter.sortPinned(listOf(dragged2, dragged1, freshPin)).map { it.id }
        )
    }

    @Test
    fun sortPendingS1PlacesTimedRemindersAscBeforeChecklistsDesc() {
        val overdue = TodoItemEntity(id = 1, title = "逾期", reminderAt = 1000L, createdAt = 10L)
        val today = TodoItemEntity(id = 2, title = "今天", reminderAt = 2000L, createdAt = 50L)
        val future = TodoItemEntity(id = 3, title = "明天", reminderAt = 5000L, createdAt = 90L)
        val oldChecklist = TodoItemEntity(id = 4, title = "旧清单", reminderAt = null, createdAt = 20L)
        val newChecklist = TodoItemEntity(id = 5, title = "新清单", reminderAt = null, createdAt = 80L)

        val sorted = TodoListSorter.sortPendingS1(listOf(oldChecklist, future, newChecklist, overdue, today))
        assertEquals(listOf(1L, 2L, 3L, 5L, 4L), sorted.map { it.id })
    }

    @Test
    fun sortPendingS1PreservesManualDragEvenWhenChecklistDraggedAboveTimed() {
        val draggedChecklist = TodoItemEntity(id = 5, title = "手动置前清单", reminderAt = null, sortOrder = 10, createdAt = 10L)
        val draggedTimed = TodoItemEntity(id = 2, title = "手动靠后提醒", reminderAt = 2000L, sortOrder = 20, createdAt = 20L)
        val freshTimed = TodoItemEntity(id = 6, title = "新加定时", reminderAt = 3000L, sortOrder = 0, createdAt = 100L)
        val freshChecklist = TodoItemEntity(id = 7, title = "新加清单", reminderAt = null, sortOrder = 0, createdAt = 110L)

        val sorted = TodoListSorter.sortPendingS1(listOf(freshChecklist, draggedTimed, draggedChecklist, freshTimed))
        assertEquals(listOf(6L, 5L, 2L, 7L), sorted.map { it.id })
    }

    @Test
    fun sortCompletedOrdersByMostRecentlyCompletedFirst() {
        val c1 = TodoItemEntity(id = 1, title = "早完成", isCompleted = true, completedAt = 100L)
        val c2 = TodoItemEntity(id = 2, title = "后完成", isCompleted = true, completedAt = 400L)
        val c3 = TodoItemEntity(id = 3, title = "中完成", isCompleted = true, completedAt = 250L)

        assertEquals(listOf(2L, 3L, 1L), TodoListSorter.sortCompleted(listOf(c1, c2, c3)).map { it.id })
    }
}
