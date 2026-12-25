# 全局调度、看门狗与自愈域（Scheduler Engine）

## 业务职责与边界

- **负责**：将所有启用中的 Cron 周期任务（含有效 Snooze）与待触发单次待办统一归并为全局最多 4 个 `AlarmManager` 滚动槽位；处理冷/热闹钟分发、零空窗 WakeLock 交接、前台服务被拦截时的保底触达与续链、系统事件（重启/改时区/更新/授权变更）恢复、30 分钟原生 `JobScheduler` 看门狗自愈、动态过期不超发审计（`MISSED`）、Snooze 60 秒合并去重以及并发提醒优先级队列仲裁。
- **不负责**：Cron 表达式语法解析（`core/cron`）、具体音频播放与 UI 渲染（`core/audio` 与 `feature/cron/reminder`）、持久化数据模型编辑（`core/database`）。

## 关键入口类与核心数据模型

- **调度与槽位**：
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/AlarmRescheduler.kt`（对上层暴露的调度抽象接口）
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/AlarmScheduler.kt`（4 槽滚动注册、协程 `Mutex` 串行重排、差量跳过缓存）
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/AlarmSlotPlanner.kt`（最小堆多路归并，最多 `4` 槽、`1s` 批次去重、除首槽外 `7d` 前瞻窗口）
- **唤醒接收与保底**：
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/AlarmReceiver.kt`（静态注册广播，优先热分发，冷启动经 `AlarmWakeLockBridge` 拉 FGS）
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/AlarmWakeLockBridge.kt`（`15s` 超时过渡锁）
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/FallbackReminderDeliverer.kt`（FGS 不可用时推进周期 + 通话避让 + 有声横幅 + 强制续链）
- **恢复与看门狗**：
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/SystemBootReceiver.kt`（监听 `BOOT_COMPLETED` / `TIME_SET` / `TIMEZONE_CHANGED` / `MY_PACKAGE_REPLACED` / `SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED`）
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/ScheduleWatchdogScheduler.kt` & `ScheduleWatchdogJobService.kt`（`JOB_ID = 9501`，`30m` 周期 + `10m` 弹性 + `setPersisted(true)`）
- **纯策略与并发队列**：
  - `ScheduleSelfHealPolicy.kt`（`SelfHealReason`、`TaskScheduleAction`、`PendingMissedAudit`）
  - `TriggerExpiryPolicy.kt`、`MissedCycleEstimator.kt`、`SnoozePolicy.kt`（`SnoozeDecision`）
  - `ReminderQueueManager.kt`（`QueuedReminder`、`ActiveExecutionLease`、`QueueEnqueueDecision`）

## 核心状态流转与跨组件链路

1. **多槽滚动注册**：数据变更 / 触发续订 / 自愈 → `AlarmScheduler.rescheduleNext()`（`rescheduleMutex` 加锁）→ 逐条分类过期项（写 `MISSED` 并推进）与在途项（原样保留）→ `AlarmSlotPlanner.planUpcomingSlots()` 产出最多 4 个时间戳 → 按 `canScheduleExactAlarms()` 注册 `setAlarmClock()`（精确）或 `setAndAllowWhileIdle()`（非精确降级）到 `requestCode 9001..9004`，取消多余槽位 → 同步 `ScheduleWatchdogScheduler.sync()` 与守护通知。
2. **闹钟唤醒链路**：
   - `AlarmReceiver.onReceive()` → 先调 `alarmScheduler.onAlarmSlotConsumed()` 失效差量缓存 → 若进程内存活则热调 `ReminderForegroundService.dispatchAlarmIfAlive()`（零冷启动、零后台 FGS 异常）。
   - 若服务未存活：先持 `AlarmWakeLockBridge` → `startForegroundService(ACTION_TRIGGER_DUE)`；若抛出异常（Android 12+ 后台限制等），在 `goAsync()` 窗口调用 `FallbackReminderDeliverer.deliverWhenFgsUnavailable()` 完成续订、有声保底横幅与 4 槽续链。
3. **先续订后执行**：`ReminderForegroundService.handleDueTrigger()` 找出 `<= now + 1500ms` 的到期项 → 先更新数据库 `next_trigger_at` / `snoozed_until` / `reminder_fired` → 过滤超阈值过期项写 `MISSED` → 立即 `alarmScheduler.rescheduleNext(forceReregister = true)` → 按优先级排序（`FULLSCREEN_FLASH > TRANSIENT_OVERLAY > NONE`）送入 `ReminderQueueManager`。
4. **多入口自愈**：`MainActivity.ON_RESUME`、`HomeViewModel` 前台时钟、`ReminderForegroundService` 冷同步与 `ScheduleWatchdogJobService` 均调用 `AlarmScheduler.rescheduleIfStaleOrUnregistered()`，由 `ScheduleSelfHealPolicy` 判定是否需强制重排。

## 特殊约束、边界条件与耦合点

- **动态过期不超发阈值**：`TriggerExpiryPolicy` 在精确闹钟态为 **5 分钟**，在非精确降级态（`setAndAllowWhileIdle`）放宽至 **15 分钟**；进程冷重启后 `lastRegisteredAlarmApi == null` 时必须结合实时 `canScheduleExactAlarms()` 推断有效 API，防止误按 5 分钟提前判过期。
- **在途任务保护与差量缓存**：`ScheduleSelfHealPolicy.classifyTriggerTimestamp()` 对 `0 ~ 过期阈值` 内的在途任务返回 `KEEP_IN_FLIGHT_OR_DUE` 绝不静默跳过；`AlarmScheduler` 仅在所有规划槽位都注册成功时写入 `lastRegisteredSlots`，且首槽 `<= nowMillis` 或自愈/强制重排时绕过差量跳过，实际注册给 OS 的时间钳位至 `maxOf(triggerAtMillis, now + 250ms)`。
- **槽位 RequestCode 约定**：`9000` 专供 5 秒测试闹钟（不触发 `onAlarmSlotConsumed` 也不影响主排程），`9001..9004` 为主/兜底 4 槽，`9100` 为 `setAlarmClock` 的 `showIntent`。
- **令牌两阶段队列认领**：`ReminderQueueManager` 为每次执行分配递增 `token`，结束前须经 `tryClaimActiveCompletion(expectedToken)` 原子认领、再 `completeClaimedAndPollNext(claimedToken)` 推进，杜绝轻触关闭/超时/音频结束并发重入误杀下一条任务；模式 C 活跃期间新到模式 A/B 降级为通知横幅，新到模式 C 排队。
- **Snooze 60 秒合并**：`SnoozePolicy` 在目标时间与 `nextNormalTriggerAt` 相差 `<= 60s` 时自动吸收合并（`snoozedUntilMillis = null` 但 `snoozeCount + 1`）。

## 待人工确认

1. `AlarmScheduler.lastRegisteredAlarmApi` 存放在伴生对象内存中，进程被杀冷重启后变为 `null`，会触发一次 `UNREGISTERED_ALARM_API` 自愈重排；这是预期的主动兜底，还是希望持久化上次注册 API 以减少重启后的重复注册？
2. `AlarmSlotPlanner` 当前固定为最多 `4` 槽 + `7` 天前瞻窗口，是否需按 ROM 厂商动态调整槽位数（如针对某些限制闹钟配额的 ROM）？
