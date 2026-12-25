# 周期定时任务域（Cron Tasks）

## 业务职责与边界

- **负责**：5 位 Unix Cron 表达式解析/校验/中文语义描述、未来触发点推演（叠加全局睡眠免打扰与全局临时暂停）、周期任务增删改查/启停/单次跳过（`skipNext`）、三档提醒形态联动配置、首页分钟级倒计时展示与 5 秒测试触发、JSON 备份与还原总入口（托管在 `TaskRepository`）。
- **不负责**：系统 `AlarmManager` 槽位注册与自愈（交由 `AlarmRescheduler`）、提醒到点后的音震播报与三态 UI 呈递（交由 `ReminderForegroundService`）、单次待办事项的独立 CRUD（交由 `TodoRepository`）。

## 关键入口类与核心数据模型

- **Cron 引擎**：
  - `app/src/main/java/com/ahxin/nuntia/core/cron/CronParser.kt`（严格 5 位解析 + `normalizeToFiveField` 兼容剥离旧 6 位秒位）
  - `app/src/main/java/com/ahxin/nuntia/core/cron/CronExpression.kt`（`CronExpression`，按月/日/时/分跃迁，最多前瞻 4 年覆盖闰年）
  - `app/src/main/java/com/ahxin/nuntia/core/cron/CronValidator.kt`（`CronValidationResult.Valid` / `SyntaxError`，固定生成 5 次预览）
  - `app/src/main/java/com/ahxin/nuntia/core/cron/CronTriggerCalculator.kt`（`ScheduleWindowPolicy`，合并暂停、免打扰、`skipNext` 与防早醒锚点）
  - `app/src/main/java/com/ahxin/nuntia/core/cron/CronDescriber.kt` / `CronTemplates.kt`（`CronPresetTemplate`、`QuickBuildCronTemplate`，内置四类高频快捷构建规则）
- **数据层**：
  - `app/src/main/java/com/ahxin/nuntia/core/database/CronTaskEntity.kt`（表 `cron_tasks`，唯一索引 `uuid`，联合索引 `is_enabled, is_deleted`）
  - `app/src/main/java/com/ahxin/nuntia/core/database/CronTaskDao.kt`、`TaskRepository.kt`、`Enums.kt`
- **UI 与状态层**：
  - 列表：`feature/cron/list/HomeScreen.kt` → `HomeViewModel.kt`（`HomeUiState`、`HomeTaskUiModel`；任务卡片左滑揭示纯净执行频率面板，去除多余「触发频率」说明标签，含逗号的复合频率按逗号拆为两行呈现）
  - 编辑：`feature/cron/editor/TaskEditorScreen.kt` → `TaskEditorViewModel.kt`（`TaskEditorUiState`、`ReminderStylePreset`）

## 核心状态流转与跨组件链路

1. **创建/编辑保存**：`TaskEditorScreen` → `TaskEditorViewModel.save()` → `TaskRepository.saveTask()`（规范 5 位 Cron → `CronValidator` → `enforceConstraints()` → `CronTriggerCalculator.computeNextTriggerMillis()`）→ `CronTaskDao.insert/update` → 联合清理 `cron_tasks` + `todo_items` 孤儿音频 → `AlarmRescheduler.rescheduleNext()`。
2. **首页列表与倒计时**：`CronTaskDao.observeActiveTasks()` + `UserPreferencesRepository.preferencesFlow` + `HomeViewModel.ticker`（整分钟边界对齐冷流，后台 5 秒冻结）→ `HomeUiState`；若前台检测到启用任务落后超 `5s` 宽限期，防抖 `10s` 调用 `AlarmRescheduler.rescheduleIfStaleOrUnregistered()`。
3. **停用 / 全局重算**：`HomeViewModel.toggleEnabled(false)` 或 `setGlobalPauseMinutes()` → `TaskRepository` 先通过 `ScheduleSelfHealPolicy.buildPendingMissedAudits()` 补记已过期 `MISSED` 日志，再更新 `next_trigger_at` 并驱动 `AlarmRescheduler.rescheduleNext()`。
4. **JSON 备份/恢复**：`SettingsViewModel` → `TaskRepository.exportBackupJson()` / `importBackupJson()`（按 `uuid` 幂等覆盖 `cron_tasks` 与 `todo_items`，恢复偏好后触发 `recalculateAllAndReschedule()`）。

## 特殊约束、边界条件与耦合点

- **重复模式 × 界面形态硬约束**：`CronTaskEntity.enforceConstraints()` 与 `TaskEditorViewModel` 强制 `INFINITE` 只能绑定 `FULLSCREEN_FLASH`，`FINITE` 禁止绑定 `FULLSCREEN_FLASH`（自动回落 `TRANSIENT_OVERLAY`）。
- **日与星期同时指定语义**：`CronExpression.matchesDay()` 在 `rawDayOfMonth` 和 `rawDayOfWeek` 均非 `*`/`?` 时采用 **AND（交集）** 而非标准 Vixie Cron 的 OR。
- **防同分钟重复触发**：闹钟续订时必须向 `computeNextTriggerMillis()` 传入 `scheduledAtMillis`，锚点取 `maxOf(nowMillis, scheduledAtMillis, globalPauseUntilMillis)`，否则系统提前几百毫秒唤醒会重复算出同一分钟。
- **免打扰快进上限**：`CronTriggerCalculator` 跳过免打扰最多迭代 `512` 次（`MAX_DND_SKIP_ITERATIONS`），采用 `jumpToJustBeforeDndEnd()` 快进避免逐分钟空转；若表达式完全落在免打扰时段内将返回 `null`。
- **历史兼容与固定字段**：`useAlarmClock` 在 `enforceConstraints()` 与编辑器保存时被强行固定为 `true`；删除一律走软删除（`is_deleted = 1`）并清空排程与 Snooze。
- **边界差异**：`CronTaskEntity.enforceConstraints()` 允许 `maxSnoozeCount` 为 `0..10`，但 `TaskEditorViewModel.setMaxSnoozeCount()` 将界面范围限制在 `0..5`。
- **双表耦合**：`TaskRepository` 同时注入 `TodoDao`，用于跨表孤儿音频回收（`cleanupOrphanAudio`）与全量 JSON 备份导入导出。

## 待人工确认

1. `CronExpression.matchesDay()` 对「日 + 周」同时指定采用 AND 逻辑是有意设计，还是未来需要兼容标准 Vixie Cron 的 OR 语义？
2. `cron_tasks.sort_order` 与软删除记录（`is_deleted = 1`）目前无手动排序 UI 与物理清理机制，是否仅作为多端同步/未来排序预留字段？
3. `CronTaskEntity.useAlarmClock` 已固定为 `true`，是否计划后续迁移废弃该列，还是保留以备低优先级省电调度需求？
