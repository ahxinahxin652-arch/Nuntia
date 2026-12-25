# 提醒触达、音震与常驻守护域（Reminder Delivery）

## 业务职责与边界

- **负责**：常驻后台守护前台服务（`ReminderForegroundService`）生命周期与通知文案维护、三态提醒呈递（模式 A 无界面/横幅、模式 B 原生轻弹窗、模式 C 锁屏全屏强提醒）、音震引擎播报与 `AudioFocus` 管理、通话/静音环境避让、通知栏动作广播处理与防僵尸通知、SAF 自定义本地音频导入/校验/哈希去重与孤儿清理。
- **不负责**：Cron 表达式解析与排程计算（`core/cron`）、多槽 `AlarmManager` 编排（`core/scheduler/AlarmScheduler`）、设置项持久化 UI（`feature/settings`）。

## 关键入口类与核心数据模型

- **服务与跨组件状态**：
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/ReminderForegroundService.kt`（`specialUse` FGS，`START_STICKY`，进程内热调用单例 `activeInstance`）
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/ReminderAlertStateHolder.kt`（`StateFlow<ActiveFullscreenAlert?>`）
  - `app/src/main/java/com/ahxin/nuntia/core/scheduler/ReminderActionReceiver.kt`（处理通知栏 `DISMISS` / `SNOOZE` / `TODO_COMPLETE` 广播，含冷重启恢复）
- **提醒 UI**：
  - 模式 B：`feature/cron/reminder/OverlayPopupManager.kt`（纯原生 View + `WindowManager.TYPE_APPLICATION_OVERLAY`，返回 `OverlayShowResult`）
  - 模式 C：`feature/cron/reminder/ReminderAlertActivity.kt` → `FullscreenAlertScreen.kt`（锁屏点亮、屏蔽返回键、接管音量键）
- **音频、震动与通知**：
  - `core/audio/AudioVibrationEngine.kt`（内置短音效 `SoundPool` + 长音频/自定义 `MediaPlayer` + 渐强 + 超时保护）
  - `core/audio/NotificationHelper.kt` & `NotificationIdRegistry.kt`（4 个版本化渠道 + 命名空间 Tag 隔离）
  - `core/audio/CallStateDetector.kt`、`VibratorCompat.kt`
  - `core/common/AudioFileManager.kt`（`AudioCacheStats`，`filesDir/audio/`，10 MB 限制 + SHA-256 去重）

## 核心状态流转与跨组件链路

1. **三态执行路由（`ReminderForegroundService.launchQueuedItem`）**：
   - 前置通话检测：非测试触发且 `CallStateDetector.isInCallOrCommunication()` 为真时，按 `CallConflictPolicy` 直接 `SKIP` 或降级 `VIBRATE_ONLY`（短震 + 横幅）。
   - **模式 A（`NONE`）**：`showSilentNotification` 为真则发 `CHANNEL_REMINDER_POPUP` 横幅；调用 `AudioVibrationEngine.startFinite()`，受 `45s` 看门狗保护。
   - **模式 B（`TRANSIENT_OVERLAY`）**：`OverlayPopupManager.showOverlay()`；锁屏/息屏、无悬浮窗权限或 `addView` 异常时自动降级为留存横幅并记 `DEGRADED`；展示成功则按 `FIXED_DURATION`（结构化子协程定时）或 `FOLLOW_AUDIO`（音毕 + `1s`）淡出；轻触或待办点「✓ 已完成」立即取消执行协程并推进队列。
   - **模式 C（`FULLSCREEN_FLASH`）**：写入 `ReminderAlertStateHolder` → `AudioVibrationEngine.startInfinite()` → 发 `NOTIF_ID_FULLSCREEN_ALERT (1002)`（附 `FullScreenIntent` 与动作按钮）→ 若亮屏已解锁且用户开启 `allowFullscreenWhenUnlocked` 且有悬浮窗权限则直接 `startActivity(ReminderAlertActivity)` → 等待用户关闭/Snooze/完成待办或达到 `autoStopTimeoutMs` 自动停止。
2. **闲置收敛**：队列清空后 `settleIfIdle()` 释放 `PARTIAL_WAKE_LOCK`；若 `keepAliveServiceEnabled = true`，原地 `notify(1001)` 刷新「下次：XX」常驻守护通知，否则 `stopForeground` + `stopSelf()`。
3. **通知栏动作闭环**：点击通知按钮 → `ReminderActionReceiver` 立即取消 `1002` 或对应待办通知防僵尸残留 → 服务存活时热调 `ReminderForegroundService`，进程曾重启则在 `goAsync()` 内直接写库（完成待办或执行冷 Snooze 恢复）。

## 特殊约束、边界条件与耦合点

- **FGS 单一类型不可变红线**：`ReminderForegroundService` 仅在 `!foregroundStarted` 时调用 `startForegroundOnce()`（`FOREGROUND_SERVICE_TYPE_SPECIAL_USE`，`NOTIF_ID_FOREGROUND = 1001`），运行期严禁再次切类型；若首次 `startForeground` 被系统拒绝，立即交由 `FallbackReminderDeliverer` 保底续链。
- **通知渠道与防折叠机制**：4 个版本化 `v2` 渠道（`nuntia_daemon_v2` / `nuntia_reminder_popup_v2` / `nuntia_fullscreen_v2` / `nuntia_fallback_alert_v2`），初始化时自动删除旧版渠道；守护与业务提醒拆为 `group_nuntia_daemon` / `group_nuntia_reminders` 两个组；发横幅前扫描 `nm.activeNotifications` 按 Tag（`nuntia_task_<id>` / `nuntia_todo_<id>`）清旧、等待 `romStrategy.cancelBeforeRepostDelayMs`（原生 `0ms`，国产 ROM `80ms`）再以跨重启时间片种子递增 ID 发布，确保只留最新 1 条且不被 SystemUI 吞 Heads-up。
- **通知渠道静音 vs 自研音频**：`CHANNEL_REMINDER_POPUP` 与 `CHANNEL_FULLSCREEN` 设为 `setSound(null)` + `0ms` 空震动波形（仅触发 Heads-up 避免与自研引擎双重杂音），仅 `CHANNEL_FALLBACK_ALERT` 启用系统默认提示音与震动用于 FGS 被拦截保底。
- **音频引擎兜底**：`AudioVibrationEngine.startFinite()` 内置 `35s` 会话上限与 `AtomicBoolean` 保证完成回调恰好触发一次；内置短音效用 `SoundPool`（加载超时 `1.5s`、流分配失败自动无缝回退 `MediaPlayer`），尾音延时由 `computeShortSoundStepDelayMs()` 防止截断；`AudioChannel.NOTIFICATION` 遵循系统静音/震动模式。
- **锁屏全屏与音量键**：`ReminderAlertActivity` 强制深色主题、拦截 `BackHandler`；当 `alertStateHolder.activeAlert` 变为 `null` 时自动 `finish()`。

## 待人工确认

1. `OverlayPopupManager` 硬编码了深色卡片配色（`#ED191D2E` / `#34D399`），不随应用浅色/动态取色主题变化，是否为刻意保持高对比度的视觉设计？
2. `AudioFileManager` 仅在 `TaskRepository` / `TodoRepository` 保存或删除时触发孤儿清理，且允许导入扩展名包含 `mp3/ogg/wav/m4a/aac/flac`（未知扩展名落为 `.audio`），是否有需要收紧格式白名单的计划？
