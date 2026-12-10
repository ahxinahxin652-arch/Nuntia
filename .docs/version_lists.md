# Nuntia 版本发布历史（Version Lists）

> 按版本号从高到低倒序记录每次迭代的新增、优化与修复内容（遵循 `.docs/code_regular.md` 规范）。

---

## v1.4.0（2026-12-08）· 中迭代
### 新增（Added）
- **4 槽滚动预埋闹钟引擎（`AlarmSlotPlanner` + `AlarmScheduler`）**：
  - 将全局单一闹钟槽位升级为最多 **4 个去重滚动槽位**（`requestCode = 9001..9004`，测试触发统一迁至 `9000`，共享 `showIntent = 9100`）；使用最小堆多路归并合并所有开启任务的正常周期与 Snooze（1 秒去重窗口、额外预埋 7 天前瞻上限，且保证低频任务首槽保留）。
  - 引入槽位列表与权限态**差量跳过**机制，无变更时不重复发起 `AlarmManager` IPC；通过 `EXTRA_ALARM_SLOT_INDEX` 透传槽位号，诊断日志与详情页明确区分「主槽 `#0`」与「兜底槽 `#1~#3`」救场。
- **零依赖原生 `JobScheduler` 周期巡检看门狗（`ScheduleWatchdogScheduler` / `ScheduleWatchdogJobService`）**：
  - 有开启任务时注册 30 分钟周期（10 分钟弹性窗口、`setPersisted(true)`、`JOB_ID = 9501`）的原生系统 Job，无开启任务时自动取消实现空载零唤醒零耗电；进程曾被清理断链时在进程内直接补挂 4 槽闹钟并写入 `WATCHDOG_RECOVERY` 审计记录，同时尽力同步常驻守护状态。
- **`AlarmReceiver` 冷启动 FGS 被拦截时的保底横幅 + 续链机制**：
  - 当系统拦截 `startForegroundService()` 抛出异常时，在 `goAsync()` 10 秒窗口内先推进当前到期周期防止死循环，对未过期任务**直接通过 `NotificationHelper.postReminderBanner()` 发送高优保底横幅提醒**（不受 FGS 限制，记 `BroadcastReceiver(FallbackBanner)` 降级日志），并立即重挂后续 4 槽闹钟确保调度链不断裂。

### 优化（Changed）
- **动态过期不超发阈值（`TriggerExpiryPolicy`）**：精确闹钟态（`setAlarmClock`）保持严格 **5 分钟**不超发阈值；当用户撤回精确闹钟权限进入 `setAndAllowWhileIdle` 非精确降级态时，自动放宽至 **15 分钟**，避免 Android/HyperOS 批处理延迟把降级提醒误判跳过，同时日志备注与呈递标签动态反映实际阈值（`Skipped(Expired>5m)` / `Skipped(Expired>15m)`）。
- **权限恢复闭环与国产 ROM 防误关体验**：
  - `PermissionHealthScreen` 在 `ON_RESUME` 检测到精确闹钟权限状态变化时毫秒级主动重排切回 `setAlarmClock()`，并在未授权时提示「`未开启将降级并延迟 5–15 分钟`」。
  - `SettingsScreen` 在国产定制 ROM 上尝试关闭「后台常驻守护」时弹出二次风险确认弹窗；同步更新 `XiaomiRomStrategy` 保活指引，清晰区分最稳方案（省电无限制，待机零轮询）与最小推荐组合。
- **补全 R8 诊断快照序列化保活规则**：在 `app/src/main/keepRules/rules.keep` 补充 `com.ahxin.nuntia.core.diagnostics.**$$serializer` 与 `Companion` / `serializer(...)` 保活规则，防止未来扩大优化范围引发反序列化异常。

---

## v1.3.5（2026-12-08）· 小迭代
### 新增（Added）
- **新增断链跨周期漏报估算器（`MissedCycleEstimator`）与调度自愈纯策略判定器（`ScheduleSelfHealPolicy`）**：
  - 排程巡检发现过期超阈值任务时，自动结合 Cron 表达式与免打扰规则估算断链期间错过的触发次数（设 999 次上限防高频阻塞），并在 `MISSED` 诊断日志备注中明确记录原计划时间、估算错过次数与可读延迟时长（如 `自 20:40 起已错过约 8 次提醒（延迟 +2h33m）`）。
  - 统一收口自愈触发条件（冷重启 `lastRegisteredAlarmApi == null/NONE`、精确闹钟权限与已注册 API 不一致、缺失下次触发点、过期超阈值或精确态超宽限期未推进），健康状态下直接短路零开销。
- **全入口接入断链自愈闭环**：
  - `MainActivity` 在隐私合规通过后，每次 `ON_RESUME` 异步执行 `alarmRescheduler.rescheduleIfStaleOrUnregistered()`，无论是否开启常驻守护，回到 App 即自动补挂闹钟、切换权限恢复后的 `setAlarmClock` 并补记 `MISSED`。
  - `ReminderForegroundService` 的冷启动 `ACTION_SYNC_DAEMON` 路径先执行轻量自愈再刷新常驻通知（进程内热刷新 `syncDaemonInProcess()` 仅刷新通知，避免双重重排）；同时为 `handleDueTrigger()` 补充协程 `Mutex` 串行锁防止并发重响。
  - `HomeViewModel` 新增独立于 `combine` 的 10 秒防抖自愈监测，避开非精确降级模式的批处理等待期。

### 修复（Fixed）
- **修复进程被系统清理后重开 App 首页死卡「`0 秒后`」且 `唤醒API=NONE` 的严重缺陷**：优化 `HomeViewModel.formatCountdown()`，在 `[-5s, +1s)` 触发窗口内显示「`即将触发`」，超过 5 秒宽限期后精确态显示「`同步排程中…`」、非精确降级态显示「`等待系统唤醒…`」，彻底消除负时间截断死卡。
- **修复重排巡检竞态静默吞提醒的隐蔽问题**：在 `AlarmScheduler` 中通过协程 `Mutex` 串行化重排，并按 `ScheduleSelfHealPolicy.classifyTriggerTimestamp()` 严格保护 `0 ~ 过期阈值` 内的在途/待触发任务（含正常任务与 Snooze），不再在刚过计划点时静默推进覆盖。
- **修复手动关闭/重算任务抹除漏报历史的问题**：在 `TaskRepository.toggleEnabled(false)` 与 `recalculateAllAndReschedule()` 覆写 `nextTriggerAt` 前先保留过期 `MISSED` 审计记录，并同步统一 `SystemBootReceiver` 过期判定与多周期估算口径。

---

## v1.3.4（2026-12-02）· 小迭代
### 修复（Fixed）
- **修复 Release 版冷启动即闪退（`IllegalAccessError`）**：解决 AGP `9.5.2` + R8 在对 `kotlin.**` 执行 `packageScope` 激进重打包时，将 Kotlin 标准库多文件门面继承链中的子类 `kotlin.sequences.SequencesKt___SequencesJvmKt` 重打包到根包，而其父类 `kotlin.sequences.SequencesKt__SequenceBuilderKt` 仍保留在 `kotlin.sequences` 包且维持 package-private 可见性，导致冷启动初始化协程 `Dispatchers.Main`（`MainDispatcherLoader`）时触发 `java.lang.IllegalAccessError: Class kotlin.sequences.d extended by class gy1 is inaccessible` 的严重缺陷。
- **收敛 R8 `packageScope` 并补充 Kotlin 标准库多文件门面保活规则**：将 `kotlin.**` 从 `app/build.gradle.kts` 的 `release.optimization.packageScope` 中移出（保留 `androidx.**` 与 `kotlinx.**` 的包级优化），并在 `app/src/main/keepRules/rules.keep` 补充 `SequencesKt__*`、`CollectionsKt__*`、`StringsKt__*`、`FilesKt__*`、`LazyKt__*` 的 `-keep,allowshrinking` 防御性规则，杜绝跨包访问非公开父类问题。

---

## v1.3.3（2026-12-01）· 小迭代
### 优化（Changed）
- **全量强制统一 `AlarmManager.setAlarmClock()` 准点调度（方案 A）**：基于 Android 16 + 小米 HyperOS 对照实验数据（开启电池无限制后 `setExactAndAllowWhileIdle()` 依然存在 85.7% 漏报，而 `setAlarmClock()` 保持 129/129 零漏报），移除 `AlarmScheduler` 中的 `setExactAndAllowWhileIdle()` 分支，全局所有定时任务统一强制使用最高优先级 `setAlarmClock()`（仅在用户撤回 `SCHEDULE_EXACT_ALARM` 权限时自动降级 `setAndAllowWhileIdle()`）。
- **清理两处高风险冗余开关**：移除设置页的全局「闹钟级强准点唤醒」开关（`SettingsScreen` / `SettingsViewModel` / `UserPreferences`）与任务编辑页的单任务「闹钟级强抗休眠调度」开关（`TaskEditorScreen` / `TaskEditorViewModel`），同步简化 `RomCompatStrategy` 接口与 `AlarmScheduler` 依赖，界面更极简且彻底消除单槽队头阻塞风险。
- **保持历史数据完全兼容**：Room 数据库保持 `version = 2` 无损升级（`CronTaskEntity.useAlarmClock` 统一收敛为 `true`）；历史 JSON 备份中的旧开关字段导入时自动安全忽略；诊断日志与 `.txt` 报告保留对旧版 `setExactAndAllowWhileIdle` 历史记录的解析与展示。

---

## v1.3.2（2026-11-30）· 小迭代
### 新增（Added）
- 触发日志与诊断快照全面记录底层实际调用的系统 API（`TriggerEnvSnapshot` / `AlarmScheduler` / `AlarmReceiver` / `ReminderForegroundService`）：
  - 通过 `PendingIntent` 透传**实际唤醒闹钟 API**（`AlarmManager.setAlarmClock` / `AlarmManager.setExactAndAllowWhileIdle` / `AlarmManager.setAndAllowWhileIdle`，跨进程冷启动依然准确）与**批次闹钟原定时间**；
  - 记录单任务期望 API（`taskExpectedApi`），当发生队头阻塞导致实际唤醒 API 与任务期望不一致时自动高亮标注；
  - 记录提醒触发后的**实际呈递 API**（如 `WindowManager.addView(NativeOverlay)`、`NotificationManager.notify(Banner/LockscreenDegraded/OverlayDegraded/QueueDegraded)`、`NotificationManager.FullScreenIntent`、`FullScreenIntent+startActivity`、`AudioVibrationEngine(NoUI)`、`Skipped(Expired>5m)` 等）与分发方式 API（`InProcess` / `startForegroundService`）。
- `.txt` 诊断报告总览新增「API 统计」汇总行（按 `setAlarmClock` / `setExactAndAllowWhileIdle` / `setAndAllowWhileIdle` 精确计数），并在每条记录现场行输出 `唤醒API=` 与 `呈递API=` 明细。

### 优化（Changed）
- 优化日志列表与单条「调试详情」弹窗（`LogsScreen`）：列表项直接展示实际唤醒 API 简称，详情面板结构化展示实际唤醒 API、批次闹钟原定时间、期望 API 偏差告警与提醒呈递 API；完全向后兼容旧版无 API 字段的历史 JSON 快照，无需数据库结构升级。

---

## v1.3.1（2026-11-27）· 小迭代
### 新增（Added）
- 近 7 日触发日志升级为 SQL 真分页懒加载机制（`ReminderLogDao` / `LogRepository` / `LogsViewModel`）：每批加载 50 条，列表滑近底部自动加载下一批，并支持按结果筛选分页加载与自动同步新日志。
- 新增单条日志「调试详情」弹窗（`LogsScreen`）：点击任意一条日志可清晰查看日志编号、关联任务 ID、毫秒级计划/实际时间与延迟、完整备注，以及触发瞬间实测的系统权限状态、应用内开关与运行现场，支持一键复制单条调试信息。
- 权限体检核心权限由 5 项扩展为 6 项，将「后台弹出界面」正式纳入核心权限清单（小米/vivo 等存在独立私有开关的机型如实标注「去核查」并支持快捷跳转权限管理页，原生 Android 跟随悬浮窗状态，且不产生无法消除的首页伪告警）。

### 优化（Changed）
- 全面精简界面冗余文案：
  - 移除待办页标题下的「V2.0 规划模块」及「待办清单即将上线」下方的长描述；
  - 移除设置页各开关选项下的冗长补充说明文案，保持纯粹的一行一项极简风格；
  - 精简权限体检页顶部策略卡片、分组副标题、各权限项补充词及底部说明，同时完整保留「机型专属保活指引」卡片的全部内容。

---

## v1.3.0（2026-11-27）· 中迭代
### 新增（Added）
- 新增精确触发环境与权限快照系统（`TriggerEnvSnapshot` / `TriggerEnvSnapshotCollector`）：每条触发日志实时记录 Android 公开标准 API 可精确验证的权限真值（通知与横幅渠道优先级、精确闹钟、电池无限制、后台受限、App Standby Bucket 待机分组、悬浮窗、全屏通知）、应用内策略开关（常驻守护 / 闹钟级强准点 / 免打扰 / 实际排程模式）及客观运行现场（热分发 vs 冷启动、屏幕状态、省电模式、Doze 状态、Android 11+ 上次进程退出原因），绝不对厂商私有开关做猜测造假。
- 新增 5 分钟过期不超发策略（`TriggerExpiryPolicy`）：在闹钟触发与排程重算巡检时，超过 5 分钟的过期任务自动跳过补发、续订下一周期，并同步写入带完整现场快照的 `MISSED` 诊断日志。
- 新增 `.txt` 诊断报告文件导出：支持通过 `FileProvider` 直接「分享 `.txt` 文件」与通过 SAF「保存 `.txt` 到本地」，彻底解决纯文本分享超字数截断问题。
- Room 数据库平滑升级至 `version = 2`（`MIGRATION_1_2` 为 `reminder_logs` 新增 `env_snapshot` 列），历史数据无损保留。

### 优化（Changed）
- 重构诊断报告格式化引擎（`DiagnosticsReportFormatter`）：报告头部包含应用版本、设备型号、Android 版本、ROM 策略、实时权限体检与近 7 日统计总览（均值/P95/最大延迟/冷热分发次数）；正文完整输出全部近 7 日记录（不再截断 100 条），每条精确包含计划时间、实际触发时间、延迟与当时现场快照。
- 优化触发日志页（`LogsScreen`）：支持点击展开查看每条日志的权限与现场明细，筛选栏新增「异常（`FAILED`）」维度。

### 修复（Fixed）
- 修复系统或国产 ROM 长时间冻结唤醒后，前序过期数小时的任务在后续唤醒时被一并补发打扰用户、并拉偏近 7 日正常延迟统计的问题。
- 修复导出诊断文本缺少每条记录触发时间戳及截断前 100 条导致无法完整排查的问题。

---

## v1.2.2（2026-11-24）· 小迭代
### 修复（Fixed）
- 修复 `release` 构建类型缺少 `signingConfig` 导致产出未签名 `app-release-unsigned.apk`、真机安装报错 `packageInfo is null` 的问题。

### 优化（Changed）
- 在 `app/build.gradle.kts` 中为 `debug` 与 `release` 统一开启 V1 + V2 + V3 全方案签名（支持读取本地 `keystore.properties` 正式密钥，开发阶段自动回退 `debug` 签名产出可直接安装的 `app-release.apk`）。
- 在 `.gitignore` 补充屏蔽 `keystore.properties`、`*.jks`、`*.keystore` 防止正式签名密钥误入库。
- 在 `.docs/code_regular.md` 与 `GEMINI.md` 新增「APK 签名与安装包校验规范（防 `packageInfo is null`）」并纳入交付前 `apksigner verify` 强制校验门禁。

---

## v1.2.1（2026-11-24）· 小迭代
### 新增（Added）
- 新增全局统一动效规范系统（`MotionConfig.kt` / `LocalNuntiaMotion`），支持「流畅标准 / 极速轻快 / 关闭动画」三档全局动画配置。
- 在「设置 → 外观与记录」新增「界面动画」单行设置项，并同步纳入 DataStore 与离线 JSON 备份。
- 新增项目开发规范 `.docs/code_regular.md`、版本历史 `.docs/version_lists.md` 及根目录 `GEMINI.md` 自动规则加载配置。

### 优化（Changed）
- 重构主界面导航过渡动画：底部一级 Tab 切换改为无重叠快退后显（彻底消除 700ms 慢渐变导致的重影），二级页面采用丝滑水平侧滑；模式 B 原生轻弹窗淡入时长同步接入全局动画档位。

### 修复（Fixed）
- 修复冷启动进入「任务」首页时，在 Room 首帧数据返回前短暂闪烁空状态提示卡片（「快速开始」）的问题（引入 `HomeUiState.isLoading` 加载门控及背景色保护）。

---

## v1.2.0（2026-11-24）· 中迭代
### 新增（Added）
- 新增 `core/rom/` 多 ROM 分层策略模式适配层：标准原生 Android（Pixel / 三星等）走精简标准路径，小米 / 华为荣耀 / OPPO 一加 / vivo iQOO 自动匹配厂商补丁策略与一键安全跳转。
- 新增 `NotificationIdRegistry` 与版本化独立通知渠道（`nuntia_daemon_v2` / `nuntia_reminder_popup_v2` / `nuntia_fullscreen_v2`），实现守护通知与业务横幅分组隔离。
- 在「设置 → 权限与本地数据」新增「闹钟级强准点唤醒」开关（默认开启 `setAlarmClock()`）。

### 优化（Changed）
- 重写模式 B 轻弹窗（`OverlayPopupManager`）：彻底移除后台 `ComposeView` 与 60fps 进度条动画，改为极简低功耗纯原生 Android View + 单次平滑淡入淡出。
- 优化 `AlarmReceiver` 为进程内热分发机制：守护服务存活时直接内存回调，消除后台重复拉起 FGS 拦截与冷启动延迟。
- 简化 Manifest 前台服务声明为稳定单一 `specialUse` 类型，消除后台切换 `foregroundServiceType` 异常。

### 修复（Fixed）
- 修复退出 Nuntia 界面后 1 分钟定时任务被 Doze / 国产 ROM 节流导致不触发（无声/无震/无弹窗）的 P0 问题。
- 修复模式 A 提醒复用固定通知 ID 导致第二次起不再弹出顶部横幅以及与常驻通知折叠干扰的问题，确保每次先清旧条再以全新 ID 弹出横幅且仅留最新 1 条。

---

## v1.1.0（2026-11-24）· 中迭代
### 新增（Added）
- 升级 `ReminderForegroundService` 为同进程常驻后台守护服务（`START_STICKY`），通知栏常驻展示「Nuntia 后台运行中」及动态下次提醒摘要，空闲 0% CPU / 0 WakeLock。
- 在「设置 → 权限与本地数据」新增「后台常驻守护」开关（默认开启）。
- 为全部核心类补齐规范中文 KDoc 类注释（`@description`、`@author Ahxin`、`@date`）。

### 优化（Changed）
- 将 Cron 引擎从 6 位秒级重构为标准 5 位分钟级（`分 时 日 月 周`），优化系统功耗并防止高频唤醒限流，同时保留历史 6 位表达式自动剥离秒位兼容与「5 秒后测试触发」。

### 修复（Fixed）
- 修复 `AudioVibrationEngine` 有限次播音缺少 `try/finally` 兜底及服务缺少 45s 看门狗导致队列永久挂起、通知栏卡死在「Nuntia 提醒执行中」的问题。
- 修复系统提前数百毫秒唤醒时续订基准未取 `maxOf(now, scheduled)` 导致的同周期重复触发问题。

---

## v1.0.0（2026-11-24）· 初始发布
### 新增（Added）
- 完成 Nuntia 离线精准定时提醒 Android 应用首个完整 MVP（Kotlin 2.2 + Jetpack Compose + Material 3 + Room + DataStore + Koin）。
- 实现纯 Kotlin 自研 Cron 调度引擎、自定义起止时间的全局睡眠免打扰（零无效唤醒）、全局临时暂停、单次跳过与 Snooze 60s 周期去重。
- 实现三态提醒展示形态（模式 A 无界面、模式 B 亮屏轻弹窗、模式 C 锁屏全屏强提醒与水平右滑/长按防误触关闭）、5 款内置无版权合成 WAV 音效、SAF 自定义音频导入与通话避让。
- 实现极简三栏底部导航（任务 / 待办 V2.0 占位 / 设置）、小米笔记风单行分组设置页、触发日志与 7 日 ROM 延迟诊断页、上架合规权限体检页及 JSON 离线备份导入导出。
