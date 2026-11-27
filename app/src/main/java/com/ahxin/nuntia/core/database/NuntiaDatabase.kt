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
        ReminderLogEntity::class
    ],
    version = 2,
    exportSchema = true
)
@TypeConverters(NuntiaConverters::class)
abstract class NuntiaDatabase : RoomDatabase() {
    abstract fun cronTaskDao(): CronTaskDao
    abstract fun reminderLogDao(): ReminderLogDao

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
    }
}
