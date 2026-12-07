# Nuntia 高可靠调度与断链自愈改造计划（v1.4.0）

> **创建日期**：2026-12-07
> **目标版本**：`v1.3.4`（`versionCode = 8`）→ `v1.4.0`（`versionCode = 9`，中迭代 Minor）
> **基线依据**：实机诊断日志 [nuntia_diagnostics_20261205_231329.txt](../.logs/nuntia_diagnostics_20261205_231329.txt)（Xiaomi 2211133C / Android 16 / 小米 HyperOS，325 条真实记录）与现网调度源码分析。

---

## 一、问题背景与根因汇总

基于 2026-12-02 至 2026-12-05 的实机排查，定位出三类核心可靠性问题：

| 编号 | 现象描述 | 日志实证 | 核心根因 |
| :--- | :--- | :--- | :--- |
| **问题 1** | 关闭「后台常驻守护」后，退后台或被清理即完全不提醒，直至重新操作 | `#325`（`12-02 09:50:33 USER_REQUESTED`，`守护=关`）导致 `10:00` 漏报；重启恢复后因仍 `守护=关`，`10:20`/`10:40` 继续失联无日志 | ① 单槽“接力棒”架构任一棒被 ROM 拦截即全链永久中断；<br>② 关闭守护后失去 `START_STICKY` 自动复活续链能力；<br>③ 无后台周期巡检与 FGS 失败兜底续链。 |
| **问题 2** | 关闭「精确闹钟权限」后提醒严重延迟或直接跳过不响 | `#221`/`#220`（`12-03 15:52:53` 撤权杀进程导致 `16:00` 整批失踪；`16:20` 降级 `setAndAllowWhileIdle` 延迟 `+13m26s` 触发 5 分钟不超发跳过，并阻塞 `16:30` 延迟 `+3m26s`） | ① 撤权时系统强杀进程并清闹钟且不发广播；<br>② 非精确闹钟在 Doze/ROM 下延迟 5–15 分钟，与 5 分钟不超发阈值冲突；<br>③ 权限页/首页 `ON_RESUME` 未主动触发重排。 |
| **问题 3** | 通知/闹钟/悬浮窗/守护均开启，仍出现长时段漏提醒且 0 条 `MISSED` 日志；重开 App 后所有任务卡在「`0 秒后`」，需手动开关任务才恢复 | 导出头（`12-05 23:13:29`）显示 `唤醒API=NONE`、`上次退出=OTHER(系统清理)@12-05 20:30:43`、`电池无限制=关`；`20:30` 至 `23:13` 共 163.5 分钟零触发零 `MISSED` | ① `电池无限制=关` 触发 HyperOS 清理且未拉起 `START_STICKY`；<br>② **核心代码 Bug**：`NuntiaApplication`、`MainActivity`、`ACTION_SYNC_DAEMON`、`HomeViewModel` 均未调用 `rescheduleNext()`，导致重开 App 后闹钟未补挂（`唤醒API=NONE`）、未执行 `MISSED` 巡检；<br>③ `HomeViewModel.formatCountdown()` 将过期负差值 `coerceAtLeast(0L)` 截断为 `0 秒后`；<br>④ 手动 `toggleEnabled(false/true)` 直接覆写 `nextTriggerAt`，抹除了过期痕迹。 |

---

## 二、总体改造原则与合规红线

1. **严守应用商店合规红线**：
   - 严禁声明 `USE_EXACT_ALARM`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`、`AccessibilityService`、`NotificationListenerService` 或后台静音播音等违规保活手段。
2. **接受进程会被杀，把「防断链 + 断链自愈 + 可观测性」做到极致**：
   - 按 **P0 → P1 → P2** 分阶段落地，每阶段均遵循 **先写失败单测（TDD）→ 最小化实现 → 单测全绿**。
3. **数据与构建基线不变**：
   - 保持 `compileSdk = 37`、`targetSdk = 37`、`minSdk = 26`，Room 数据库保持 `version = 2`（无需破坏性迁移）。

---

## 三、P0：全链路自愈闭环与 `MISSED` 审计修复（最高优先级）

> **目标**：彻底根治「重新打开 App 后 `唤醒API=NONE`」「首页所有任务死卡在 `0 秒后`」「长时段断链零 `MISSED` 日志」三大缺陷。

### 3.1 `AlarmScheduler` 并发防抖与多周期过期审计
- **涉及文件**：`app/src/main/java/com/ahxin/nuntia/core/scheduler/AlarmScheduler.kt`、`AlarmRescheduler.kt`
- **改动要点**：
  1. 在 `AlarmScheduler` 内部引入协程 `Mutex`（如 `rescheduleMutex`），避免 `MainActivity`、`ReminderForegroundService`、`HomeViewModel` 短时间并发触发 `rescheduleNext()` 导致重复写入 `MISSED` 日志或竞争注册闹钟。
  2. 新增 `rescheduleIfStaleOrUnregistered(graceMs: Long = 5_000L)` 轻量自愈方法（暴露到 `AlarmRescheduler` 接口）：
     - 若存在已开启任务满足 `nextTriggerAt == null || nextTriggerAt <= now - graceMs`（或 `snoozedUntil <= now - graceMs`），或 `lastRegisteredAlarmApi == null`（进程冷重启后尚未注册过任何闹钟），则自动执行完整 `rescheduleNext()`；否则快速短路返回，零无效开销。
  3. 增强 `MISSED` 巡检日志备注：
     - 当 `nextNormal` 已过期超 5 分钟时，利用 `CronTriggerCalculator` 统计 `nextNormal` 至 `now` 之间估算错过的周期次数（设安全上限如 999 次，避免高频表达式长时间断链阻塞），在 `detailNote` 中明确记录（例：`排程巡检发现自 20:40 起已错过约 8 次提醒（延迟 +2h33m），按不超发策略跳过补发`），让诊断报告清晰反映完整断链时长。

### 3.2 应用启动 / 回到前台 / 守护同步全入口接入自愈
- **涉及文件**：
  - `app/src/main/java/com/ahxin/nuntia/MainActivity.kt`
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/ReminderForegroundService.kt`
- **改动要点**：
  1. **`MainActivity`**：在隐私协议通过后，于首次组合及 `Lifecycle.Event.ON_RESUME` 时异步调用 `alarmRescheduler.rescheduleIfStaleOrUnregistered()`，确保用户无论是否开启常驻守护，只要回到 App 就能立刻补挂闹钟、推进过期任务并记录 `MISSED`。
  2. **`ReminderForegroundService.onHotSyncDaemon()`**：在 `ACTION_SYNC_DAEMON` 路径中，先执行 `alarmScheduler.rescheduleNext(syncDaemonNotification = false)`（仅当队列空闲时），再调用 `settleIfIdle()` 刷新常驻通知，保证通知栏里的「下次：XX」与系统 `AlarmManager` 永远一致，彻底消灭 `唤醒API=NONE`。

### 3.3 `HomeViewModel` 倒计时过期兜底自愈与 UI 防卡死
- **涉及文件**：`app/src/main/java/com/ahxin/nuntia/feature/cron/list/HomeViewModel.kt`
- **改动要点**：
  1. 在 `HomeViewModel` 的 `ticker` / `combine` 流程中监测：若存在已开启任务的 `effectiveNextTriggerAt() != null && effectiveNextTriggerAt() < now - 5_000L`，触发带防抖（如 10 秒冷却）的 `alarmRescheduler.rescheduleIfStaleOrUnregistered()`。
  2. 优化 `HomeViewModel.formatCountdown()`：
     - 当 `targetMillis - nowMillis < -5_000L`（明显超过触发宽限期、正在等待自愈重排）时，返回 `"同步排程中…"` 而非死卡 `"0 秒后"`；
     - `[-5_000L, 0L]` 正常触发缓冲窗口内返回 `"即将触发"` 或 `"0 秒后"`，提升用户体感清晰度。

### 3.4 `TaskRepository.toggleEnabled()` 停用前保留过期 `MISSED` 审计
- **涉及文件**：`app/src/main/java/com/ahxin/nuntia/core/database/TaskRepository.kt`、`di/AppModules.kt`
- **改动要点**：
  - 在 `toggleEnabled(taskId, enabled = false)` 将 `nextTriggerAt` 置 `null` 之前，若原 `task.isEnabled && task.nextTriggerAt != null && TriggerExpiryPolicy.isExpired(task.nextTriggerAt, now)`，先通过 `LogRepository` 补记一条 `MISSED`（`DISPATCH_RESCHEDULE_AUDIT`），防止用户“关了再开”把真实漏报历史抹掉。

### 3.5 P0 单元测试清单（TDD）
- 新增 `HomeCountdownFormatTest`：验证未来时间、0~5s 宽限期、过期超 5s 显示「同步排程中…」、停用/未排程状态。
- 新增 `MissedCycleEstimatorTest`：验证单次过期、跨多周期过期（如每 20 分钟跨越 2.5 小时）、跨免打扰时段过期估算与上限保护。
- 扩展 `AlarmRescheduleSelfHealTest`（纯逻辑策略层单测）：验证过期任务自动补记 `MISSED`、停用前保留 `MISSED`、`lastRegisteredAlarmApi == null` 时触发重排。

---

## 四、P1：多槽滚动预埋闹钟 + 系统级周期巡检看门狗（核心抗断链）

> **目标**：即使在「关闭后台常驻守护」或「未开电池无限制」遭遇偶发广播丢失、进程查杀时，也能大幅降低断链概率，并在断链后由系统通道自动缝合恢复。

### 4.1 多槽滚动预埋闹钟（Multi-Slot Pre-scheduling）
- **涉及文件**：
  - 新增纯逻辑推演器 `app/src/main/java/com/ahxin/nuntia/core/scheduler/AlarmSlotPlanner.kt`
  - 修改 `app/src/main/java/com/ahxin/nuntia/core/scheduler/AlarmScheduler.kt`
- **设计方案**：
  1. 将全局闹钟槽位从 1 个（`9001`）扩展为 **滚动 `MAX_ALARM_SLOTS = 6` 个槽位**（`requestCode = 9001..9006`），测试触发仍独占 `REQUEST_CODE_TEST_ALARM = 9000`（或保持 `9002` 避开冲突，建议统一规划为 `REQUEST_CODE_TEST_ALARM = 9000`，主槽位 `9001..9006`）。
  2. `AlarmSlotPlanner.planUpcomingSlots(tasks, now, zone, policy, maxSlots = 6)`：
     - 使用最小堆 / 多路归并算法，合并所有开启任务的正常周期与有效 Snooze 时间，按时间升序推演出未来**最多 6 个去重（1 秒窗口合并）的全局触发时间戳**；
     - 约束：推演窗口不超过 7 天，避免极端低频任务无意义计算。
  3. 注册与清理规则：
     - 每次 `rescheduleNext()` 时，对新规划的 `slots[0..k-1]` 逐槽调用 `setAlarmClock()`（失权时降级 `setAndAllowWhileIdle()`），并将多余的旧槽位 `[k..MAX_ALARM_SLOTS-1]` 显式 `cancelPendingAlarm()` 清除，确保不残留幽灵闹钟；
     - 在 `AlarmReceiver` 的 `Intent` 中附带 `EXTRA_ALARM_SLOT_INDEX` 便于诊断日志区分“主槽（#0）命中”还是“冗余兜底槽（#1~#5）救场”。
  4. 幂等保障：
     - `ReminderForegroundService.handleDueTrigger()` 已经基于数据库 `nextTriggerAt <= now + DUE_TOLERANCE_MS` 判定到期并在执行前推进下一周期，因此即便多槽在极端情况下重复回调也不会重复响铃。

### 4.2 零依赖系统 `JobScheduler` 周期巡检看门狗（替代重型 WorkManager）
- **选型说明**：Android `minSdk = 26`，原生 `JobScheduler`（API 21+）正是 `WorkManager` 的底层引擎；直接使用原生 `JobService` 具有**零第三方依赖、零 APK 体积增长、零 R8 兼容风险、离线可编译**的优势。
- **涉及文件**：
  - 新增 `app/src/main/java/com/ahxin/nuntia/core/scheduler/ScheduleWatchdogJobService.kt`
  - 新增 `app/src/main/java/com/ahxin/nuntia/core/scheduler/ScheduleWatchdogScheduler.kt`
  - 修改 `app/src/main/AndroidManifest.xml`（注册 `ScheduleWatchdogJobService`，声明 `android:permission="android.permission.BIND_JOB_SERVICE"`）
  - 修改 `app/src/main/java/com/ahxin/nuntia/core/diagnostics/TriggerEnvSnapshot.kt`（新增 `DISPATCH_WATCHDOG_RECOVERY = "WATCHDOG_RECOVERY"` 与 `DELIVERY_WATCHDOG_AUDIT = "JobScheduler(Watchdog)"`）
- **设计方案**：
  1. `ScheduleWatchdogScheduler.sync(hasEnabledTasks: Boolean)`：
     - 当存在开启任务时，通过 `JobScheduler` 注册 `JOB_ID = 9501` 的周期 Job：`setPeriodic(30 * 60 * 1000L, 10 * 60 * 1000L)` + `setPersisted(true)`（已拥有 `RECEIVE_BOOT_COMPLETED` 权限，重启自动恢复），且仅当当前尚未调度同类 Job 时才重新 `schedule()` 防止频繁重置周期；
     - 当所有任务关闭/删除时，主动 `cancel(JOB_ID)`，实现空载零唤醒零耗电。
  2. `ScheduleWatchdogJobService.onStartJob()`：
     - 在 IO 协程中执行巡检：若发现存在过期任务或 `AlarmScheduler.lastRegisteredAlarmApi == null`，立即调用 `alarmScheduler.rescheduleNext()`（并记 `DISPATCH_WATCHDOG_RECOVERY` 标识），若用户开启了常驻守护但服务已死则顺带拉起守护，完成后立即调用 `jobFinished(params, false)` 释放资源。

### 4.3 `AlarmReceiver` 冷启动 FGS 被拦截时的 `goAsync()` 续链兜底
- **涉及文件**：`app/src/main/java/com/ahxin/nuntia/core/scheduler/AlarmReceiver.kt`
- **改动要点**：
  - 当冷启动 `ContextCompat.startForegroundService()` 抛出异常（如 `ForegroundServiceStartNotAllowedException`）时，在现有的 `goAsync()` 块内：
    1. 记录 `FAILED`（`DISPATCH_FGS_BLOCKED`）日志；
    2. **立即调用 `alarmScheduler.rescheduleNext(syncDaemonNotification = false)`**，确保即便本次 FGS 启动被系统拦截，下一棒及多槽闹钟也能在广播 10 秒窗口内完成续订，不因单次拦截导致整条调度链死亡。

### 4.4 P1 单元测试清单（TDD）
- 新增 `AlarmSlotPlannerTest`：
  - 验证多任务合并去重（同一分钟多个任务仅占 1 槽）；
  - 验证高频任务按顺序生成精确 6 个槽位；
  - 验证 Snooze 时间插入排序与免打扰区间自动跳过；
  - 验证无开启任务时返回空列表。
- 扩展 `DiagnosticsReportFormatterTest`：验证 `DISPATCH_WATCHDOG_RECOVERY` 与多槽诊断文案格式化输出正确。

---

## 五、P2：精确闹钟权限恢复闭环与国产 ROM 体验引导

> **目标**：消除撤销/恢复精确闹钟权限时的切换真空期与误杀问题，降低国产 ROM 用户误关关键保护开关的概率。

### 5.1 权限页 & 首页 `ON_RESUME` 权限变更主动重排
- **涉及文件**：
  - `app/src/main/java/com/ahxin/nuntia/feature/settings/PermissionHealthScreen.kt`
  - `app/src/main/java/com/ahxin/nuntia/feature/cron/list/HomeScreen.kt`
  - `app/src/main/java/com/ahxin/nuntia/feature/cron/list/HomeViewModel.kt`
- **改动要点**：
  - 在 `PermissionHealthScreen` 与 `HomeScreen` 的 `ON_RESUME` 中对比上一次的 `exactAlarmGranted`（以及进入前台自愈）：一旦检测到 `exactAlarmGranted` 状态变化（特别是从 `false -> true`），立即主动调用 `alarmRescheduler.rescheduleNext()`，不等静态广播，毫秒级将已注册的 `setAndAllowWhileIdle` 切换回 `setAlarmClock()`。

### 5.2 非精确降级模式动态适配过期不超发阈值
- **涉及文件**：
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/TriggerExpiryPolicy.kt`
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/ReminderForegroundService.kt`
- **改动要点**：
  - 在 `TriggerExpiryPolicy` 新增 `INEXACT_FALLBACK_EXPIRY_THRESHOLD_MS = 15L * 60L * 1000L` 与辅助方法 `thresholdForAlarmApi(actualAlarmApi: String?)`：
    - `setAlarmClock` 精确调度继续保持 **5 分钟** 严格不超发阈值；
    - 当明确处于 `setAndAllowWhileIdle` 非精确降级态时，放宽至 **15 分钟**，避免 Android/HyperOS 批处理延迟（实测 10–14 分钟）把所有降级提醒全部误判为 `MISSED` 跳过。
  - 在 `PermissionHealthScreen` 中，当 `exactAlarmGranted == false` 时，于顶部或条目徽章处明确提示「未开启将延迟 5–15 分钟」引导授权。

### 5.3 国产 ROM 关闭「后台常驻守护」风险确认与保活重点强化
- **涉及文件**：
  - `app/src/main/java/com/ahxin/nuntia/feature/settings/SettingsScreen.kt`
  - `app/src/main/java/com/ahxin/nuntia/core/rom/RomStrategies.kt`
- **改动要点**：
  1. 在 `SettingsScreen` 中，当本机为国产定制 ROM（`romStrategy.isOemCustomized == true`）且用户尝试**关闭「后台常驻守护」**时，弹出简洁的二次确认 `AlertDialog`：
     - 说明关闭守护后在小米/华为/OPPO/vivo 等系统上若未开启「电池无限制 + 自启动」，后台容易被清理导致漏提醒；
     - 提供「仍要关闭」与「保持开启（推荐）」选项。
  2. 在 `RomStrategies`（特别是 `XiaomiRomStrategy`）保活指引文案中，明确区分并高亮**「不想开省电无限制时的最小推荐组合：常驻守护 + 允许自启动 + 最近任务下拉加锁」**，以及解释「开启省电无限制对待机 0 轮询的 Nuntia 几乎不额外耗电」。

### 5.4 P2 单元测试清单（TDD）
- 扩展 `TriggerExpiryPolicyTest`：验证 `thresholdForAlarmApi(API_SET_ALARM_CLOCK) == 5m`、`thresholdForAlarmApi(API_SET_AND_ALLOW_WHILE_IDLE) == 15m`、`null` 默认 5m，以及 13 分 26 秒延迟在降级态不再被误杀。

---

## 六、顺带修复的工程质量项

- **R8 序列化保活补全**：在 `app/src/main/keepRules/rules.keep` 中补充 `com.ahxin.nuntia.core.diagnostics.**$$serializer` 与 `Companion` / `serializer(...)` 保活规则，防止未来扩大 `release.optimization.packageScope` 后 `TriggerEnvSnapshot` 在 Release 包中反序列化异常。

---

## 七、交付与验收门禁清单（遵循 `.docs/code_regular.md`）

1. **文档同步**：
   - 更新 `.docs/PRD_v1.3.md`（或升级为 `.docs/PRD_v1.4.md`）同步多槽预埋、系统 `JobScheduler` 看门狗与全链路自愈机制；
   - 在 `.docs/version_lists.md` 顶部倒序追加 `v1.4.0` 中迭代变更记录；
   - 升级 `app/build.gradle.kts` 中 `versionCode = 9`、`versionName = "1.4.0"`。
2. **注释与代码规范**：
   - 所有新增/重构关键类（`AlarmSlotPlanner`、`ScheduleWatchdogJobService`、`ScheduleWatchdogScheduler` 等）补齐规范中文 KDoc（含 `@description`、`@author Ahxin`、`@date YYYY-MM-DD`）。
3. **测试与打包签名门禁**：
   - `.\gradlew.bat testDebugUnitTest` 全部通过（零错误零告警）；
   - `.\gradlew.bat assembleDebug assembleRelease` 全部通过；
   - 对 `app-debug.apk` 与 `app-release.apk` 执行：
     - `apksigner verify --verbose <apk>` 确认 `Verifies` 且 V1 + V2 + V3 全生效；
     - `aapt2 dump badging <apk>` 确认 `versionCode='9'`、`versionName='1.4.0'` 解析正常。
4. **真机回归验证重点（小米 HyperOS）**：
   - 场景 A：开启任务后手动强杀或清理进程，等待 1 个周期以上后重新打开 App → 验证首页不卡 `0 秒后`、自动补记 `MISSED`、`唤醒API` 自动恢复 `setAlarmClock`；
   - 场景 B：撤销精确闹钟权限再重新开启返回 App → 验证无需手动开关任务即立刻切回 `setAlarmClock`；
   - 场景 C：使用 `adb shell dumpsys alarm` 与 `adb shell dumpsys jobscheduler` 检查 `com.ahxin.nuntia` 已正确挂入多个滚动 `setAlarmClock` 槽位及 `JOB_ID=9501` 周期巡检 Job。
