package com.ahxin.nuntia.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 提醒触发历史与延迟诊断日志实体表（`reminder_logs`）。
 *
 * @description 记录每次触发的计划时间、实际时间、耗时延迟与执行结果，并冗余任务标题快照防止任务改名或清理后日志失真。
 * @author Ahxin
 * @date 2026-11-24
 */
@Entity(
    tableName = "reminder_logs",
    foreignKeys = [
        ForeignKey(
            entity = CronTaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["task_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["task_id"]),
        Index(value = ["triggered_at"])
    ]
)
data class ReminderLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "task_id")
    val taskId: Long?,

    @ColumnInfo(name = "task_title_snapshot")
    val taskTitleSnapshot: String,

    @ColumnInfo(name = "scheduled_at")
    val scheduledAt: Long,

    @ColumnInfo(name = "triggered_at")
    val triggeredAt: Long,

    @ColumnInfo(name = "result")
    val result: ReminderLogResult,

    @ColumnInfo(name = "detail_note")
    val detailNote: String? = null,

    @ColumnInfo(name = "env_snapshot")
    val envSnapshot: String? = null,

    @ColumnInfo(name = "todo_id")
    val todoId: Long? = null,

    @ColumnInfo(name = "source_type", defaultValue = "'CRON_TASK'")
    val sourceType: ReminderSourceType = ReminderSourceType.CRON_TASK
) {
    val delayMs: Long
        get() = (triggeredAt - scheduledAt).coerceAtLeast(0L)
}
