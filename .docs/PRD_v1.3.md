# Nuntia 产品需求与技术设计文档（PRD V1.3）

> **版本说明（V1.3 修订）**：基于多轮真机深度排查，本版本从底层重构了**唤醒调度、轻量悬浮窗、全机型通知模块与 ROM 分层策略适配**：
> 1. **全量强制采用 `setAlarmClock()` 高可靠准点唤醒 + 同进程热分发**：基于 Android 16 + 国产 ROM（HyperOS 等）多轮对照实测，彻底移除易致严重漏报的 `setExactAndAllowWhileIdle()` 分支与全局/单任务冗余开关，所有定时任务统一强制走 `setAlarmClock()`（仅在用户撤回精确闹钟权限时自动降级 `setAndAllowWhileIdle()`），同时彻底消除单槽队头阻塞与后台切换 `foregroundServiceType` 异常；
> 2. **极简低功耗纯原生 View 轻弹窗（模式 B）**：移除后台 `ComposeView` 与持续重绘的进度条动画，改用纯原生轻量 Android View + 一次性 200ms 淡入 / 180ms 淡出动画，极低功耗且全机型高兼容；
> 3. **底层全机型兼容通知引擎**：版本化独立渠道、守护通知与提醒通知分组彻底隔离、「先清旧 ID + ROM 适配间隔 + 全新递增 ID」确保模式 A 及降级横幅**每次触发都能弹出顶部横幅且仅保留最新 1 条**；
> 4. **ROM 适配策略模式（`core/rom`）**：标准原生 Android（Pixel / 三星等）走精简标准逻辑；小米 / 华为荣耀 / OPPO 一加 / vivo iQOO 自动匹配对应厂商适配策略（防 SystemUI 同毫秒吞弹窗、厂商自启动安全跳转、后台弹出界面提示等）。

---

## 一、产品概述与版本规划

### 1.1 产品定位
- **产品名称**：Nuntia（包名：`com.ahxin.nuntia`）
- **核心定位**：面向效率人群与健康节律管理者的**本地离线精准定时提醒工具**。提供标准 5 位 Cron 周期调度、常驻后台高可靠守护与三级触达体验。
- **分发目标**：**面向 Google Play 及国内主流应用商店上架**（权限、前台服务声明、合规电池引导与隐私流程严格遵循商店政策）。

### 1.2 版本演进路线
- **V1.0（当前核心 MVP）**：5 位标准 Cron（精确到分钟）+ 5 秒测试触发；常驻后台守护服务（`Nuntia 后台运行中`）；默认 `setAlarmClock()` 穿透唤醒；极简原生 View 轻弹窗；全机型防折叠横幅通知引擎；ROM 分层适配策略；三态提醒与 Snooze；自定义睡眠免打扰；触发日志诊断；JSON 离线备份。
- **V2.0（预留扩展）**：待办（Todo），复用 V1.0 核心调度（V1.0 中置 Tab 展示简洁「即将上线」占位页）。
- **V3.0（预留扩展）**：本地 Markdown 笔记与 Room FTS 全文检索。

---

## 二、工程基线与 ROM 策略架构

### 2.1 工程基线
- `minSdk = 26`、`compileSdk = 37`、`targetSdk = 37`、`JVM_11`、`Kotlin 2.2` + `Jetpack Compose` + `Material 3` + `Room (KSP)` + `DataStore` + `Koin`。
- 单模块 `:app` 按 Clean Architecture 严格分包，新增 `core/rom/` 承载厂商策略适配层。

### 2.2 ROM 分层适配策略模式（`core/rom`）
通过 `RomDetector` 识别当前设备厂商并由 `RomStrategyProvider` 提供对应 `RomCompatStrategy` 实现：
- **`AospStandardStrategy`（原生 Android / Pixel / 三星 / 其他标准机型）**：执行最精简标准 Android 源码路径（`cancelBeforeRepostDelayMs = 0ms`，遵循标准系统行为，不展示冗余国产 ROM 提示）。
- **`XiaomiRomStrategy`（小米 / 红米 / POCO — HyperOS / MIUI）**
- **`HuaweiHonorRomStrategy`（华为 / 荣耀 — HarmonyOS / EMUI / MagicOS）**
- **`OppoFamilyRomStrategy`（OPPO / 一加 / realme — ColorOS）**
- **`VivoFamilyRomStrategy`（vivo / iQOO — OriginOS / FuntouchOS）**

国产魔改 ROM 策略自动启用以下适配能力：
1. **SystemUI 防合并延迟**：`cancel(oldNotifId)` 后短暂等待 `80ms` 再以全新递增 ID 发布新横幅通知，防止魔改 SystemUI 将同毫秒内的“删旧+发新”合并而吞掉顶部弹窗；
2. **强可靠唤醒推荐**：优先采用 `setAlarmClock()` 穿透厂商后台冻结；
3. **精准保活指引与安全跳转**：权限体检页自动识别并高亮本机厂商的保活步骤，小米/vivo 额外提示核查「后台弹出界面」权限，并安全尝试跳转本机对应系统管理页（失败自动回退系统「应用信息」）。

---

## 三、核心功能与底层引擎规范

### 3.1 5 位 Cron 调度与高可靠唤醒引擎
- **5 位标准 Unix Cron（`分 时 日 月 周`）**：最小周期 1 分钟，平滑兼容读取历史 6 位表达式（自动剥离秒位）；保留「5 秒后测试触发」。
- **全量强制 `setAlarmClock()` 准点唤醒**：单一最近闹钟调度器 `AlarmScheduler` 统一强制采用 `AlarmManager.setAlarmClock()`（0 轮询耗电、硬件 RTC 唤醒、穿透 Doze 与国产 ROM 后台冻结，仅在用户撤回 `SCHEDULE_EXACT_ALARM` 权限时自动降级 `setAndAllowWhileIdle()`）；移除全局与单任务闹钟级冗余开关，消除队头阻塞与误关闭导致的漏报风险。
- **同进程热分发与防重发**：
  - 常驻守护服务 `ReminderForegroundService` 存活时，`AlarmReceiver` 直接进程内热调用分发，避免重复经过 AMS 后台启停拦截；
  - 后台运行期间保持稳定单一 `foregroundServiceType`，绝不在后台动态变更 FGS 类型；
  - 续订下一周期严格以 `maxOf(now, scheduledAt)` 为基准，彻底杜绝提前唤醒重发；
  - **5 分钟过期不超发（`TriggerExpiryPolicy`）**：因系统/ROM 长时间冻结导致实际唤醒晚于计划时间超过 5 分钟的任务，自动续订下一周期、跳过补发，并写入带精确现场快照的 `MISSED` 日志；
  - 音频引擎（`try / finally` + `35s` 硬超时）与服务执行（`45s` 看门狗）双重兜底，杜绝队列卡死。

### 3.2 极简低功耗原生 View 轻弹窗（模式 B）
- 抛弃后台 `ComposeView` 与 60fps 进度条动画，改用**纯原生轻量 Android View**（圆角卡片 + 标题/正文 `TextView`）挂载至 `WindowManager`（`TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL`）；
- **极简动画**：仅执行一次性 **200ms 淡入** 与 **180ms 淡出**，停留期间 GPU 零刷新、极低功耗；
- **提前关闭联动**：轻触卡片立即淡出并同步终止剩余音频与震动；
- **自动降级**：锁屏/息屏态或无悬浮窗权限/窗口受限时，自动降级为带 `setTimeoutAfter(popupDurationMs)` 的原生顶部横幅通知（到期自动清除不残留），并记 `DEGRADED`。

### 3.3 全机型兼容底层通知模块（模式 A 与守护通知彻底隔离）
采用**版本化新渠道 + 分组隔离 + 清旧发新递增 ID**，确保覆盖安装即刻生效且每一次提醒都能正常弹出顶部横幅：
1. **常驻守护渠道 `nuntia_daemon_v2`**（`IMPORTANCE_LOW`，独立分组 `group_nuntia_daemon`，`sortKey="z_daemon"`，`setSilent(true)`，`setOnlyAlertOnce(true)`，`setShowBadge(false)`）：专供「Nuntia 后台运行中 / 下次：XX」，沉底静默不与业务提醒折叠。
2. **顶部横幅提醒渠道 `nuntia_reminder_popup_v2`**（`IMPORTANCE_HIGH`，独立分组 `group_nuntia_reminders`，**不设 `setSilent(true)`**，`GROUP_ALERT_ALL`）：专供模式 A（开启通知时）与模式 B 降级横幅。
3. **强提醒渠道 `nuntia_fullscreen_v2`**（`IMPORTANCE_HIGH` + `CATEGORY_ALARM`）：专供模式 C 锁屏亮屏与常驻兜底关闭/稍后控制。
4. **先清旧 ID + 全新递增 ID（`NotificationIdRegistry`）**：
   - 模式 A 每次触发前先 `cancel(该任务上一次通知 ID)`，经由 ROM 适配策略间隔（原生 `0ms` / 国产 ROM `80ms`）后再用全新递增唯一 ID 发布顶部横幅；
   - 保障**每次触发都能弹出顶部横幅，且通知栏始终仅保留该任务最新 1 条**。

### 3.4 模式 C（锁屏全屏强提醒）与音频/免打扰
- 保持 V1.2 全部能力：柔和呼吸光效（可选静态无障碍）、水平右滑 >70% 或长按 1.5s 关闭、Snooze 60s 去重与上限、拦截返回键与音量键策略、通知/闹钟/媒体三通道、AudioFocus 与通话避让、自定义起止时间睡眠免打扰（零无效唤醒）。

---

## 四、页面信息架构（IA）与设置项

底部三栏导航从左到右：**任务 / 待办（极简占位页） / 设置**；触发日志与权限体检收口至设置二级页，整体坚持无冗余补充文案的极简排版：
- **待办占位页**：仅保留顶部「待办」标题与居中「待办清单即将上线」卡片，去除多余版本规划长文案。
- **设置中心（小米笔记风极简一行一项，去除列表补充说明文案）**：
  - 外观与记录：`主题外观`、`界面动画`、`触发日志与延迟诊断`；
  - 提醒与免打扰：`全局睡眠免打扰（自定义起止时段）`、`强提醒关闭手势`、`减弱闪烁动效`、`通话与会议避让`、`实体音量键行为`、`亮屏解锁时强弹全屏`；
  - 权限与本地数据：`后台常驻守护`（默认开启）、`权限体检与保活指引`、`自定义音频管理`、`备份与恢复（JSON）`、`关于 Nuntia`。
- **权限体检与保活指引页**：
  - 核心权限列表统一收敛为 **6 项极简单行**：`通知权限`、`精确闹钟权限`、`悬浮窗权限`、`全屏通知权限`、`后台无限制运行`、`后台弹出界面`（国产 ROM 私有开关如实标注「去核查」并支持快捷跳转系统权限管理，原生系统跟随悬浮窗状态）；
  - 完整保留「机型专属保活指引」卡片（小米 / 华为 / OPPO / vivo / 原生切换与全部步骤文案、厂商自启动/应用信息跳转入口）。
- **触发日志与延迟诊断页**：
  - 近 7 日日志采用 SQL 真分页懒加载（每批 50 条，滑动接近底部自动加载下一批，支持按结果维度分页筛选）；
  - 点击任意单条日志弹出「日志详情」调试面板，结构化展示任务与编号、毫秒级计划/实际时间与延迟、完整备注以及触发瞬间实测的系统权限、应用开关、**实际调用的系统唤醒 API（`AlarmManager.setAlarmClock` / `setExactAndAllowWhileIdle` / `setAndAllowWhileIdle`）、批次闹钟原定时间/期望 API 差异与提醒呈递 API（`WindowManager.addView` / `NotificationManager.notify` / `FullScreenIntent` 等）**及运行现场，并支持一键复制单条调试信息。

---

## 五、本地数据、诊断日志与合规权限

- Room 数据库平滑升级至 `version = 2`（`MIGRATION_1_2`）：`reminder_logs` 新增 `env_snapshot` 列，记录每次触发时刻由 Android 标准公开 API 实测的权限真值、应用内策略开关、**通过 `PendingIntent` 跨进程透传的实际调用系统唤醒与呈递 API** 与客观现场（热分发/冷启动、屏幕态、省电/Doze、待机分组及 Android 11+ 上次进程退出原因），绝不对厂商私有开关做猜测造假；全量调度统一使用 `AlarmManager.setAlarmClock()`，不再暴露易致漏报的省电精确切换项。
- 诊断报告支持导出 UTF-8 `.txt` 文件（`FileProvider` 附件分享 + SAF 保存至本地），完整输出近 7 日统计总览（含各 `AlarmManager` API 调用次数分布）及每条记录的计划/实际时间、延迟、实测唤醒/呈递 API 与现场快照。
- 权限清单延续上架合规红线（`POST_NOTIFICATIONS`、`SCHEDULE_EXACT_ALARM`、`FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE`、`SYSTEM_ALERT_WINDOW`、`USE_FULL_SCREEN_INTENT`、`WAKE_LOCK`、`VIBRATE`、`RECEIVE_BOOT_COMPLETED`；严禁 `USE_EXACT_ALARM` 与 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`）。
