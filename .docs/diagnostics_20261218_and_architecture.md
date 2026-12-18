# Nuntia v1.4.0 日志深度诊断报告（2026-12-18）与完整运行机制说明

> **文档日期**：2026-12-18  
> **样本来源**：`.logs/nuntia_diagnostics_20261218_112938.txt`  
> **覆盖周期**：`2026-12-11 11:30:00` ~ `2026-12-18 11:20:00`（近 7 日，共 339 条有效记录）  
> **运行环境**：`v1.4.0 (versionCode=10)` · `Xiaomi 2211133C` · `Android 16 (API 36)` · 小米 HyperOS / MIUI 适配模式

---

## 第一部分：2026-12-18 日志深度诊断与潜在问题分析

### 1.1 整体运行健康度总览

* **调度稳定性结论**：结合人工核对（周末及午间空白时段均为主动开启暂停），**`v1.4.0` 的 4 槽 `setAlarmClock()` 调度核心在近 7 天内实际实现了 0 次异常断链、0 次超阈值漏报（`MISSED = 0`）、0 次运行异常（`FAILED = 0`）**。
* **核心指标分布**：
  * **记录总量**：339 条（自动完成 210 / 用户关闭 23 / 降级 106 / 错过不超发 0 / 跳过 0 / 稍后 0 / 超时 0 / 异常 0）
  * **任务分布**：`20-20-20 护眼提醒` 221 条、`整点补水提醒` 70 条、`工作日久坐起身拉伸` 48 条
  * **唤醒 API**：`AlarmManager.setAlarmClock` 339/339（100%），均落在主槽 `#0`
  * **分屏态延迟表现**：

| 屏幕状态 | 触发次数 | 均值延迟 | 中位数 (P50) | P95 延迟 | 最大延迟 | `>= 500ms` | `>= 1000ms` |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| 亮屏解锁 | 238 | `+56.9ms` | `+54ms` | `+116ms` | `+151ms` | 0 | 0 |
| 亮屏锁屏 | 2 | `+61.5ms` | `+78ms` | `+78ms` | `+78ms` | 0 | 0 |
| 息屏 | 99 | `+327.3ms` | `+67ms` | `+1366ms` | `+1726ms` | 22 | 18 |
| **合计** | **339** | **`+135.9ms`** | **`+57ms`** | **`+1118ms`** | **`+1726ms`** | **22** | **18** |

---

### 1.2 已确认的潜在问题清单（按优先级排序）

#### 【P1 · 源码实锤缺陷】并发整点「轻触关闭模式 B」存在吞掉同批下一条队列任务的风险

* **日志证据**：
  * 7 天内 `09:00 ~ 21:00` 共触发 71 个整点。
  * **65 个非 `USER_DISMISSED` 的整点**：`整点补水提醒`（模式 A）与 `20-20-20 护眼提醒`（模式 B）100% 成对触发（65/65，无一丢失）。
  * **5 个发生 `USER_DISMISSED`（轻触模式 B 提前关闭）的整点**：唯独 **`2026-12-17 18:00:00`（`#031`）** 仅记录了 `20-20-20 护眼提醒 [USER_DISMISSED]`，同批次排队的 `整点补水提醒` 彻底消失，且无任何 `AUTO_COMPLETED` / `SKIPPED` / `MISSED` / `FAILED` 痕迹。
  * 经用户确认，该时刻大概率确实主动轻触关闭了护眼轻弹窗。
* **源码根因（3 处已确认并发/重入漏洞）**：
  1. **淡出期可连点重入**：`OverlayPopupManager.kt`（L165–L168）的 `setOnClickListener` 在 180ms 淡出动画结束移除 View 之前，未将 `isClickable = false` 也无 `AtomicBoolean` 一次性守卫，用户快速连点或淡出期误触会多次回调 `onTapDismiss()`。
  2. **提前关闭缺少防重入与协程串行锁**：`ReminderForegroundService.kt`（L688–L708）的 `handleOverlayEarlyDismiss()` 未加 `Mutex` 与队列推进串行化，也未在主线程立即消费清空 `activeTaskEntity` / `activeQueuedItem`。发生重入或与自动淡出收尾碰撞时，二次进入会重复触发 `advanceQueue(withGap = true)` 及 `currentExecutionJob?.cancel()`，直接把已出队或刚启动的下一条队列任务（如 `整点补水提醒`）以 `CancellationException` 静默取消且不写任何日志。
  3. **孤儿定时协程未联动取消**：`ReminderForegroundService.kt`（L642–L651）的 `dismissTimer` 挂在 `serviceScope` 而非当前执行协程作用域下；当提前关闭取消 `currentExecutionJob` 时，该 `dismissTimer` 不会被取消，到期后会滞后误调一次 `overlayPopupManager.dismiss()`。

---

#### 【P1 · 运行态高危隐患】`电池无限制=关` 导致 HyperOS 7 天内高频查杀进程 8 次，且报告总览存在「虚假健康」盲区

* **日志证据**：
  * 全部 339 条记录均显示 `电池无限制=关`。
  * 追踪每条记录中 `上次退出` 字段的时间戳跳变，**7 天内共新增 8 次进程被系统清理退出**，全部为 `OTHER(系统清理)`，最快两次相隔仅 **44 分钟**：
    1. `12-12 00:58:00`（免打扰凌晨）
    2. `12-13 23:40:15`（周日深夜）
    3. `12-14 16:38:52`（16:30 ~ 16:40 间隙）
    4. `12-14 17:23:05`（**仅隔 44 分钟再次被杀**，17:20 ~ 17:30 间隙）
    5. `12-15 18:34:35`（18:30 ~ 18:40 间隙）
    6. `12-16 14:32:08`（14:30 ~ 14:40 间隙）
    7. `12-17 09:12:29`（09:00 ~ 09:20 间隙）
    8. `12-17 15:48:42`（15:40 ~ 16:00 间隙）
* **潜在风险**：
  1. **后台韧性隐患**：目前依赖 `ReminderForegroundService` 的 `START_STICKY` 在被杀后几秒至数分钟内抢先复活，才让下一轮闹钟继续走热分发。在未开启「电池无限制」的情况下，若后续 HyperOS 因低内存或深度省电延迟拉起 `START_STICKY`，极易退化为冷启动甚至遭遇 FGS 拦截。
  2. **诊断总览盲区**：`DiagnosticsReportFormatter.kt`（L76–L90）仅统计「热分发 / 冷启动」，**未统计近 7 日进程异常退出/重启次数（8 次）**，单看报告头部容易产生“进程 7 天未死过”的误判。
  3. **查杀原因信息不足**：`TriggerEnvSnapshotCollector.kt`（L160–L175）仅映射了 `ApplicationExitInfo.reason`（输出 `OTHER(系统清理)`），未摘录 `ApplicationExitInfo.description` 精简关键词（HyperOS 常在其中标注如 `miui_memory`、`kill background` 等具体查杀源头）。

---

#### 【P2 · 可观测性盲区】用户主动暂停 / 停用 / 单次跳过无审计记录，事后无法与静默断链区分

* **日志证据**：
  * 出现三段无任何日志留痕的空白窗口：
    * `12-12 (周六) 15:00` ~ `12-13 (周日) 22:20`（连续 42 小时，预期 84 次）
    * `12-14 (周一) 13:20 ~ 13:30`（护眼 + 久坐，2 次）
    * `12-16 (周三) 13:20 ~ 13:30`（护眼 + 久坐，2 次）
  * 经用户确认，上述时段大概率是主动开启了暂停。
* **源码原因**：`CronTriggerCalculator.kt`（L74）通过将基准时间推进至 `globalPauseUntilMillis` 之后实现零唤醒跳过，`HomeViewModel.setGlobalPauseMinutes()`、`TaskRepository.toggleEnabled()` 与 `toggleSkipNext()` 均不写操作审计日志，导致单看诊断报告无法一眼区分“用户主动暂停”与“未知原因静默漏触发”。

---

#### 【P2 · 边界细节】4 次瞬时 `悬浮窗=关`（3 次触发 `OverlayDegraded`），且未区分无权限与窗口异常

* **日志证据**：全程 335 次 `悬浮窗=开`，但在 3 个亮屏解锁瞬间（`12-12 11:40`、`12-15 16:00`、`12-15 17:30`）`Settings.canDrawOverlays()` 瞬时返回 `false`，随后下一轮自动恢复为 `开`。期间 3 次模式 B 提醒均无缝降级为 `NotificationManager.notify(OverlayDegraded)`，未丢提醒。
* **原因分析**：Android 16 + HyperOS 在支付密码框、银行 App、系统安全授权弹窗或声明 `HIDE_NON_SYSTEM_OVERLAY_WINDOWS` 的防遮挡窗口下，会临时收紧悬浮窗状态。
* **细节改进点**：
  1. `ReminderForegroundService.kt`（L624–L635）将 `DEGRADED_NO_PERMISSION` 与 `DEGRADED_ERROR`（`windowManager.addView` 抛异常）合并记为同一文案与 `deliveryApi`，未记录真实异常类名，不利于未来定位 `BadTokenException` / `SecurityException`。
  2. 降级横幅设置了 `timeoutAfterMs = task.popupDurationMs`（数秒后自动撤回），用户在安全输入场景下可能来不及查看，撤回后通知栏亦不留痕。

---

#### 【P3 · 指标精度与轻度兼容项】

1. **并发任务延迟时间戳失真**：`ReminderForegroundService.kt`（L383–L392）中同批到期任务共用入口 `now` 作为 `triggeredAt`，导致串行排队的后置任务（如整点补水）与前置任务（护眼）显示完全一致的毫秒延迟，掩盖了实际排队呈递耗时。
2. **息屏唤醒长尾属系统正常特征**：全部 22 次 `>= 500ms`（18 次 `>= 1s`，最大 `1.73s`）均发生在息屏态，属于 HyperOS 息屏浅睡态 CPU 唤醒调度抖动，在提醒场景下完全可接受。
3. **通话/会议降级 API 覆盖补全**：18 次 `InCall` 降级均落在工作日正常会议时段，工作稳定；但 `CallStateDetector.kt`（L15–L21）在 Android 13+（API 33+）可补充兼容 `MODE_COMMUNICATION_REDIRECT` 与 `MODE_CALL_REDIRECT`。

---

### 1.3 后续行动建议

* **设备侧（立即可做）**：在小米系统「应用信息 → 省电策略」中将 Nuntia 设为 **无限制**，消除每天 1~2 次的 `OTHER(系统清理)` 后台查杀。
* **代码侧（建议纳入 `v1.4.1` Patch 迭代）**：
  1. 修复 `OverlayPopupManager` 淡出期可连点 + `ReminderForegroundService.handleOverlayEarlyDismiss()` 并发重入吞任务 Bug，并将 `dismissTimer` 纳入当前执行协程结构化取消。
  2. `DiagnosticsReportFormatter` 总览增加「进程异常退出/重启次数」汇总；`TriggerEnvSnapshotCollector` 补充采集 `ApplicationExitInfo.description` 精简原因。
  3. 拆分 `OverlayDegraded` 的 `NO_PERMISSION` 与 `ERROR` 日志并保留异常类名；按需补充全局暂停/单次跳过的轻量审计记录。

---

## 第二部分：核心原理答疑与完整运行机制（App ↔ Android OS）

### 2.1 关键认知澄清：为什么日志全是「热分发」，进程却死过 8 次？

* **「热分发 (`InProcess`)」的真实含义**：只表示**闹钟响起的那一瞬间**，内存中的静态引用 `ReminderForegroundService.activeInstance != null`（服务刚好活着），因此直接内存回调，不走 `startForegroundService()`。
* **「进程死亡」的铁证**：`TriggerEnvSnapshotCollector` 通过 `ActivityManager.getHistoricalProcessExitReasons()` 读取 OS 记录的上次进程终止时间，并缓存在进程内。日志里该时间戳跳变了 8 次，证明进程确实重启了 8 次。
* **典型时间线还原（以 `2026-12-17 15:40 → 16:00` 为例）**：
  1. `15:40:00`：老进程存活，正常触发。
  2. `15:48:42`：因 `电池无限制=关`，HyperOS 杀掉老进程（`REASON_OTHER`），内存清空。
  3. `15:48:4x ~ 15:59:xx`：OS AMS 依据 `START_STICKY`（或看门狗 Job / 前台打开）在 16:00 前悄悄重建新进程并拉起 `ReminderForegroundService`，执行 `onStartCommand(null)` 补挂 4 槽闹钟，`activeInstance` 重新就位。
  4. `16:00:00`：闹钟准点触发，落入 `AlarmReceiver` 时新进程服务已活着 → 记为 `热分发(InProcess)`，同时新进程读到的 `上次退出` 变为 `12-17 15:48:42`。

> **结论**：不是进程没死过，而是**死在两次提醒的空档期，又在下一次提醒前抢先复活了**。

---

### 2.2 Nuntia v1.4.0「5 层保活与防断链防御体系」

在 Android 14–16 与国产定制 ROM 下，准点提醒的架构核心不是“死守进程永不被杀”，而是**将核心数据与唤醒凭证托管到 App 进程之外（磁盘 Room + OS `system_server`）**，做到「活着零延迟热分发、死了能准时拉活、拉活被拦也能保底通知并续链」。

| 防御层 | 机制名称 | 运行/托管位置 | 核心源码 | 核心作用 |
| :---: | :--- | :--- | :--- | :--- |
| **L1** | **4 槽滚动预埋闹钟**<br>(`AlarmManager.setAlarmClock`) | OS `AlarmManagerService`<br>+ 硬件 RTC 芯片 | `AlarmSlotPlanner.kt`<br>`AlarmScheduler.kt` | 最高优先级硬件唤醒，穿透 Doze 与息屏浅睡；最小堆多路归并预埋未来最多 **4 个去重槽位**（`9001..9004`），抗偶发广播丢失，触发时获 OS 后台启动豁免。 |
| **L2** | **常驻前台守护服务**<br>(`specialUse` + `START_STICKY`) | App 进程<br>（AMS 赋予前台高优先级） | `ReminderForegroundService.kt` | 活着时降低被杀权重、展示「下次：XX」、空闲 0% CPU / 0 WakeLock，并提供进程内热分发绕开后台启 FGS 限制；被杀后 `START_STICKY` 驱动 OS 自动重建并补挂闹钟。 |
| **L3** | **FGS 被拦应急保底**<br>(`goAsync` 直发横幅 + 续链) | OS 广播唤醒 App 进程<br>（10 秒窗口） | `AlarmReceiver.kt` | 进程死亡后若冷启动 `startForegroundService()` 被 ROM 拦截抛异常，在 10 秒 `goAsync()` 窗口内推进到期周期、直接发送普通高优横幅（不受 FGS 限制），并立即重挂下轮 4 槽防断链。 |
| **L4** | **原生系统看门狗**<br>(`JobScheduler`, 30m 周期) | OS `JobSchedulerService`<br>（`setPersisted(true)` 跨重启） | `ScheduleWatchdogScheduler.kt`<br>`ScheduleWatchdogJobService.kt` | 有开启任务时每 30 分钟（±10 分钟弹性窗口）巡检一次，断链时进程内直接补挂 4 槽并尽力同步守护；无开启任务时自动取消，空载零耗电。 |
| **L5** | **系统广播 & 前台入口自愈** | OS 静态广播 + App 前台 UI | `SystemBootReceiver.kt`<br>`MainActivity.kt`<br>`HomeViewModel.kt`<br>`PermissionHealthScreen.kt` | 监听开机、改时间/时区、覆盖更新、精确闹钟授权变更；每次返回 App (`ON_RESUME`)、首页倒计时检测异常、权限恢复时均自动触发轻量自愈并补记 `MISSED`。 |

---

### 2.3 App 与 Android OS 协作的完整运行闭环

```mermaid
flowchart TD
    subgraph Persist["持久化状态（进程死/重启均保留）"]
        DB["Room DB：任务配置 / nextTriggerAt / 日志"]
        DS["DataStore：守护开关 / 免打扰 / 全局暂停"]
    end

    subgraph OS["Android OS system_server（独立于 App 进程）"]
        AM["AlarmManagerService：4 槽硬件 RTC 闹钟 #0~#3"]
        JS["JobSchedulerService：30m 持久化看门狗 JOB=9501"]
        AMS["ActivityManagerService：START_STICKY 重建队列"]
        BR["系统静态广播：BOOT / TIME_SET / REPLACED / EXACT_PERM"]
    end

    subgraph App["Nuntia App 进程"]
        UI["UI / TaskRepository / MainActivity"]
        SCH["AlarmScheduler + AlarmSlotPlanner（Mutex 串行）"]
        RCV["AlarmReceiver.onReceive"]
        FGS["ReminderForegroundService（specialUse）"]
        Q["ReminderQueueManager + Overlay / Notify / AudioEngine"]
        WD["ScheduleWatchdogJobService"]
        BOOT["SystemBootReceiver"]
    end

    UI -->|"保存/修改任务"| DB
    UI -->|"rescheduleNext / ON_RESUME 自愈"| SCH
    SCH <-->|"读写 nextTriggerAt / 写入 MISSED"| DB
    SCH -->|"setAlarmClock 差量更新 4 槽"| AM
    SCH -->|"有开启任务时注册 / 空载取消"| JS

    AM -->|"硬件 RTC 到点唤醒广播"| RCV
    RCV -->|"activeInstance 存活（热分发）"| FGS
    RCV -->|"进程刚冷启动（startForegroundService）"| FGS
    RCV -.->|"FGS 被 ROM 拦截 → goAsync 10s 保底横幅"| SCH

    FGS -->|"1. 先推进 DB 下一周期 & 过期判 MISSED"| DB
    FGS -->|"2. 立即重挂下一轮 4 槽"| SCH
    FGS -->|"3. 再按优先级 C>B>A 串行执行 UI/播音"| Q
    Q -->|"完成后 settleIfIdle 释 WakeLock 回 0% CPU"| FGS

    AMS -.->|"进程被杀后 START_STICKY 拉起 intent=null"| FGS
    JS -.->|"每 30 分钟巡检自愈"| WD
    WD -->|"rescheduleIfStaleOrUnregistered"| SCH
    BR -.->|"开机/改时间/更新/权限恢复"| BOOT
    BOOT -->|"重算未来点 + 补记 MISSED + 续 4 槽"| SCH
```

#### 分阶段拆解说明

1. **阶段 A：排程写入（App → OS）**
   * 保存或修改任务时，`TaskRepository` 通过 `CronTriggerCalculator` 计算 `nextTriggerAt`（自动跳过免打扰和全局暂停）落盘 Room DB。
   * `AlarmScheduler` 在协程 `Mutex` 内调用 `AlarmSlotPlanner` 合并全部开启任务的正常周期与 Snooze，生成未来最多 4 个去重触发时刻，差量写入 OS `AlarmManager.setAlarmClock()`（撤回精确闹钟权限时自动降级 `setAndAllowWhileIdle()`），同时同步 30 分钟 `JobScheduler` 看门狗与通知栏常驻文案。
   * 从这一刻起，即便 App 进程立即被杀，数据在磁盘、4 个闹钟与看门狗都在 OS 进程中独立存活。

2. **阶段 B：准点唤醒与提醒执行（正常热分发链路）**
   * 硬件 RTC 到点唤醒 CPU，OS `AlarmManagerService` 向 `AlarmReceiver` 投递槽位广播。
   * `AlarmReceiver` 检测到 `ReminderForegroundService.activeInstance` 存活，直接进程内热调用 `onHotAlarmTrigger()`。
   * `ReminderForegroundService` 持有短时 `PARTIAL_WAKE_LOCK` 并进入 `triggerMutex` 串行锁，严格按 **「先续订、后执行」** 执行：
     1. 扫描到期任务，立即将 DB 中的 `nextTriggerAt` 推进至下一周期；延迟超过动态不超发阈值（精确态 5 分钟 / 非精确降级态 15 分钟）的直接记 `MISSED` 跳过不补发；
     2. 立即调用 `alarmScheduler.rescheduleNext()` 将后续 4 槽刷入 OS（保证后续 UI/音频哪怕异常也不断链）；
     3. 按优先级（模式 C 全屏 > 模式 B 轻弹窗 > 模式 A 通知）进入 `ReminderQueueManager`（通话/会议态由 `CallStateDetector` 降级轻震+横幅）；
     4. 逐条执行界面呈递与 `AudioVibrationEngine` 播音震动（受 45 秒硬超时看门狗保护），记录带权限快照的 `ReminderLog`。
   * 队列清空后，`settleIfIdle()` 释放 `WakeLock`，原地更新常驻通知为「下次：XX」，进程回到 0% CPU 静默待机。

3. **阶段 C：进程被系统杀掉后的 3 条兜底路径**
   * **路径 1（空档期被杀，本次日志中发生 8 次）**：OS 清理进程后，AMS 按 `START_STICKY` 自动重建服务并走 `onStartCommand(intent == null)` → 重挂 4 槽闹钟 → 下一轮提醒到达时无感切回热分发。
   * **路径 2（闹钟响时进程仍死）**：OS `AlarmManagerService` 拉起全新进程，执行 `NuntiaApplication.onCreate()` 初始化 Koin → `AlarmReceiver` 发现 `activeInstance == null` → 借助 `setAlarmClock()` 的临时豁免调用 `startForegroundService(ACTION_TRIGGER_DUE)` → 标记 `冷启动(ColdStart)` 走完执行链路。
   * **路径 3（冷启动拉 FGS 被国产 ROM 拦截）**：`startForegroundService()` 抛异常 → `AlarmReceiver` 切入 `goAsync()` 10 秒窗口 → 先推进周期防死循环 → 直接 `NotificationManager.notify()` 弹保底高优横幅（记 `DEGRADED / FallbackBanner`）→ 立刻重挂下一轮 4 槽。

4. **阶段 D：手机重启或极端断链自愈**
   * 手机重启会清空 OS 内存中的 `AlarmManager` 闹钟，但 Room DB、静态广播与 `setPersisted(true)` 的 `JobScheduler` 持久化保留。
   * 开机后由 `SystemBootReceiver` 重建 4 槽；若开机广播被厂商限制，则由 30 分钟 `ScheduleWatchdogJobService` 或下次打开 App 时 `MainActivity.ON_RESUME` 自动补链，并通过 `MissedCycleEstimator` 估算错过周期数写入 `MISSED` 审计记录。

---

### 2.4 后续优化与新增功能必须守住的 3 条架构铁律

1. **进程随时会死，状态真相永远在 Room / DataStore**：不要依赖内存对象（`activeInstance`、内存队列、协程计时器）维持跨周期状态；未来新增业务模块（如「待办」提醒）只需持久化触发时间并接入 `AlarmSlotPlanner` + `AlarmScheduler`，即可无缝复用整套 5 层防断链引擎。
2. **任何触发路径必须坚持「先推进 DB + 重挂 4 槽，再呈递 UI/音频」**：绝不因界面异常、用户手势取消或系统查杀导致后续调度链断裂。
3. **前台服务保持单一稳定 `specialUse` 类型**：仅在冷启动首次调用 `startForeground()`，其余文案更新一律走 `NotificationManager.notify()` 原地刷新，杜绝后台切换前台服务类型异常，同时严守应用商店合规红线（不引入 `USE_EXACT_ALARM` 与直弹式 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`）。
