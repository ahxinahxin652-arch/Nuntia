package com.ahxin.nuntia.core.common.backup

import com.ahxin.nuntia.core.database.CronTaskEntity
import com.ahxin.nuntia.core.database.TodoItemEntity
import com.ahxin.nuntia.core.datastore.UserPreferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 本地 JSON 离线备份与还原序列化管理器。
 *
 * @description 基于 Kotlinx Serialization 将定时任务、待办事项（含子任务清单）与全局偏好序列化为可读 JSON 备份文件，并支持安全反序列化与向前/向后版本兼容（v1/v2），便于纯离线换机迁移。
 * @author Ahxin
 * @date 2026-11-24
 */
class BackupManager {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun exportToJson(
        tasks: List<CronTaskEntity>,
        preferences: UserPreferences,
        nowMillis: Long,
        todos: List<TodoItemEntity> = emptyList()
    ): String {
        val payload = NuntiaBackupPayload(
            schemaVersion = 2,
            exportedAtMillis = nowMillis,
            tasks = tasks.filter { !it.isDeleted }.map { it.toBackupDto() },
            todos = todos.filter { !it.isDeleted }.map { it.toBackupDto() },
            preferences = preferences.toBackupDto()
        )
        return json.encodeToString(payload)
    }

    fun decodeFromJson(rawJson: String): Result<NuntiaBackupPayload> = runCatching {
        val payload = json.decodeFromString<NuntiaBackupPayload>(rawJson)
        if (payload.schemaVersion <= 0) {
            throw IllegalArgumentException("不支持的备份文件版本")
        }
        payload
    }
}
