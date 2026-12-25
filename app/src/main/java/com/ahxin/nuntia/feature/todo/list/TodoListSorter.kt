package com.ahxin.nuntia.feature.todo.list

import com.ahxin.nuntia.core.database.TodoItemEntity

/**
 * 待办三分组（置顶 / 待完成 / 已完成）纯 Kotlin 排序引擎（方案 S1）。
 *
 * @description 严格执行：
 * 1. 「置顶」默认按后置顶在上（`pinnedAt DESC`），若已手工拖拽则尊重 `sortOrder ASC`（新置顶项 `sortOrder == 0` 自动浮于最顶）；
 * 2. 「待完成」采用方案 S1（有提醒时间按 `reminderAt ASC` 排前，无提醒随时清单按 `createdAt DESC` 排后）；一旦手工拖拽固化 `sortOrder > 0`，保留用户拖拽顺序且新添加的定时待办/随时清单仍按自然位置就位；
 * 3. 「已完成」固定按完成时间倒序（`completedAt DESC`），不可拖拽排序。
 * @author Ahxin
 * @date 2026-12-25
 */
object TodoListSorter {

    fun sortPinned(items: List<TodoItemEntity>): List<TodoItemEntity> {
        return items.sortedWith(
            compareBy<TodoItemEntity> { if (it.sortOrder > 0) 1 else 0 }
                .thenBy { if (it.sortOrder > 0) it.sortOrder else 0 }
                .thenByDescending { it.pinnedAt ?: it.updatedAt }
                .thenByDescending { it.id }
        )
    }

    fun sortPendingS1(items: List<TodoItemEntity>): List<TodoItemEntity> {
        val hasManualOrder = items.any { it.sortOrder > 0 }
        if (!hasManualOrder) {
            return items.sortedWith(
                compareBy<TodoItemEntity> { if (it.reminderAt != null) 0 else 1 }
                    .thenBy { it.reminderAt ?: Long.MAX_VALUE }
                    .thenByDescending { it.createdAt }
                    .thenByDescending { it.id }
            )
        }
        // 已手工拖拽过：新加有提醒项(0) -> 手工固化序(1, sortOrder ASC) -> 新加随时清单(2, createdAt DESC)
        return items.sortedWith(
            compareBy<TodoItemEntity> { entity ->
                when {
                    entity.sortOrder > 0 -> 1
                    entity.reminderAt != null -> 0
                    else -> 2
                }
            }
                .thenBy { if (it.sortOrder > 0) it.sortOrder else 0 }
                .thenBy { if (it.sortOrder == 0 && it.reminderAt != null) it.reminderAt else Long.MAX_VALUE }
                .thenByDescending { it.createdAt }
                .thenByDescending { it.id }
        )
    }

    fun sortCompleted(items: List<TodoItemEntity>): List<TodoItemEntity> {
        return items.sortedWith(
            compareByDescending<TodoItemEntity> { it.completedAt ?: it.updatedAt }
                .thenByDescending { it.id }
        )
    }
}
