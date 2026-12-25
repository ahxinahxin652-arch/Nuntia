package com.ahxin.nuntia.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Nuntia 本地 Room SQLite 数据库定义。
 *
 * @description 托管任务表与触发日志表，导出 Schema 并提供平滑迁移策略以支持历史数据无损升级及未来模块扩展。
 * @author Ahxin
 * @date 2026-11-24
 */
@Database(
    entities = [
        CronTaskEntity::class,
        ReminderLogEntity::class,
        TodoItemEntity::class
    ],
    version = 5,
    exportSchema = true
)
@TypeConverters(NuntiaConverters::class)
abstract class NuntiaDatabase : RoomDatabase() {
    abstract fun cronTaskDao(): CronTaskDao
    abstract fun reminderLogDao(): ReminderLogDao
    abstract fun todoDao(): TodoDao

    companion object {
        const val DATABASE_NAME = "nuntia.db"

        /**
         * v1 -> v2：为 reminder_logs 新增 env_snapshot 列，记录触发瞬间的精确系统权限与应用状态快照。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reminder_logs ADD COLUMN env_snapshot TEXT")
            }
        }

        /**
         * v2 -> v3：新增待办事项表 todo_items（含唯一 uuid 与完成态索引），并为 reminder_logs 扩展 todo_id 与 source_type 列以解耦 Cron 外键约束。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `todo_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `uuid` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtasks_json` TEXT NOT NULL,
                        `reminder_at` INTEGER,
                        `reminder_fired` INTEGER NOT NULL,
                        `bypass_dnd` INTEGER NOT NULL,
                        `repeat_mode` TEXT NOT NULL,
                        `repeat_count` INTEGER NOT NULL,
                        `repeat_interval_ms` INTEGER NOT NULL,
                        `audio_type` TEXT NOT NULL,
                        `audio_uri` TEXT,
                        `audio_channel` TEXT NOT NULL,
                        `volume_ratio` REAL NOT NULL,
                        `fade_in_ms` INTEGER NOT NULL,
                        `vibrate_enabled` INTEGER NOT NULL,
                        `vibration_pattern` TEXT NOT NULL,
                        `ui_mode` TEXT NOT NULL,
                        `show_silent_notification` INTEGER NOT NULL,
                        `popup_dismiss_mode` TEXT NOT NULL,
                        `popup_duration_ms` INTEGER NOT NULL,
                        `auto_stop_timeout_ms` INTEGER NOT NULL,
                        `is_completed` INTEGER NOT NULL,
                        `completed_at` INTEGER,
                        `sort_order` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        `is_deleted` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_todo_items_uuid` ON `todo_items` (`uuid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_todo_items_is_completed_is_deleted` ON `todo_items` (`is_completed`, `is_deleted`)")
                db.execSQL("ALTER TABLE `reminder_logs` ADD COLUMN `todo_id` INTEGER")
                db.execSQL("ALTER TABLE `reminder_logs` ADD COLUMN `source_type` TEXT NOT NULL DEFAULT 'CRON_TASK'")
            }
        }

        /**
         * v3 -> v4：为 todo_items 新增 is_pinned 置顶固定标记列（默认 0，无损升级）。
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `todo_items` ADD COLUMN `is_pinned` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v4 -> v5：为 todo_items 新增 pinned_at 置顶时间戳列，支持置顶分组默认按后置顶在上排序（无损升级）。
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `todo_items` ADD COLUMN `pinned_at` INTEGER")
            }
        }
    }
}
