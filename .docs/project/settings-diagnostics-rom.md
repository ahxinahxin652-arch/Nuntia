# 全局设置、权限体检、ROM 适配与日志诊断域

## 业务职责与边界

- **负责**：首次隐私合规门控、全局偏好配置（主题/动态取色/动效档位/常驻守护开关/自定义睡眠免打扰/交互手势与音量键/通话避让）、6 项核心权限实时体检与国产 ROM 私有开关手动核验闭环、分厂商 ROM 策略适配、近 7 日触发延迟统计与真分页日志查看、UTF-8 `.txt` 诊断报告导出分享、全量离线 JSON 备份导入导出。
- **不负责**：具体任务与待办业务模型校验（由 `TaskRepository` / `TodoRepository` 负责）、闹钟与提醒的实时触发执行（由 `core/scheduler` 负责）。

## 关键入口类与核心数据模型

- **入口与引导**：
  - `app/src/main/java/com/ahxin/nuntia/MainActivity.kt`（隐私门控、主题与 `LocalNuntiaMotion` 注入、导航路由 `tasks`/`todo`/`settings`/`editor/{taskId}`/`todo_editor/{todoId}`/`alarm_slots`/`logs`/`permissions`）
  - `feature/onboarding/PrivacyOnboardingScreen.kt`
- **偏好与备份**：
  - `core/datastore/UserPreferences.kt` & `UserPreferencesRepository.kt`（`preferencesDataStore("user_preferences")`）
  - `core/common/backup/BackupManager.kt` & `BackupModels.kt`（`NuntiaBackupPayload`，`schemaVersion = 2`）
- **权限体检、闹钟预览与 ROM 策略**：
  - `feature/settings/SettingsScreen.kt` → `SettingsViewModel.kt`（`SettingsUiState`，含「闹钟预览 `N/4`」实时槽位计数）
  - `feature/settings/AlarmSlotPreviewScreen.kt` → `AlarmSlotPreviewViewModel.kt`（极简中心横轴时间线可视化预览 0~4 个闹钟槽，全面适配竖屏与横屏紧凑布局；点击卡片或横轴圆点触发方案 A 原地聚光灯弹性展开，呈现同秒合并全部任务/待办及纯图标提醒形态；底部「重排闹钟」在 Compose 作用域执行收回动画后再调用 `AlarmRescheduler.forceRescheduleAndInspectSlots()` 驱动三段式编排动画）
  - `feature/settings/PermissionHealthScreen.kt` → `PermissionChecker.kt`（`PermissionHealthStatus`、`BackgroundPopupStatus`、`AutoStartStatus`）
  - `core/rom/RomType.kt`、`RomDetector.kt`、`RomCompatStrategy.kt`、`RomStrategies.kt`（`RomStrategyProvider`）
- **日志与诊断**：
  - `core/database/ReminderLogEntity.kt`（表 `reminder_logs`）、`ReminderLogDao.kt`、`LogRepository.kt`（`LatencyDiagnostics`）
  - `core/diagnostics/TriggerEnvSnapshot.kt`、`TriggerEnvSnapshotCollector.kt`（`DiagnosticsDeviceHeader`）、`DiagnosticsReportFormatter.kt`
  - `feature/logs/LogsScreen.kt` → `LogsViewModel.kt`（`LogsUiState`，`PAGE_SIZE = 50`）

## 核心状态流转与跨组件链路

1. **偏好变更联动**：`SettingsScreen` → `SettingsViewModel` → `UserPreferencesRepository`（DataStore）；其中修改 `keepAliveServiceEnabled` 立即调用 `ReminderForegroundService.syncDaemon/stopDaemon`，修改免打扰时段立即调用 `TaskRepository.recalculateAllAndReschedule()` 重算闹钟。
2. **权限体检与返回确认**：`PermissionHealthScreen` 通过 `koinInject()` 直接持有 `UserPreferencesRepository` 与 `AlarmRescheduler`（无独立 ViewModel）；`ON_RESUME` 刷新 `PermissionChecker.check()`，检测精确闹钟权限变化时触发重排；对无公开查询 API 的厂商私有权限（自启动、小米/vivo 后台弹出界面），跳转后返回弹窗由用户手动确认并写入 `autoStartVerified` / `backgroundPopupVerified`。
3. **日志写入与容量治理**：调度/执行层调用 `LogRepository.recordLog()` → 若传入 `dispatchPath` 则实时调用 `TriggerEnvSnapshotCollector.collect()` 采集系统权限/渠道重要性/Doze/省电/待机档/音量/上次进程退出原因（`ApplicationExitInfo`）并序列化入 `env_snapshot` → 插入 `reminder_logs` → 自动清理超 `30 天` 及超 `5000 条` 的旧日志。
4. **真分页日志与诊断导出**：`LogsViewModel` 订阅 `observeSevenDayDiagnostics()` 监听总数变化并调用 `getSevenDayLogsPage(limit + 1)` 实现 50 条分页；分享 `.txt` 报告时写入 `cacheDir/exports/nuntia_diagnostics_*.txt` 并通过 `FileProvider`（`${applicationId}.fileprovider`，配置见 `res/xml/file_paths.xml`）生成只读 Uri，或通过 SAF 直接写入本地文件。

## 特殊约束、边界条件与耦合点

- **零伪造诚实检测原则**：`TriggerEnvSnapshotCollector` 与 `PermissionChecker` 仅采集 Android 标准公开 API 可实测状态，严禁猜测或伪造厂商自启动/后台弹窗状态；`lastProcessExitReason` 在每个进程生命周期内仅查询一次并缓存（API 30+）。
- **合规跳转红线**：`PermissionChecker.openCompliantBatterySettings()` 跳转 `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` 系统列表页（不可用时回退应用详情页），严禁弹出直接申请白名单对话框；厂商自启动 Intent 逐一 `resolveActivity` 试探失败即回退应用详情页。
- **JSON 备份范围边界**：`BackupManager` 仅导出文本元数据（未删除的 `tasks`、`todos` 与部分偏好），**不包含** `filesDir/audio/` 下的自定义音频二进制文件，也不恢复 `globalPauseUntil`、`autoStartVerified`、`backgroundPopupVerified` 与 `privacyAccepted`。
- **日志表外键与统计口径**：`reminder_logs.task_id` 对 `cron_tasks.id` 设 `ON DELETE SET NULL`，`todo_id` 无外键；`observeSevenDayDiagnostics()` 计算平均/最大延迟时剔除 `MISSED` 与 `SKIPPED` 记录，页面展示范围固定为近 7 日（数据库底层保留 30 天 / 5000 条）。
- **ROM 探测匹配规则**：`RomDetector.detect()` 基于 `MANUFACTURER + BRAND` 小写子串依次匹配 `XIAOMI`（含 redmi/poco/blackshark）、`HUAWEI_HONOR`、`OPPO_FAMILY`（含 oneplus/realme）、`VIVO_FAMILY`（含 iqoo），其余归为 `AOSP_STANDARD`。

## 待人工确认

1. `AndroidManifest.xml` 当前声明了 `android:allowBackup="true"`（系统自动备份可能将 `nuntia.db` / DataStore 同步至云端），与项目「纯离线本地」隐私定位是否一致，还是计划关闭或配置 `fullBackupContent` / `dataExtractionRules`？
2. `BackupManager` 导出的 JSON 不含自定义音频文件本体，跨设备恢复带 `AudioType.CUSTOM_FILE` 的任务时将因找不到本地文件而播报失败（记 `FAILED`）；后续是否计划升级为 ZIP 含音频包，还是在导入时提示用户重选音源？
3. `app/src/main/keepRules/rules.keep` 存在自定义 R8 规则，但 `app/build.gradle.kts` 中未显式声明 `proguardFiles(...)`（仅配置了 AGP 9 `optimization { enable = true; packageScope = ... }`），需确认 AGP 9.5.2 是否已自动加载该目录规则或需要显式引入。
