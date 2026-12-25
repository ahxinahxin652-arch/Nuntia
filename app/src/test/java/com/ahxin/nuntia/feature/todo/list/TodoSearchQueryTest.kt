package com.ahxin.nuntia.feature.todo.list

import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.database.TodoSubtask
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 待办搜索匹配与子任务穿透高亮规则单元测试。
 *
 * @description 校验标题/子任务大小写不敏感匹配、空词全量放行及子任务自动展开判定。
 * @author Ahxin
 * @date 2026-12-25
 */
class TodoSearchQueryTest {

    private val entity = TodoItemEntity(id = 1L, title = "出门办 Visa 签证材料")
    private val subtasks = listOf(
        TodoSubtask(id = "s1", title = "原件护照与复印件", isCompleted = false),
        TodoSubtask(id = "s2", title = "两寸白底证件照", isCompleted = true)
    )

    @Test
    fun `blank query matches all items and does not auto-expand subtasks`() {
        assertTrue(matchesTodoSearchQuery(entity, subtasks, ""))
        assertTrue(matchesTodoSearchQuery(entity, subtasks, "   "))
        assertFalse(hasMatchingSubtaskForQuery(subtasks, ""))
        assertFalse(hasMatchingSubtaskForQuery(subtasks, "   "))
    }

    @Test
    fun `matches title case-insensitively and detects subtask hits for auto-expansion`() {
        assertTrue(matchesTodoSearchQuery(entity, subtasks, "visa"))
        assertFalse(hasMatchingSubtaskForQuery(subtasks, "visa"))

        assertTrue(matchesTodoSearchQuery(entity, subtasks, "护照"))
        assertTrue(hasMatchingSubtaskForQuery(subtasks, "护照"))

        assertFalse(matchesTodoSearchQuery(entity, subtasks, "牛奶"))
        assertFalse(hasMatchingSubtaskForQuery(subtasks, "牛奶"))
    }
}
