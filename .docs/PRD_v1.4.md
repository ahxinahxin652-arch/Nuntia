# Nuntia 产品需求与技术设计文档（PRD V1.4）

> **版本说明（V1.4 修订）**：在 V1.3 全量 `setAlarmClock()`、极简原生轻弹窗与 ROM 分层适配基础上，面向国产 ROM（小米 HyperOS 等）长时段后台清理、权限撤回切换及冷启动受限场景，全面升级**高可靠调度与断链自愈架构**：
> 1. **4 槽滚动预埋闹钟（`AlarmSlotPlanner` + `AlarmScheduler`）**：最小堆多路归并预埋未来最多 4 个去重触发槽位（`9001..9004`，测试触发迁至 `9000`），配合差量跳过减少无意义 IPC，单棒偶发丢失不再全链死亡，并显著缓解非精确降级模式的跨任务队头阻塞；
> 2. **全链路自愈闭环与周期级 `MISSED` 审计（`ScheduleSelfHealPolicy` + `MissedCycleEstimator`）**：`MainActivity`（`ON_RESUME`）、`ReminderForegroundService`（`ACTION_SYNC_DAEMON`）、`HomeViewModel`（10s 防抖）全入口接入 Mutex 串行轻量自愈，彻底根治冷重启后 `唤醒API=NONE` 与首页死卡「`0 秒后`」；保护 `0~阈值` 在途任务不被重排静默吞掉；手动停用/重算前保留过期 `MISSED` 审计并估算跨越周期数；
> 3. **零依赖原生 `JobScheduler` 看门狗 + FGS 被拦截通知保底**：存在开启任务时注册 30 分钟周期原生系统 Job（`JOB_ID = 9501`，`setPersisted(true)`，无任务自动取消零耗电）自动缝合断链；冷启动 FGS 被系统拦截时，先推进到期周期、直接由 `BroadcastReceiver` 发送高优保底横幅提醒（不受 FGS 限制）并立即续订 4 槽；
> 4. **动态不超发阈值与国产 ROM 防误关**：精确态保持 5 分钟阈值，非精确降级态（`setAndAllowWhileIdle`）自动放宽至 15 分钟；国产定制 ROM 关闭「后台常驻守护」时弹出二次风险确认。

---

## 一、产品概述与版本规划

### 1.1 产品定位
- **产品名称**：Nuntia（包名：`com.ahxin.nuntia`）
- **核心定位**：面向效率人群与健康节律管理者的**本地离线精准定时提醒工具**。提供标准 5 位 Cron 周期调度、常驻后台高可靠守护、多槽自愈调度与三级触达体验。
- **分发目标**：**面向 Google Play 及国内主流应用商店上架**（权限、前台服务声明、合规电池引导与隐私流程严格遵循商店政策）。

### 1.2 版本演进路线
- **V1.0–V1.4（当前核心 Cron 提醒与高可靠自愈引擎）**：5 位标准 Cron + 5 秒测试触发；常驻后台守护服务（`Nuntia 后台运行中`）；4 槽滚动预埋 `setAlarmClock()` 穿透唤醒；原生 `JobScheduler` 30 分钟看门狗；FGS 被拦截保底横幅与续链；极简原生 View 轻弹窗；全机型防折叠横幅通知引擎；ROM 分层适配策略；三态提醒与 Snooze；自定义睡眠免打扰；周期级触发日志诊断；JSON 离线备份。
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
1. **SystemUI 防合并延迟**：`cancel(oldNotifId)` 后短暂等待 `80ms` 再以全新递增 ID 发布新横幅通知；
2. **强可靠 4 槽唤醒与关闭守护风险确认**：统一使用 `setAlarmClock()` 穿透后台冻结，在设置页尝试关闭「后台常驻守护」时弹出二次确认防止误关；
3. **精准保活指引与安全跳转**：权限体检页清晰区分最稳方案（省电无限制，待机零轮询）与最小推荐组合（常驻守护 + 自启动 + 最近任务加锁），小米/vivo 额外提示核查「后台弹出界面」权限。

---

## 三、核心功能与高可靠自愈引擎规范

### 3.1 5 位 Cron 调度、4 槽滚动预埋与断链自愈
- **5 位标准 Unix Cron（`分 时 日 月 周`）**：最小周期 1 分钟，平滑兼容历史 6 位表达式；保留「5 秒后测试触发」（独占 `requestCode = 9000`）。
- **4 槽滚动预埋（`AlarmSlotPlanner` + `AlarmScheduler`）**：
  - 每次重排以最小堆多路归并所有开启任务的正常周期与有效 Snooze，规划未来最多 **4 个升序去重（1 秒窗口合并）时间戳**，注册至槽位 `9001..9004`（共享 `showIntent = 9100`），多余旧槽显式取消；
  - 额外预埋前瞻窗口上限为 7 天（且始终保留首个触发点以支持低频月/年任务）；
  - 缓存上次全部槽位均成功注册的 `(slots, exactGranted)` 执行**差量跳过**，无变化时不重复发起 `AlarmManager` IPC；收到闹钟广播消费槽位、系统时间变更、触发自愈或首槽已到达时强制绕过差量缓存并以最小未来偏移重挂，杜绝自愈空转；
  - `Intent` 透传 `EXTRA_ALARM_SLOT_INDEX`，在诊断日志中清晰标识「主槽 `#0`」或「兜底槽 `#1~#3`」。
- **全入口轻量自愈（`ScheduleSelfHealPolicy`）**：
  - 内部以协程 `Mutex` 串行化重排，快速检测 5 类异常（`lastRegisteredAlarmApi == null/NONE`、精确闹钟权限与已注册 API 不符、缺失下次触发点、超阈值过期、精确态超 5s 宽限期未推进），健康态直接短路零开销；
  - `MainActivity.ON_RESUME`、`PermissionHealthScreen.ON_RESUME`、`ReminderForegroundService` 冷启动 `ACTION_SYNC_DAEMON`、`HomeViewModel`（10 秒防抖）全面接入；
  - 严格保护 `0 ~ 过期阈值` 内的在途/待触发任务不被重排静默覆盖吞掉；首页倒计时过渡期显示「`即将触发`」「`同步排程中…`」或「`等待系统唤醒…`」，杜绝死卡「`0 秒后`」。
- **原生 `JobScheduler` 周期看门狗（`ScheduleWatchdogScheduler` / `ScheduleWatchdogJobService`）**：
  - 存在开启任务时注册 `JOB_ID = 9501`（30 分钟周期、10 分钟弹性窗口、`setPersisted(true)`），空载自动取消；
  - 后台巡检在进程内直接执行自愈补挂 4 槽并写入 `WATCHDOG_RECOVERY` 审计日志（不强依赖后台拉起 FGS）。
- **同进程热分发、并发幂等与 FGS 拦截保底**：
  - 守护存活时走进程内热分发，`ReminderForegroundService.handleDueTrigger()` 以协程 `Mutex` 串行保护，杜绝多槽并发到达引发重复响铃；队列执行采用单调递增 `token` 两阶段完成认领（`ReminderQueueManager`）+ 轻弹窗一次性点击守卫与结构化定时子协程，彻底杜绝提前关闭或超时并发重入吞掉同批下一条排队任务；
  - 冷启动 `startForegroundService()` 被系统拦截时，`AlarmReceiver` 在 `goAsync()` 10 秒窗口内先推进当前到期周期、结合通话避让策略对未过期任务**触发震动并通过独立有声保底渠道（`nuntia_fallback_alert_v2`）直发高优横幅提醒（`BroadcastReceiver(FallbackBanner)`）**，随后立即强制重挂 4 槽续链；
  - **动态不超发阈值（`TriggerExpiryPolicy`）**：`setAlarmClock` 保持 **5 分钟**，`setAndAllowWhileIdle` 非精确降级态放宽至 **15 分钟**（冷重启 `lastRegisteredAlarmApi == null` 时自动结合实时精确闹钟授权状态兜底推断，防止误判跳过等待批处理的降级任务）；超阈值跳过并利用 `MissedCycleEstimator` 估算错过周期数（上限 999）写入 `MISSED` 日志；
  - 手动停用任务（`toggleEnabled(false)`）、全量重算（`recalculateAllAndReschedule()`）及 `SystemBootReceiver` 统一在覆写排程前保留过期 `MISSED` 审计。

### 3.2 极简低功耗原生 View 轻弹窗（模式 B）
- 纯原生轻量 Android View 挂载至 `WindowManager`（200ms 淡入 / 180ms 淡出，零持续重绘）；
- 轻触提前关闭并同步停音；锁屏/息屏态或无悬浮窗权限时自动降级为带 `setTimeoutAfter` 的顶部横幅通知并记 `DEGRADED`。

### 3.3 全机型兼容底层通知模块（模式 A 与守护通知彻底隔离）
- 版本化独立渠道（`nuntia_daemon_v2` / `nuntia_reminder_popup_v2` / `nuntia_fullscreen_v2` / `nuntia_fallback_alert_v2`）+ 分组隔离 + `NotificationIdRegistry` 先清旧 ID、ROM 缓冲间隔与全新递增 ID，确保每次触发都弹出顶部横幅且仅留最新 1 条。

### 3.4 模式 C（锁屏全屏强提醒）与音频/免打扰
- 柔和呼吸光效（可选减弱闪烁）、右滑 >70% 或长按 1.5s 关闭、Snooze 60s 去重与上限、实体音量键策略、音频 35s 硬超时 + 服务 45s 看门狗、通话避让、自定义起止时间睡眠免打扰。

---

## 四、页面信息架构（IA）与设置项

底部三栏导航：**任务 / 待办（极简占位页） / 设置**；触发日志与权限体检收口至设置二级页：
- **设置中心（极简一行一项）**：
  - 外观与记录：`主题外观`、`界面动画`、`触发日志与延迟诊断`；
  - 提醒与免打扰：`全局睡眠免打扰`、`强提醒关闭手势`、`减弱闪烁动效`、`通话与会议避让`、`实体音量键行为`、`亮屏解锁时强弹全屏`；
  - 权限与本地数据：`后台常驻守护`（国产 ROM 关闭弹二次风险确认）、`权限体检与保活指引`、`自定义音频管理`、`备份与恢复（JSON）`、`关于 Nuntia`。
- **权限体检与保活指引页**：
  - 6 项核心权限：`通知权限`、`精确闹钟权限`（未开启提示「未开启将降级并延迟 5–15 分钟」，授权返回毫秒级重排）、`悬浮窗权限`、`全屏通知权限`、`后台无限制运行`、`后台弹出界面`；
  - 保留分品牌保活指引卡片与厂商快捷跳转入口。
- **触发日志与延迟诊断页**：
  - SQL 真分页懒加载（每批 50 条）+ 单条调试详情弹窗（支持一键复制）；完整展示唤醒路径（含 `WATCHDOG_RECOVERY`）、唤醒 API、多槽命中位（`#0(主槽)` / `#1~#3(兜底)`）、动态过期阈值与呈递 API（含 `BroadcastReceiver(FallbackBanner)`）。

---

## 五、本地数据、诊断日志、R8 与合规权限

- Room 数据库保持 `version = 2`（无破坏性迁移）：`reminder_logs.env_snapshot` 存储带向后兼容默认字段（含 `alarmSlotIndex`）的实时权限与执行现场 JSON 快照；`rules.keep` 完整保活 `backup.**` 与 `diagnostics.**` 序列化器。
- 诊断报告支持导出完整 UTF-8 `.txt` 文件（`FileProvider` 分享 + SAF 保存）。
- 严格遵守上架合规红线：仅声明 `POST_NOTIFICATIONS`、`SCHEDULE_EXACT_ALARM`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`SYSTEM_ALERT_WINDOW`、`USE_FULL_SCREEN_INTENT`、`WAKE_LOCK`、`VIBRATE`、`RECEIVE_BOOT_COMPLETED`；严禁 `USE_EXACT_ALARM` 与 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`。
