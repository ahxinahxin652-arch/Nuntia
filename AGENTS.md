# AGENTS.md — Nuntia Android 项目速查手册

> 纯离线本地定时提醒与待办清单 Android 应用（单模块 `:app`，包名 `com.ahxin.nuntia`），核心聚焦「5 位 Cron 周期任务 + 单次待办清单」的高可靠准点闹钟调度、三态触达与国产 ROM 兼容。

## 技术栈与版本摘要

- **构建工具**：AGP `9.5.2`（开启 `configuration-cache`、`android.disallowKotlinSourceSets=false`）、Kotlin `2.2.10`、KSP `2.3.2`、Java/JVM Target `11`
- **SDK 与版本**：`compileSdk = 37`、`minSdk = 26`、`targetSdk = 37`；当前 `versionCode = 21`、`versionName = "2.1.0"`
- **UI 方案**：Jetpack Compose（BOM `2026.02.01`、Material 3、Navigation Compose `2.9.7`、Lifecycle `2.9.0`）单 Activity（`MainActivity`）+ 模式 B 原生 `WindowManager` View 悬浮卡 + 模式 C 独立锁屏 `ReminderAlertActivity`
- **DI / 异步 / 序列化**：Koin `4.2.2`、Kotlinx Coroutines `1.10.2`、Kotlinx Serialization JSON `1.9.0`
- **本地存储**：Room `2.8.5`（`nuntia.db` v3，Schema 导出至 `app/schemas/`）、DataStore Preferences `1.2.0`（`user_preferences`）、私有音频目录 `filesDir/audio/`
- **网络与测试**：纯离线无网络库与 `INTERNET` 权限；测试使用 JUnit `4.13.2` + `kotlinx-coroutines-test` `1.10.2`（`app/src/test/java` 共 18 个 JVM 单测，`androidTest` 暂无用例）

## 模块与顶层包目录速览

根目录仅含单应用模块 `:app`，源码位于 `app/src/main/java/com/ahxin/nuntia/`：

- `NuntiaApplication.kt` / `MainActivity.kt`：Koin 初始化入口与单 Activity 导航宿主（含隐私同意门控、三栏 BottomBar、前台自愈钩子）
- `di/`：`AppModules.kt` 集中注册 `coreModule` / `dataModule` / `schedulerModule` / `viewModelModule`
- `core/cron/`：5 位 Unix Cron 解析、6 位向后规整、校验、中文语义描述、预设模板与免打扰/暂停窗口推演
- `core/database/`：Room `NuntiaDatabase`（v1→v3 迁移）、3 张实体表（`cron_tasks`/`todo_items`/`reminder_logs`）、DAO 及业务 Repository
- `core/datastore/`：`UserPreferences` 与 `UserPreferencesRepository`，管理主题、动效、守护开关、免打扰、暂停及交互策略
- `core/scheduler/`：全局 4 槽 `AlarmManager` 调度器、看门狗 `JobService`、广播接收器、常驻前台服务、并发队列与自愈/过期/Snooze 纯策略
- `core/audio/`：`AudioVibrationEngine`（SoundPool/MediaPlayer/AudioFocus）、`NotificationHelper`（4 个版本化渠道）、通知 ID 注册表与通话探测
- `core/rom/`：ROM 厂商探测（`AOSP`/`XIAOMI`/`HUAWEI_HONOR`/`OPPO_FAMILY`/`VIVO_FAMILY`）与策略模式适配层
- `core/diagnostics/`：触发环境快照 `TriggerEnvSnapshot` 采集（纯公开 API）与 `.txt` 诊断报告格式化
- `core/common/`：可测试时钟 `NuntiaClock`、SAF 本地音频校验/去重存储 `AudioFileManager` 与 JSON 备份 `backup/`
- `feature/cron/`：周期任务首页（`list/`）、编辑器（`editor/`）与提醒弹窗/全屏页（`reminder/`）
- `feature/todo/`：待办紧迫度分组列表（`list/`）与编辑器（`editor/`）
- `feature/logs/`：近 7 日真分页触发日志与 `.txt` 诊断报告导出/分享
- `feature/settings/` & `feature/onboarding/`：设置中心、6 项权限体检与分 ROM 指引、首次隐私弹窗
- `ui/theme/` & `ui/components/`：Material 3 主题、全局动效规范 `MotionConfig.kt`（`LocalNuntiaMotion`）与通用组件

## 常用构建、安装与单测命令

> Windows PowerShell 下将 `./gradlew` 替换为 `.\gradlew.bat`。

- 运行全部 JVM 单元测试：`./gradlew :app:testDebugUnitTest`
- 运行单个测试类：`./gradlew :app:testDebugUnitTest --tests "com.ahxin.nuntia.core.scheduler.AlarmSlotPlannerTest"`
- 构建 Debug APK：`./gradlew :app:assembleDebug`
- 构建 Release APK：`./gradlew :app:assembleRelease`（无 `keystore.properties` 时自动回退 `debug` 签名，启用 V1/V2/V3 签名与 R8 裁剪）
- 安装 Debug 包到设备：`./gradlew :app:installDebug`

## 代码约定与修改红线

- **分层与依赖方向**：`feature/*`（UI/ViewModel）依赖 `core/database` Repository、`core/datastore`、`core/scheduler` 接口（`AlarmRescheduler`）及 `core/rom`；`core/scheduler` 策略类（`AlarmSlotPlanner`、`ScheduleSelfHealPolicy`、`TriggerExpiryPolicy`、`SnoozePolicy`、`MissedCycleEstimator`）保持纯 Kotlin 无 Android 依赖以便 JVM 单测；注意 `PermissionHealthScreen` 直接通过 `koinInject()` 读写 `UserPreferencesRepository` 与 `AlarmRescheduler`（无独立 ViewModel）。
- **时间与线程/协程约定**：业务与调度一律注入 `NuntiaClock` 禁止直接散落 `System.currentTimeMillis()`（以便单测）；IO/数据库/闹钟重排使用 `Dispatchers.IO`；`AlarmScheduler` 内用协程 `Mutex` 串行化重排；`ReminderForegroundService` 用 `triggerMutex` 串行处理触发、用 `NonCancellable` 保护收尾日志与队列推进；列表页倒计时冷流挂载 `SharingStarted.WhileSubscribed(5_000)` 退后台冻结。
- **Manifest 权限与上架合规红线**：
  - 严禁声明 `USE_EXACT_ALARM` 或 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`（电池白名单只能通过 `PermissionChecker.openCompliantBatterySettings()` 跳转系统列表页）。
  - `ReminderForegroundService` 声明为 `foregroundServiceType="specialUse"`，仅首次冷启动调用 `startForegroundOnce()`，后续仅用 `notify()` 更新文本，严禁在后台切换前台类型触发 Android 14+ 拦截。
  - 通知栏动作按钮必须走 `PendingIntent.getBroadcast` → `ReminderActionReceiver`（禁止 `getService` 后台失效）。
- **ROM 适配与动效约束**：差异化系统/厂商行为必须收敛至 `core/rom/RomCompatStrategy`；页面/弹窗动效必须遵循 `ui/theme/MotionConfig.kt` 的 `LocalNuntiaMotion`。
- **Release R8 注意事项**：`app/build.gradle.kts` 的 `release.optimization` 显式限定 `packageScope = setOf("androidx.**", "kotlinx.**")` 以规避 AGP 9.5.2 + R8 引发 Kotlin stdlib `IllegalAccessError`；新增 `@Serializable` DTO 或 Room 实体时同步检查 `app/src/main/keepRules/rules.keep`。

## 迭代交付强制门禁（详规见 `.docs/code_regular.md`）

> 适用于功能开发、Bug 修复与架构重构交付；纯只读调研或文档整理按用户指令执行。

1. **文档同步与中文 KDoc**：涉及需求/架构变动时同步更新 `.docs/` 最新 PRD 与 `.docs/project/` 业务文档；新增或重构的核心类须保留中文 KDoc（含 `@description`、`@author Ahxin`、`@date YYYY-MM-DD`）。
2. **SemVer 升版与 Changelog**：迭代完成验证通过后，按 Patch/Minor/Major 递增 `app/build.gradle.kts` 的 `versionCode`（+1）与 `versionName`，并在 `.docs/version_lists.md` 顶部按高版本到低版本倒序追加变更记录。
3. **构建测试与 APK 签名门禁**：`testDebugUnitTest`、`assembleDebug`、`assembleRelease` 须全部零错误零警告通过；严禁交付未签名 APK，须强制启用 V1+V2+V3 签名并对 Debug/Release APK 运行 `apksigner verify --verbose`（确认 `Verifies`）与 `aapt2 dump badging` 校验；严禁提交 `keystore.properties`/`*.jks`/`*.keystore`。
4. **两段式本地 Git 提交**（默认不 `git push`）：第 1 笔提交所有业务代码、单测与文档（排除 `app/build.gradle.kts`）；第 2 笔单独提交 `app/build.gradle.kts`，commit message 严格为 `vX.Y.Z`（若含非版本号构建改动，先拆入第 1 笔）。
5. **最终交付必附可点击 APK 链接**：每次完成打包交付时，最终回复中必须明确列出本次产出的 Debug 与 Release 安装包的可点击 `file:///` Markdown 链接（`[app-debug.apk](file:///d:/Code/projects/android/nuntia/app/build/outputs/apk/debug/app-debug.apk)` 与 `[app-release.apk](file:///d:/Code/projects/android/nuntia/app/build/outputs/apk/release/app-release.apk)`），便于在 Antigravity 右侧直接定位获取安装包。

## `.docs/project/` 业务文档索引

| 文档路径 | 覆盖业务域 | 什么时候该读它 |
| :--- | :--- | :--- |
| [.docs/project/cron-tasks.md](.docs/project/cron-tasks.md) | 周期定时任务（Cron 解析、列表、编辑） | 修改 Cron 表达式语法/推演、免打扰跳过、任务表单约束或首页倒计时 |
| [.docs/project/todo-checklist.md](.docs/project/todo-checklist.md) | 单次待办与子任务清单 | 修改待办分组逻辑、父子级联完成/撤销、逾期态或待办编辑表单 |
| [.docs/project/scheduler-engine.md](.docs/project/scheduler-engine.md) | 全局 4 槽闹钟调度、看门狗与自愈 | 排查漏响/延迟/重复触发、修改 `AlarmManager` 槽位、过期阈值、Snooze 或并发队列 |
| [.docs/project/reminder-delivery.md](.docs/project/reminder-delivery.md) | 提醒执行、三态界面、音震与常驻守护 | 修改模式 A/B/C 展示、FGS 生命周期、通知渠道、音频引擎、通话避让或本地音源管理 |
| [.docs/project/settings-diagnostics-rom.md](.docs/project/settings-diagnostics-rom.md) | 设置中心、权限体检、ROM 适配与日志诊断 | 修改全局配置、JSON 备份还原、权限检测、分 ROM 策略、触发日志分页或 `.txt` 报告导出 |
