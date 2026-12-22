# Nuntia 产品需求与技术设计文档（PRD V1.5）

> **版本说明（V1.5 修订）**：在 V1.4「4 槽滚动预埋 + `JobScheduler` 看门狗 + 全入口自愈」基础上，聚焦**唤醒冷启动零空窗、并发执行令牌确定性、多模态感官必达与跨重启防折叠**，全面加固端到端提醒成功率：
> 1. **零空窗冷启动 WakeLock 交接与 `startForeground` 拒绝安全兜底（`AlarmWakeLockBridge` + `FallbackReminderDeliverer`）**：消除 `AlarmReceiver` 异步启动 `ReminderForegroundService` 后的系统广播锁释放真空期；当首次 `startForeground()` 被系统拒绝时，立即切换至有声震动保底横幅与 4 槽续链并安全退服，彻底杜绝 5 秒超时崩溃；
> 2. **两阶段执行令牌状态机与模式 C 广播动作防僵死（`ReminderQueueManager` + `ReminderActionReceiver`）**：每次出队分配唯一单调 `token` 与两阶段完成认领锁，配合轻弹窗一次性点击守卫与结构化定时子协程，彻底根治并发重入吞队列任务；模式 C 通知栏按钮全面改走 `PendingIntent.getBroadcast()`，第一时间清理 `1002` 常驻通知并支持进程死后冷态 Snooze 重排，同时消除无全屏权限时的单次触发双日志；
> 3. **跨进程重启实测清旧防折叠通知（`NotificationIdRegistry` + `NotificationHelper`）**：引入时间片动态起始种子与任务专属恒定 Tag（`nuntia_task_<id>`），发横幅前直接通过 `NotificationManager.activeNotifications` 实测清理同任务跨重启残留旧条并执行 ROM 缓冲，杜绝进程查杀重启后 ID 归零碰撞吞横幅或跨任务覆盖；
> 4. **音频完整度防截断、流失败自动回退与系统音量诊断（`AudioVibrationEngine` + `TriggerEnvSnapshot`）**：按内置 WAV 真实时长（如 750ms 风铃 / 650ms 叮咚）动态计算 `SoundPool` 尾音与连播间隔，检测 `SoundPool.play() == 0` 无缝回退 `MediaPlayer`，并在诊断快照新增实时响铃模式与闹钟/通知/媒体流音量百分比采集；
> 5. **悬浮窗受限降级横幅留存与窗口异常精细诊断（`OverlayPopupManager`）**：安全输入或无悬浮窗权限降级横幅取消 3 秒自动撤回（留存状态栏防无痕漏看），并精确区分权限受限与窗口挂载异常类名（`OverlayError:<ClassName>`）。

---

## 一、产品概述与版本规划

### 1.1 产品定位
- **产品名称**：Nuntia（包名：`com.ahxin.nuntia`）
- **核心定位**：面向效率人群与健康节律管理者的**本地离线精准定时提醒工具**。提供标准 5 位 Cron 周期调度、常驻后台高可靠守护、多槽自愈调度与多模态必达提醒体验。
- **分发目标**：**面向 Google Play 及国内主流应用商店上架**（权限、前台服务声明、合规电池引导与隐私流程严格遵循商店政策）。

### 1.2 版本演进路线
- **V1.0–V1.5（当前核心 Cron 提醒、高可靠自愈与必达触达引擎）**：5 位标准 Cron + 5 秒测试触发；常驻后台守护服务（`Nuntia 后台运行中`）；4 槽滚动预埋 `setAlarmClock()` 穿透唤醒；跨组件零空窗 `WakeLock` 接力；原生 `JobScheduler` 30 分钟看门狗；FGS 不可用时的有声震动保底横幅与续链；两阶段令牌并发队列；极简原生 View 轻弹窗；跨重启 `activeNotifications` 防折叠横幅引擎；ROM 分层适配策略；三态提醒与广播级 Snooze；自定义环形睡眠免打扰；含流音量的周期级触发日志诊断；JSON 离线备份。
- **V2.0（预留扩展）**：待办（Todo），复用 V1.x 核心调度（当前中置 Tab 展示极简「即将上线」占位页）。
- **V3.0（预留扩展）**：本地 Markdown 笔记与 Room FTS 全文检索。

---

## 二、工程基线与 ROM 策略架构

### 2.1 工程基线
- `minSdk = 26`（Android 8.0+ 全版本兼容）、`compileSdk = 37`、`targetSdk = 37`、`JVM_11`、`Kotlin 2.2` + `Jetpack Compose` + `Material 3` + `Room (KSP)` + `DataStore` + `Koin`。
- 单模块 `:app` 按 Clean Architecture 严格分包，`core/rom/` 承载厂商策略适配层，零第三方后台调度依赖（原生 `AlarmManager` + `JobScheduler`）。

### 2.2 ROM 分层适配策略模式（`core/rom`）
通过 `RomDetector` 识别当前设备厂商并由 `RomStrategyProvider` 提供对应 `RomCompatStrategy` 实现：
- **`AospStandardStrategy`（原生 Android / Pixel / 三星 / 其他标准机型）**：执行最精简标准 Android 路径（`cancelBeforeRepostDelayMs = 0ms`，不展示冗余国产 ROM 弹窗）。
- **`XiaomiRomStrategy`（小米 / 红米 / POCO — HyperOS / MIUI）**
- **`HuaweiHonorRomStrategy`（华为 / 荣耀 — HarmonyOS / EMUI / MagicOS）**
- **`OppoFamilyRomStrategy`（OPPO / 一加 / realme — ColorOS）**
- **`VivoFamilyRomStrategy`（vivo / iQOO — OriginOS / FuntouchOS）**

国产魔改 ROM 策略自动启用以下适配能力：
1. **跨重启 SystemUI 防合并延迟**：基于 `activeNotifications` + `nuntia_task_<id>` Tag 清理旧通知后等待 `80ms`，再以时间片动态种子递增 ID 发布新横幅通知；
2. **强可靠 4 槽唤醒与关闭守护风险确认**：统一使用 `setAlarmClock()` 穿透后台冻结，在设置页尝试关闭「后台常驻守护」时弹出二次确认防止误关；
3. **精准保活指引与手动核验闭环**：权限体检页覆盖 7 项核心权限（含国产 ROM「允许应用自启动」与「后台弹出界面」跳转后返回轻确认）。

---

## 三、核心功能、高可靠自愈与必达触达引擎规范

### 3.1 5 位 Cron 调度、4 槽滚动预埋与断链自愈
- **5 位标准 Unix Cron（`分 时 日 月 周`）**：最小周期 1 分钟，平滑兼容历史 6 位表达式；保留「5 秒后测试触发」（独占 `requestCode = 9000`）。
- **4 槽滚动预埋与强制重挂防空转（`AlarmSlotPlanner` + `AlarmScheduler`）**：
  - 每次重排以最小堆多路归并所有开启任务的正常周期与有效 Snooze，规划未来最多 **4 个升序去重（1 秒窗口合并）时间戳**，注册至槽位 `9001..9004`（共享 `showIntent = 9100`），多余旧槽显式取消；
  - 仅在全部规划槽位均成功注册后才缓存 `(slots, exactGranted)` 执行差量跳过；收到闹钟广播消费槽位、系统事件恢复、触发自愈或首槽已到达（`<= now`）时强制绕过差量缓存并以最小未来偏移（`+250ms`）重挂；
  - `Intent` 透传 `EXTRA_ALARM_SLOT_INDEX`，在诊断日志中标识「主槽 `#0`」或「兜底槽 `#1~#3`」。
- **全入口轻量自愈与冷启降级保护（`ScheduleSelfHealPolicy` + `TriggerExpiryPolicy`）**：
  - 内部以协程 `Mutex` 串行化重排，快速检测 5 类异常，健康态直接短路零开销；
  - 动态不超发阈值：`setAlarmClock` 保持 **5 分钟**，`setAndAllowWhileIdle` 非精确降级态放宽至 **15 分钟**（冷重启 `lastRegisteredAlarmApi == null` 时结合实时 `canScheduleExactAlarms()` 兜底推断，杜绝误判跳过在途降级任务）；超阈值跳过并由 `MissedCycleEstimator` 估算错过周期数（上限 999）记 `MISSED`。
- **原生 `JobScheduler` 周期看门狗（`ScheduleWatchdogScheduler` / `ScheduleWatchdogJobService`）**：
  - 存在开启任务时注册 `JOB_ID = 9501`（30 分钟周期、10 分钟弹性窗口、`setPersisted(true)`），空载自动取消；进程内直接补挂 4 槽并记 `WATCHDOG_RECOVERY`。
- **零空窗唤醒接力、两阶段令牌队列与 FGS 不可用有声保底**：
  - **热分发优先 + 冷启零空窗接力**：守护存活时进程内热调用；冷启动时由 `AlarmWakeLockBridge` 先持 15s 交接锁再调用 `startForegroundService()`，待服务获取自身 `WakeLock` 后无缝释放；
  - **两阶段令牌队列（`ReminderQueueManager`）**：为每次活跃执行分配唯一单调 `token`，通过 `tryClaimActiveCompletion` → `completeClaimedAndPollNext` 保证单条提醒最多推进一次队列，绝不误取消下一条排队任务；
  - **FGS 不可用有声保底（`FallbackReminderDeliverer`）**：无论是 `startForegroundService()` 抛异常还是首次 `startForeground()` 被系统拒绝，均先推进到期周期、联动通话避让触发震动并通过独立有声渠道 `nuntia_fallback_alert_v2` 发送保底横幅，随后强制重挂 4 槽续链。

### 3.2 极简低功耗原生 View 轻弹窗（模式 B）
- 纯原生轻量 Android View 挂载至 `WindowManager`（200ms 淡入 / 180ms 淡出，`AtomicBoolean` 一次性点击守卫 + 结构化定时淡出子协程）；
- 锁屏/息屏态、无悬浮窗权限或系统安全窗口限制/挂载异常时，无缝降级为**留存状态栏的顶部横幅通知（`timeoutAfterMs = null`，不 3 秒自毁）**，并在诊断日志中精确区分 `OverlayDegraded` 与 `OverlayError:<ExceptionClass>`。

### 3.3 全机型兼容底层通知模块（跨重启防折叠）
- 4 个版本化独立渠道（`nuntia_daemon_v2` / `nuntia_reminder_popup_v2` / `nuntia_fullscreen_v2` / `nuntia_fallback_alert_v2`）+ 分组隔离；
- 结合 `NotificationManager.activeNotifications` + 恒定任务 Tag（`nuntia_task_<id>`）+ 时间片动态起始种子递增 ID + ROM 缓冲间隔，跨进程查杀重启依然 100% 清旧弹新且不覆盖其他任务未读通知。

### 3.4 模式 C（锁屏全屏强提醒）、广播级操作与音频完整度
- 模式 C 通知栏「关闭提醒 / 稍后提醒」按钮通过 `PendingIntent.getBroadcast()` 交由 `ReminderActionReceiver` 处理，第一时间清理 `1002` 常驻通知防止僵尸通知卡死，并支持进程重建后的冷态 Snooze 排程；无全屏权限降级备注合并至单条最终日志，避免单次触发双日志；
- `AudioVibrationEngine` 按内置音效真实时长（如 750ms 风铃 / 650ms 叮咚）控制 `SoundPool` 尾音等待与连播间隔，流分配失败（`streamId == 0`）无缝回退 `MediaPlayer`，配合 35s 音频硬超时 + 45s 服务看门狗确保永不挂死。

---

## 四、本地数据、诊断日志、R8 与合规权限

- Room 数据库保持 `version = 2`（无破坏性迁移）：`reminder_logs.env_snapshot` 在向后兼容基础上补充记录触发时刻实时响铃模式与闹钟/通知/媒体流音量百分比（`ringerMode` / `alarmVolumePercent` / `notifVolumePercent` / `mediaVolumePercent`）；`rules.keep` 完整保活 `backup.**` 与 `diagnostics.**` 序列化器。
- 诊断报告支持导出完整 UTF-8 `.txt` 文件（`FileProvider` 分享 + SAF 保存）。
- 严格遵守上架合规红线：仅声明 `POST_NOTIFICATIONS`、`SCHEDULE_EXACT_ALARM`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`SYSTEM_ALERT_WINDOW`、`USE_FULL_SCREEN_INTENT`、`WAKE_LOCK`、`VIBRATE`、`RECEIVE_BOOT_COMPLETED`；严禁 `USE_EXACT_ALARM` 与 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`。
