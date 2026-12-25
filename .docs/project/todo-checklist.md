# 单次待办与子任务域（Todo Checklist）

## 业务职责与边界

- **负责**：单次重要事件提醒与无提醒纯清单管理、内置有序子任务（Checklist）编辑与勾选、按时间紧迫度动态分组（已逾期 / 今天 / 即将到来 / 随时清单 / 已完成）、父子级联完成与基于实体快照的撤销恢复、单次 5 秒测试触发。
- **不负责**：Cron 周期重复排程、稍后提醒（Snooze，待办显式禁用 Snooze）、底层闹钟槽位分配与音震播放实现（复用到 `AlarmScheduler` 与 `AudioVibrationEngine`）。

## 关键入口类与核心数据模型

- **数据层**：
  - `app/src/main/java/com/ahxin/nuntia/core/database/TodoItemEntity.kt`（表 `todo_items`，内含 `@Serializable data class TodoSubtask` 序列化至 `subtasks_json`）
  - `app/src/main/java/com/ahxin/nuntia/core/database/TodoDao.kt`、`TodoRepository.kt`（返回 `SubtaskToggleOutcome`）
- **UI 与状态层**：
  - 列表：`feature/todo/list/TodoScreen.kt` → `TodoViewModel.kt`（`TodoListUiState`、`TodoCardUiModel`、`TodoCardUrgency`、`TodoFilter`、`TodoSectionBucket`（极简三分组：`PINNED` 置顶 / `PENDING` 待完成 / `COMPLETED` 已完成）、`TodoListSorter`、`TodoSnackbarEvent`；卡片严格 `68dp` 单行等高、子任务 `44dp` 单行等高，无提醒待办不显示多余副标题；四态边框区分逾期红 / 今日黄 / 远期淡蓝 / 无提醒灰；跨年提醒采用方案 T2 精简显示 `yyyy年MM月dd日`；三态等高叠层顶栏（多选 `× 已选 N 项` + 垃圾箱 > 搜索胶囊顶栏 > 常态顶栏 + 右上角圆形 `🔍`）零垂直跳动切换；搜索态同时匹配标题与子任务并高亮关键词、命中子任务自动临时展开且命中已完成项自动展开归档区、与筛选胶囊交集过滤、自动禁止卡片拖拽排序且完整支持搜索内多选/置顶/删除与撤销；多选点击勾选热区限定于卡片右侧 1/3 防误触，拖拽落位采用乐观键序 + `@Transaction` 原子事务彻底消除松手闪屏；拖拽排序激活时即时收起所有待办条并锁定禁止展开，开始拖动后永久清空展开态、松手不恢复，同时完整保留仅多选结束后恢复展开态的行为）
  - 编辑：`feature/todo/editor/TodoEditorScreen.kt` → `TodoEditorViewModel.kt`（`TodoEditorUiState`，复用 `feature/cron/editor/ReminderStylePreset`、自研纯表盘 12 小时制与 Google Keep Material 3 Expressive 互联形变「上午 / 下午」开关 `NuntiaTimePickerDialog`（已移除易卡顿闪屏的手动输入模式并紧贴 `280dp` 齐平对齐）、`NuntiaReorderableSubtaskList` 无手柄长按拖拽排序与全站统一软键盘收起基础设施 `NuntiaInputController`，顶栏支持一键置顶切换）

## 核心状态流转与跨组件链路

1. **保存与重排**：`TodoEditorScreen` → `TodoEditorViewModel.save()` → `TodoRepository.saveTodo()`（`enforceConstraints()` 清理空白子任务、按 `reminderAt` 变更推导 `reminderFired`、子任务全满则自动标记完成）→ `TodoDao.insert/update` → 若已完成则 `NotificationHelper.cancelTodoNotifications()` → 跨表清理孤儿音频 → `AlarmRescheduler.rescheduleNext()`。
2. **极简三分组、方案 S1 排序与长按双态交互**：`TodoDao.observeActiveTodos()` + `selectionState` + `TodoViewModel.ticker`（对齐下一整分钟、最近到期时刻或次日 00:00，退后台 5 秒冻结）→ `TodoListUiState`；分组精简为三大分组：`PINNED`（置顶，默认 `pinned_at DESC` 后置顶在上，支持组内拖拽排序）、`PENDING`（待完成，采用方案 S1：有提醒按 `reminderAt ASC` 排前，无提醒随时清单按 `createdAt DESC` 排后，支持组内拖拽固化 `sort_order`）、`COMPLETED`（已完成一体化归档卡，按 `completedAt DESC` 后完成在上，不可拖拽排序但支持长按进入多选批量删除）。分组标题与首条待办间距保持 `4dp`、卡间 `8dp`、组间 `12dp`。
3. **父子级联完成与撤销**：
   - 勾选父待办 / 通知栏「✓ 已完成」/ 模式 B 轻弹窗「✓ 已完成」/ 模式 C 全屏完成 → `TodoRepository.completeTodoAndAllSubtasks()` 将所有子任务一并置为完成、`isCompleted = true`、`reminderFired = true`，取消该待办通知并重排闹钟，同时返回变更前快照供列表页 Snackbar「撤销」（`restoreSnapshot()`）。
   - 勾选单条子任务 → `TodoRepository.toggleSubtask()`：若所有子任务全部勾选，自动将父待办归入 `COMPLETED`；若在已完成待办中取消任意子任务，自动恢复父待办为未完成（且若 `reminderAt > now` 则重置 `reminderFired = false` 重新挂闹钟）。
   - 重开已完成待办 → `TodoRepository.reopenTodo()`：若子任务此前全满，同步全部重置为未完成以避免立刻再次触发全满自动归档。
4. **复用提醒引擎链路**：`AlarmScheduler` 查询 `TodoDao.getPendingReminderTodos()`，取 `effectivePendingTriggerAt()` 汇入 4 槽 `oneShotTriggers`；触发时 `ReminderForegroundService` 立即将 `reminder_fired = 1`（保持 `is_completed = 0` 使未处理项进入 `OVERDUE` 分组），并通过 `TodoItemEntity.toAudioCarrierTask()` 适配 `AudioVibrationEngine`。

## 特殊约束、边界条件与耦合点

- **默认强闹钟形态**：`TodoItemEntity` 与 `TodoEditorUiState` 默认开启单次提醒且预设为强闹钟（`RepeatMode.INFINITE`、`ReminderUiMode.FULLSCREEN_FLASH`、`AudioChannel.ALARM`、`BuiltInSound.ALARM_BELL`、`bypassDnd = true`），区别于 Cron 任务默认轻弹窗。
- **`reminder_fired` 与 `is_completed` 状态分离**：单次待办到点触发或过期漏响后仅置 `reminder_fired = true`（不再重复入闹钟槽），绝不自动置 `is_completed = true`；强闹钟超时停止时会额外留存一条带「✓ 已完成」按钮的通知横幅，直至用户显式完成。
- **待办不走免打扰前移推演**：与 Cron 不同，待办单次时间戳本身不改写；若 `bypassDnd = false` 且触发瞬间处于全局暂停或睡眠免打扰，`ReminderForegroundService` 直接降级为带「✓ 已完成」按钮的留存通知并记 `DEGRADED`。
- **待办无 Snooze 且通知/弹窗交互专化**：`toAudioCarrierTask()` 写死 `maxSnoozeCount = 0`；模式 B 轻弹窗在传入 `onCompleteAction` 时禁用整卡轻触关闭，仅允许点击胶囊按钮「✓ 已完成」；模式 C 全屏实体音量键统一静音；通知 Tag 使用 `nuntia_todo_<id>` 与 `nuntia_task_<id>` 隔离。
- **DatePicker 时区合成**：`TodoEditorViewModel.updateDateFromUtcPicker()` 将 Material 3 DatePicker 返回的 UTC 零点毫秒按 `ZoneOffset.UTC` 提取 `LocalDate`，再与当前本地 `LocalTime` 及 `clock.currentZoneId()` 合成，修改日期逻辑时注意避免本地时区偏移一天。
- **日志外键解耦**：写待办触发日志时 `ReminderLogEntity.taskId` 必须为 `null`，业务主键记在 `todo_id`、`source_type = TODO_ITEM`，标题自动加 `[待办] ` 前缀。

## 待人工确认

1. `todo_items.sort_order` 已建列并在 DAO 查询排序，当前尚未暴露手工排序功能，是否作为后续版本拖拽排序预留？
2. 当用户在 `TodoEditorScreen` 修改一个**已逾期**待办的其他字段（不改 `reminderAt`）并保存时，当前按 `existing.reminderFired` 保持已触发状态不再重响，是否符合预期？
