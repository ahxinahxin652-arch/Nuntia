# Nuntia 版本发布历史（Version Lists）

> 按版本号从高到低倒序记录每次迭代的新增、优化与修复内容（遵循 `.docs/code_regular.md` 规范）。

---

## v2.4.1（2026-12-25）· 小迭代
### 优化（Changed）
- **设置页「闹钟预览」更名并补充实时槽位计数（`SettingsScreen` / `SettingsViewModel`）**：
  - 将「闹钟槽预览」精简更名为「闹钟预览」，右侧对齐「权限与指引」设计呈现实时槽位占比（如 `3/4`），随页面恢复、免打扰变更与备份导入自动刷新。
- **闹钟预览页新增方案 A 原地聚光灯展开交互、纯图标提醒标识与全横屏适配（`AlarmSlotPreviewScreen` / `AlarmSlotPreviewViewModel` / `AlarmSlotPlanner`）**：
  - 点击任意槽位卡片或横轴圆点可原地弹性展开聚光灯视图（选中节点放大高亮、45° 折线切换主色、其余槽位轻柔退隐），完整查看同秒合并的全部周期任务/待办/稍后提醒明细，且统一采用「来源标签 + 提醒形态图标 + 标题」纯图标表达，零冗余文字；点击空白或按返回键平滑复原；
  - 重构 `BoxWithConstraints` 响应式布局，依据实际可用宽高动态计算时间轴、卡片尺寸、底部按钮条与聚光灯展开位置，彻底解决横屏模式卡片裁切与挤压问题。

### 修复（Fixed）
- **彻底修复闹钟预览页点击「重排闹钟」时应用闪退的问题（`AlarmSlotPreviewScreen` / `AlarmSlotPreviewViewModel`）**：
  - 根因定位为 `viewModelScope`（不含 Compose `MonotonicFrameClock`）内执行了传入的 `Animatable.animateTo` 收回回调，触发 `IllegalStateException`；
  - 将收回动画严格收敛至 Compose 的 `rememberCoroutineScope()` 执行，完成后再触发纯数据层 `viewModel.rescheduleAlarms()`（附 `try / finally` 兜底复位加载态），重排过程零崩溃且动画流畅衔接。

---

## v2.4.0（2026-12-25）· 中迭代
### 新增（Added）
- **待办 Tab 极简等高叠层搜索功能（方案 A，`TodoScreen` / `TodoViewModel`）**：
  - 在待办顶栏右侧新增圆形搜索图标，点击后以「多选 > 搜索 > 常态」三态等高叠层无缝淡入胶囊搜索顶栏（列表高度零跳动，自动聚焦并协同全站软键盘收起，列表滚动即自动隐藏键盘）；
  - 同时检索全部待办标题与子任务内容并高亮匹配关键词：命中子任务时自动临时展开该待办（退出搜索不污染原有展开态），命中已完成项时自动展开归档卡，并与顶部筛选胶囊实时交集过滤；
  - 完备交互冲突仲裁：搜索态静默关闭卡片拖拽排序防止破坏全局排序顺序，同时完整保留搜索内长按多选（退出多选无缝回到原搜索词结果）、置顶/取消置顶、勾选完成、单删/批量删除及 Snackbar 撤销，返回键按「多选 → 搜索 → 常态」栈式退场。
- **设置页「闹钟槽预览」极简横轴时间线可视化页面（`AlarmSlotPreviewScreen` / `AlarmSlotPreviewViewModel` / `AlarmSlotPlanner` / `AlarmScheduler`）**：
  - 在设置页「外观与记录」分组、「触发日志与延迟诊断」正上方新增 `⏰ 闹钟槽预览` 入口；
  - 采用纯极简数据可视化构图（无多余调试噪音文字）：屏幕中央呈现水平时间轴，随实际槽位数量（0~4）自适应对称分布节点，通过零交叉 45° 折线交替延申至左上 / 左下 / 右上 / 右下悬浮卡片展示闹钟时间、倒计时与归属任务/待办（含同秒合批 `+N` 标记）；
  - 底部「重排闹钟」按钮调用 `AlarmScheduler.forceRescheduleAndInspectSlots()` 重新计算并挂槽，配合遵循 `LocalNuntiaMotion` 的三段式编排动效（收回 → 轴线高光扫描波 → 节点错峰弹入 → 折线生长 → 卡片交错弹性浮现）。

---

## v2.3.5（2026-12-25）· 小迭代
### 优化（Changed）
- **待办编辑页时间选择弹窗精简为纯表盘并齐平对齐标题布局（`NuntiaTimePickerDialog`）**：
  - 移除易引起模式切换卡顿与闪屏的手动键盘输入模式及左下角模式切换按钮，专注丝滑 12 小时制表盘选时与 Google Keep 风格互联形变「上午 / 下午」开关；
  - 移除外层 `fillMaxWidth()` 对话框横向拉伸，使弹窗紧贴 `280dp` 内容宽度，「选择时间」标题左缘与小时框左缘、底部操作栏右缘与「上午 / 下午」右缘严格齐平。
- **任务列表左滑执行频率面板去噪与两行语义排版（`HomeScreen`）**：
  - 移除左滑面板顶部的「触发频率」图标与说明文字，释放垂直空间并提升信息聚焦度；
  - 新增 `splitFrequencySummaryLines()`，对含逗号的复合频率（如「周一至周五 09:30 至 18:30，每小时第 30 分」）自动按逗号拆分为两行（首行展示时段窗口、次行以主色高亮展示重复节拍），并适当放宽揭示宽度至 `200dp` 减少截断。

---

## v2.3.4（2026-12-25）· 小迭代
### 优化（Changed）
- **待办 Tab 拖拽排序期间自动收起并锁定禁止展开所有待办条（`TodoScreen` / `TodoViewModel` / `NuntiaReorderableSubtaskList`）**：
  - 拖拽排序激活时立即无延迟收起所有已展开的待办条并锁定全页展开交互，且拖拽过程中实时按最新折叠行高（`68dp`）测算拖拽边界与跨行中线，彻底消除高度跳动干扰；
  - 开始拖动排序后永久清空待办条展开状态，结束拖拽松手时不恢复被关闭展开的待办条；同时完整保留「长按原地松手进入多选 → 退出多选后恢复原展开状态」的既有交互。
- **时钟弹窗「上午 / 下午」升级为 Google Keep 同款 Material 3 Expressive 互联形变开关（`NuntiaTimePickerDialog`）**：
  - 在表盘模式与键盘输入模式下统一采用 `2dp` 极细缝隙竖排互联按钮组，去除僵硬外框线；选中态经由 `ExpressiveMotionTokens` 弹性空间弹簧形变为全胶囊药丸，未选中态呈现外圆内微弧（`8dp`）互联半胶囊；
  - 按压瞬间内角收紧至 `4dp` 并伴随相邻按钮微幅弹性推挤回弹（总高度严格锁定与小时/分钟框齐平），容器色与文字色同步平滑过渡。

### 修复（Fixed）
- **彻底修复待办编辑页时钟弹窗切换「上午 / 下午」后表盘指针完全不动、小时/分钟切换动画失效的问题（`NuntiaTimePickerDialog`）**：
  - 根因定位为 Material 3 `1.4.0` 内部 `AnalogTimePickerState` 在切换上下午修改 `hour ± 12` 时重新赋值非状态字段 `anim = Animatable(...)`，导致绘制层快照订阅丢失；
  - 重构为自研单一不可变 `Animatable` 指针状态机 `NuntiaAnalogDialState`，确保任意次切换上午/下午后，表盘拖动跟手、点击最短弧回弹、小时→分钟自动切换及离屏 `BlendMode` 数字反色均永久稳定生效。

---

## v2.3.3（2026-12-25）· 小迭代
### 优化（Changed）
- **待办多选模式勾选热区精准限定至卡片右侧 1/3（`TodoScreen`）**：
  - 多选态下关闭待办卡片左侧 2/3 区域的点击响应，仅在卡片最右侧 1/3 专属热区（覆盖右侧多选方框）响应勾选/取消勾选，兼顾单手便捷点选与浏览/滑动防误触；长按卡片任意位置仍可顺畅触发拖拽排序。

### 修复（Fixed）
- **彻底修复待办与子任务拖拽排序松手后短暂闪现原位/错位文字的闪屏问题（`NuntiaReorderableSubtaskList` / `TodoDao` / `TodoRepository`）**：
  - 在 `NuntiaReorderableSubtaskList` 中引入同帧乐观键序（`pendingOrderKeys`）、按稳定业务键索引行高及独立兄弟位移动画 `Animatable`（松手即刻 `snapTo(0f)`），消除松手归零偏移至异步数据库回流间的 1–3 帧旧序闪屏；
  - 将 `TodoDao.updateSortOrdersInTransaction()` 升级为 `@Transaction` 原子事务批量更新，杜绝 Room 逐行 `UPDATE` 触发中间乱序 `Flow` 回流导致的画面跳动。

---

## v2.3.2（2026-12-25）· 小迭代
### 优化（Changed）
- **待办多选顶栏极致精简与等高无跳动丝滑退场（`TodoScreen` / `TodoViewModel`）**：
  - 精简多选顶栏：移除提示副标题、移除高风险「全选」按钮、去掉「删除」文字仅保留垃圾箱图标；
  - 将多选顶栏改为与 `NuntiaTabTopBar` `matchParentSize()` 等高叠层交叉淡入淡出，彻底消除进入/退出多选时待办列表整体上下跳动；
  - 退场过渡期冻结最后一次非零已选计数快照，并同步对卡片底色与描边做平滑色彩插值，彻底修复退出多选时闪跳显示「已选 0 项」的卡顿感。
- **待办多选空间解耦防误完成重构（方案 P1 + 0 项自动退出 + 450ms 护盾）**：
  - 进入多选态后平滑收起左侧完成圆框并将多选方框移至最右侧（原 `···` 位置），从物理位置彻底隔绝多选与完成勾选；保留取消勾选至 0 项时自动退出多选，并叠加退出后 450ms 左侧完成圆框防误触冷却护盾，杜绝惯性连点误完成多子任务待办。

### 修复（Fixed）
- **修复待办编辑页点击子任务输入框时光标先跳末尾再跳回首位的问题（`TodoEditorScreen`）**：
  - 移除未聚焦态拦截覆盖层，使子任务 `NuntiaSingleLineTextField` 与标题输入框一致直接接收轻触坐标，点在哪个字光标即精准落在哪个字，同时完整保留 260ms 长按无手柄拖拽排序。

---

## v2.3.1（2026-12-25）· 小迭代
### 优化（Changed）
- **待办卡片严格单行等高与无提醒卡片极致去噪（`TodoScreen`）**：
  - 将所有待办卡片头部锁定统一固定高度 `68dp`（对齐任务卡片视觉节奏），标题强制 `maxLines = 1` 单行省略；展开态子任务行同步锁定 `44dp` 单行省略；
  - 彻底移除无提醒待办卡片下方多余的「纯核对清单 / 随时清单」副标题文字，使单行标题居中展示、整页视觉干净齐整。
- **待办卡片四态语义边框配色与跨年时间精简格式 T2（`TodoViewModel` / `TodoScreen` / `Color`）**：
  - 未完成待办（置顶与待完成分组均生效）按紧迫度呈现清晰四态边框、勾选环与时间徽章：**已逾期（红色）**、**今日到期（黄色警告）**、**明天及以后（淡蓝色）**、**无提醒（柔和灰色）**；
  - 升级待办提醒时间格式化器 `formatTodoScheduleBadge()`（方案 T2）：当年内继续展示「今天 / 明天 / 月日 + 上午/下午 hh:mm」，跨年（如 2013 年或 2033 年）精简展示 `yyyy年MM月dd日`，告别冗长截断。

---

## v2.3.0（2026-12-25）· 中迭代
### 新增（Added）
- **待办组内长按拖拽排序与 Google Keep 增强版批量删除（`NuntiaReorderableSubtaskList` / `TodoScreen` / `TodoViewModel` / `TodoRepository`）**：
  - 复用 `NuntiaReorderableSubtaskList` 并新增 `LocalNestedDragGuard` 嵌套手势仲裁，实现「置顶」与「待完成」组内长按无手柄浮起拖拽排序（`LONG_PRESS` + `CLOCK_TICK` 触觉反馈，与展开态子任务长按排序零冲突），松手固化 `sort_order` 持久化；「已完成」项不可拖拽排序；
  - 落地 Google Keep 增强版双态长按交互（方案 M1 升级版）：常态下长按不松手直接拖动即排序，原地松手无缝进入多选批量删除模式（顶栏平滑切换为 `✕ 已选 N 项 · 全选 · 删除` 上下文栏，并自动隐藏右下角 `+` 按钮、支持系统返回键退出）；**在多选模式下依然支持随时长按「置顶 / 待完成」卡片拖拽排序**，边整理顺序边勾选批量清理，删除后支持底部 Snackbar 一键「撤销」恢复全部已删待办。
- **待办三分组纯算法排序引擎与 Room v5 无损迁移（`TodoListSorter` / `NuntiaDatabase.MIGRATION_4_5` / `BackupModels`）**：
  - 数据库无损升级至 v5（`todo_items` 新增 `pinned_at` 列并同步离线 JSON 备份兼容）；
  - 实现极简三分组排序规则：「置顶」默认后置顶在上（`pinned_at DESC`），「待完成」采用方案 S1（有提醒按提醒时间升序优先，随时清单按创建时间倒序沉底，手工拖拽后稳定保留顺序），「已完成」按完成时间倒序（`completed_at DESC`）。

### 优化（Changed）
- **待办 Tab 分组标签极致精简与首屏密度提升（`TodoScreen` / `TodoViewModel`）**：
  - 将原 6 个分散分组标签（已置顶 / 已逾期 / 今天 / 即将到来 / 随时清单 / 已完成）精简合并为 **「置顶 / 待完成 / 已完成」三大极简分组**（已逾期事项继续通过卡片红框与红字时间徽章强提醒），并微调卡片垂直内边距，使首屏展示容量大幅提升至 7–8 条。

---

## v2.2.0（2026-12-24）· 中迭代
### 新增（Added）
- **跨页面可复用「无手柄长按浮起拖拽排序」子任务组件（`NuntiaReorderableSubtaskList` / `TodoScreen` / `TodoEditorScreen`）**：
  - 抽离全应用唯一可复用拖拽排序组件 `NuntiaReorderableSubtaskList`（方案 B），在**待办 Tab 展开子任务区**与**待办编辑页子任务录入区**共用同一套底层手势、可变行高槽位测算、弹簧让位与原生触觉反馈；
  - 保持子任务行零额外手柄图标的极致纯净外观：长按任意子任务行约 260ms 即触发 `LONG_PRESS` 震动与柔和浮起放大（并自动收起软键盘），跨行换位触发 `CLOCK_TICK` 轻震，松手自动落位保存且绝不误触发勾选或干扰外层滚动。
- **待办「固定（置顶）」置顶分组与 Room v4 无损迁移（`NuntiaDatabase.MIGRATION_3_4` / `TodoViewModel` / `TodoScreen` / `TodoEditorScreen` / `BackupModels`）**：
  - 数据库无损升级至 v4（`todo_items` 新增 `is_pinned` 字段，JSON 离线备份完整同步并向后兼容旧备份）；
  - 未完成待办置顶后自动跃升至列表最顶部「已置顶 · N」分组（若同时已逾期仍保留红框与红字提醒）；待办卡片条本身保持极简不放多余图标，置顶/取消置顶入口收敛至待办 Tab `···` 底部抽屉与待办编辑页顶栏图钉按钮。

### 优化（Changed）
- **任务编辑页「频率 / 下次」摘要区升级为整块大热区点击预览（`TaskEditorScreen`）**：
  - 将原先仅落在右下角小字「预览 5 次 ›」上的点击范围扩展至整个频率与下次触发摘要区域，单手轻触任意位置即可拉起未来 5 次时刻表抽屉。
- **收紧待办列表各分组标签与下方待办条间距（`TodoScreen`）**：
  - 重构列表垂直间距层级为「分组标签与首卡 `4dp`、同组卡间 `8dp`、跨组间距 `14dp`」，彻底消除原先 `12dp` 标签疏离感，强化视觉归属并显著提升同屏信息密度。

---

## v2.1.2（2026-12-24）· 小迭代
### 优化（Changed）
- **任务编辑页定时规则「快捷构建」升级与极简预览区重构（`CronTemplates` / `TaskEditorScreen`）**：
  - 保留右上角「快捷构建 / 手写 Cron」切换交互，将快捷构建 2×2 模板全面升级为覆盖间隔/每日/每周/每月四类高频规则：**每 20 分钟**（`*/20 8-10 * * 1-5`）、**工作日 09:00**（`0 9 * * 1-5`）、**每周五 10:00**（`0 10 * * 5`）、**每月 15 日**（`0 9 15 * *`），并支持当前匹配项选中高亮，方便 Cron 新手一键填入后按需微调时段；
  - 彻底移除风格割裂的荧光绿折叠预览条，重构为同色系极细分割线摘要区：完整多行展示中文自然语言执行频率（绝不截断），底部一行展示「下次触发」与右侧「预览 5 次 ›」，点击平滑拉起 `NuntiaBottomSheet` 竖排展示当前 Cron 表达式、频率描述与未来 5 次预计触发时刻表。
- **待办列表「已完成」区重构为一体化归档收纳卡与丝滑展开动画（`TodoScreen`）**：
  - 将原先割裂的「已完成」独立按钮条与分散的半透明卡片合并为同一张 `20dp` 圆角一体化归档收纳卡（`CompletedTodoArchiveCard`），内部以 `0.5dp` 极细分割线自然承托每条已完成待办，并告别整卡发虚半透明；
  - 为展开/收起补齐遵循 `LocalNuntiaMotion` 的顶部锚点 `AnimatedVisibility` 垂直生长 + 淡入淡出动画、顶部分割线淡入与箭头平滑旋转，同时保留内部子任务手风琴二次展开与勾选恢复能力。

---

## v2.1.1（2026-12-24）· 小迭代
### 新增（Added）
- **Google Keep 风格 12 小时制（上午 / 下午）时间选择器组件（`NuntiaTimePickerDialog` / `formatTwelveHourTime`）**：
  - 基于 Material 3 官方 `TimePickerDialog`、`TimePicker(is24Hour = false)` 与 `TimeInput` 构建单圈 12 刻度表盘与竖排「上午 / 下午」分段切换，彻底取代 24 刻度拥挤双圈表盘；
  - 完整保留原生时钟指针最短弧平滑回弹、选中数字实时反色、选完小时自动切分钟及左下角「表盘 / 键盘输入」模式切换动画，并按简体中文资源兜底确保任意系统语言下均显示「上午 / 下午」；
  - 补齐与 Google Keep / Google 时钟一致的原生触觉反馈（表盘步进 `CLOCK_TICK`，切换上午/下午、小时/分钟与输入模式 `CONTEXT_CLICK`），并在键盘输入模式下自动协同收起软键盘。
- **全应用统一软键盘收起与焦点协调基础设施（`NuntiaKeyboardDismiss` / `NuntiaInputController` / `NuntiaTextFields`）**：
  - 新增全局可复用 `NuntiaInputController`（`LocalNuntiaInputController`）、`Modifier.nuntiaDismissKeyboardOnOutsideTap()`、`Modifier.nuntiaKeepKeyboardOnTap()` 与 `NuntiaKeyboardDismissBox`，在 `PointerEventPass.Initial` 阶段监听轻触并结合 `WindowInsetsCompat.Type.ime()` 兼容 Gboard 及所有第三方 Android 输入法；
  - 升级 `NuntiaSingleLineTextField` 与 `NuntiaOutlinedSingleLineTextField`，内置热区自动注册、焦点追踪、离场自动收起键盘及默认 `ImeAction.Done` 一键收起能力，统一覆盖「点击空白处 / 点击其他按钮控件 / 切换路由页面 / 输入框离场」全场景自动收起软键盘；「添加子任务」按钮标记保活热区，连续录入无键盘闪烁。

### 优化（Changed）
- **待办提醒时间全链路升级为中文 12 小时制「上午 / 下午」显示（`TodoEditorScreen` / `TodoViewModel`）**：
  - 待办编辑页大号时刻胶囊同步展示「上午 / 下午 + 12 小时制等宽时刻」（如 `上午 09:30`、`下午 03:30`），待办列表页卡片时间徽章统一展示 `今天 上午 09:30`、`明天 下午 03:30` 等一致格式。

### 修复（Fixed）
- **修复编辑页弹出软键盘遮挡底部内容且无法收起的问题（`MainActivity` / `TodoEditorScreen` / `TaskEditorScreen` / `NuntiaBottomSheet`）**：
  - 为 `NavHost` 补齐 `consumeWindowInsets(innerPadding)`，并为待办编辑页与任务编辑页接入 `imePadding()`，确保软键盘弹出时视口与 Snackbar 平滑避让键盘且无底部双重留白，随时可滚动至底部区域并点击任意空白或按钮收起键盘。

---

## v2.1.0（2026-12-23）· 中迭代
### 优化（Changed）
- **设置页图标语义对齐与文案精炼（`SettingsScreen`）**：
  - 「亮屏解锁时强弹全屏」精简为 7 字 `解锁时强弹全屏` 并补充 `Fullscreen` 图标；
  - 「后台常驻守护」采用更具守护语义的 `Shield` 盾牌图标；「权限体检与保活指引」精简更名为 `权限与指引` 并切换为 `FactCheck` 核验清单图标。
- **任务列表卡片极简去噪、左滑查看完整频率与 60× 降频省电调度（`HomeScreen` / `HomeViewModel`）**：
  - 彻底去除「轻弹窗 / 轻提示 / 强闹钟」文字，将提醒方式图标（弹窗 / 铃铛 / 闹钟）置标题左侧替代圆点；
  - 采用双行柔和轻胶囊展示分钟级倒计时（不再显示秒数，小于 1 分钟统一显示 `1 分钟后`，消除宽度跳动）；
  - 隐藏卡片内被截断的频率长文，改为支持无过冲磁吸左滑卡片在右侧柔和面板完整查看触发频率（同屏最多展开 1 条，滚动或点击自动合起）；
  - 重构 `HomeViewModel` 实时计数为冷流整分钟边界对齐刷新（挂载 `SharingStarted.WhileSubscribed(5_000)` 退后台自动冻结，前台刷新频率直降 60 倍）。
- **待办列表卡片极简去噪与事件驱动省电刷新（`TodoScreen` / `TodoViewModel`）**：
  - 去掉待办卡片的「强闹钟 / 轻弹窗 / 轻提示」文字以及 `· 2 小时 14 分后`、`已逾期 1 小时 4 分 ·` 等冗余倒计时/逾期拼接，仅保留「提醒方式图标 + 简洁时间」（已逾期保持语义红高亮）；
  - 将 `TodoViewModel` 改为对齐最近待办到期点、整分钟或跨天 00:00 边界的省电冷流刷新。

---

## v2.0.2（2026-12-23）· 小迭代
### 优化（Changed）
- **待办编辑页「提醒时间」重构为极简瑞士大字号时刻卡片（`TodoEditorScreen` / `TodoEditorViewModel`）**：
  - 移除冗余的「1 小时后 / 明早 08:00」2×2 快捷时间预设与「单次准点提醒」预览条，以及关闭态赘余说明文案；
  - 采用 `36sp` 等宽大号可点击时刻胶囊（轻底色 + 细描边 + 右箭头直觉暗示可点击，零文字噪点）配右侧相对倒计时/过期胶囊，下方搭配同质感日期选择条（含星期与今天/明天语义提示），视觉重心饱满克制。

### 修复（Fixed）
- **修复编辑「未开启提醒」待办时时间开关先从开闪变为关的体验缺陷（`TodoEditorViewModel` / `TodoEditorScreen`）**：
  - 引入编辑态首帧加载门控（`isLoading` / `isHydrating`），读取已有待办期间保持干净背景占位，待 Room 真实数据返回后一步到位渲染正确开关与展开状态，彻底消除开关跳变与表单塌缩。
- **修复日期选择器从手动输入切回日历模式时的展开抽搐问题（`TodoEditorScreen`）**：
  - 为 Material 3 `DatePicker` 设置 `showModeToggle = false` 并锁定 `DisplayMode.Picker` 纯日历模式，规避 `AnimatedContent` 高度变化、`Dialog` 居中重测与软键盘异步收起叠加导致的画面抽搐。

---

## v2.0.1（2026-12-23）· 小迭代
### 新增（Added）
- **全应用统一自定义底部抽屉组件（`NuntiaBottomSheet`）**：
  - 彻底替换全应用 6 个页面共 8 处 Material 3 原生 `ModalBottomSheet`，将垂直拖拽偏移量严格单向钳制在 `[0, +∞)`，消除抽屉上拉到顶后往上弹起再回落的弹性过冲手感；兼容内部长列表滚动（日志详情）与环形免打扰表盘（`DndSleepDial`）拖拽手势，入场/退场时长统一遵循 `LocalNuntiaMotion`。
- **全应用统一单行定高输入组件（`NuntiaSingleLineTextField` / `NuntiaOutlinedSingleLineTextField`）**：
  - 统一收敛定时任务编辑页（标题、补充说明、Cron 规则）与待办编辑页（待办标题、子任务项）全部 5 处输入框，允许占位提示语与输入文本采用不同字号/字族，但通过外层固定高度、严格单行约束（禁止折行及自动过滤换行符）与占位符单行省略，彻底消除输入前后及长提示语导致的输入框高度跳动。
- **全应用统一无闪白添加悬浮按钮组件（`NuntiaAddFab`）**：
  - 将「任务 / 待办」右下角添加按钮抽离为唯一可复用组件并托管于顶层宿主 `Scaffold`（配套共享 `LocalNuntiaSnackbarHostState` 协调防遮挡），在「流畅 / 极速」动画档位下切换一级 Tab 时完全免疫页面淡出/延迟淡入，彻底消除右下角添加按钮闪白出现的问题，同时完整保留按钮自身按压水波纹与抬升阴影交互动画。

---

## v2.0.0（2026-12-23）· 大迭代
### 新增（Added）
- **全新独立「待办（Todo）」核心业务模块（`TodoScreen` / `TodoViewModel` / `TodoEditorScreen` / `TodoEditorViewModel`）**：
  - **时间紧迫度分组与平滑折叠子任务清单**：替代底部中置 Tab 占位页，按「已逾期 / 今天 / 即将到来 / 随时清单 / 已完成」自动归类并提供顶部快捷筛选胶囊；点击待办卡片平滑展开/收起子任务手风琴（遵循 `LocalNuntiaMotion` 顶部锚点过渡动画与稳定键值缓冲，消除滚屏抽搐），子任务采用 46dp 独立圆角行与 8dp 物理防误触间距；
  - **父子级联完成、子任务全满自动归入与一键撤销**：勾选父待办一键完成全部子任务；逐项勾选完成名下所有子任务（`N/N`）时自动将父待办归入「已完成」并解除待触发闹钟；底部 Snackbar 支持误触一键「撤销」精确恢复快照；
  - **对齐定时任务体系的待办编辑页（默认强闹钟 + 保留完整声音与细节）**：包含标题与防误触子任务录入、单次提醒时间设置（支持 2×2 快捷时间胶囊、日期/24h 时间选择器及无提醒纯清单开关）、三档可视化提醒方式（面向重要单次事项**默认选中「强闹钟」**）以及完整「声音与细节」配置与「保存并 5 秒后测试」。
- **通知栏 / 轻弹窗 / 强闹钟三端唯一「✓ 已完成」闭环与共享全屏强提醒界面（`FullscreenAlertScreen` / `OverlayPopupManager` / `NotificationHelper` / `ReminderActionReceiver`）**：
  - 待办提醒在通知栏横幅、模式 B 原生悬浮轻弹窗与模式 C 全屏强闹钟三处触点统一仅提供单一「✓ 已完成」操作按钮（无稍后提醒按钮），点击或右滑/长按后立即停音并一键完成该待办及全部子任务；
  - 模式 C 强闹钟与定时任务共享同一 `FullscreenAlertScreen` 组件，针对待办在标题下方展示宽间距子任务清单，并将底部防误触手势轨道切换为翡翠绿「标记已完成」；超时未处理时自动留存带「✓ 已完成」按钮的通知横幅并保持列表「已逾期」提示。
- **Room v3 无损数据库迁移与 JSON 备份 Schema v2（`TodoItemEntity` / `NuntiaDatabase.MIGRATION_2_3` / `BackupManager`）**：
  - 新增 `todo_items` 表并为 `reminder_logs` 扩展 `todo_id` 与 `source_type` 字段；离线 JSON 导入导出升级至 `schemaVersion = 2`（包含待办及全部子任务状态，且完全向后兼容 v1 备份文件），并实现任务与待办双表联合孤儿自定义音频回收。

### 优化（Changed）
- **全局 4 槽闹钟引擎与常驻守护通知融合单次待办调度（`AlarmSlotPlanner` / `AlarmScheduler` / `ScheduleSelfHealPolicy` / `ReminderForegroundService` / `FallbackReminderDeliverer`）**：
  - 将待触发单次待办纳入全局 4 槽 `setAlarmClock()` 最小堆归并预埋、断链自愈、过期不超发 `MISSED` 审计、FGS 受限有声保底横幅及 `JobScheduler` 30 分钟看门狗巡检；常驻守护通知副标题自动比较周期任务与单次待办展示全局最近一次触发时刻；
  - `NotificationIdRegistry` 引入 `ReminderSourceType` 命名空间隔离（`nuntia_task_<id>` 与 `nuntia_todo_<id>`），彻底杜绝相同主键 ID 下定时任务与待办通知相互覆盖或误取消。

---

## v1.5.0（2026-12-22）· 中迭代
### 新增（Added）
- **跨组件零空窗冷启动 WakeLock 交接与 `startForeground` 拒绝安全兜底（`AlarmWakeLockBridge` / `FallbackReminderDeliverer`）**：
  - `AlarmReceiver` 冷启动拉起前台服务前先获取 15 秒超时过渡 `PARTIAL_WAKE_LOCK`，待 `ReminderForegroundService` 接管自身唤醒锁后无缝释放，消除异步拉起 FGS 期间的系统广播锁释放休眠空窗；
  - `ReminderForegroundService.startForegroundOnce()` 捕获绑定失败时不再静默继续执行引发 5 秒超时崩溃，而是立即转交 `FallbackReminderDeliverer` 发送有声震动保底横幅、强制续挂 4 槽闹钟并安全退服。
- **模式 C 强提醒广播级通知栏动作接收器（`ReminderActionReceiver` / `AndroidManifest.xml`）**：
  - 将模式 C 常驻通知栏「关闭提醒 / 稍后提醒」按钮由 Android 8+ 后台易失效的 `PendingIntent.getService()` 全面升级为 `PendingIntent.getBroadcast()`；点击后第一时间撤除 `1002` 常驻通知彻底杜绝僵尸通知卡死，并支持服务存活热分发与进程重建后的冷态 Snooze 续排。
- **触发瞬间系统响铃模式与三通道音量百分比诊断快照（`TriggerEnvSnapshot` / `TriggerEnvSnapshotCollector`）**：
  - 每条触发日志现场快照新增实时采集系统响铃模式（正常/震动/静音）以及闹钟、通知、媒体三路音频流音量百分比（完全向后兼容历史 JSON 快照），在日志详情面板与 `.txt` 诊断报告中直观定位静音或零音量问题。

### 优化（Changed）
- **跨进程重启防碰撞通知引擎（`NotificationIdRegistry` / `NotificationHelper`）**：
  - `NotificationIdRegistry` 默认采用 100ms 时间片动态起始种子并绑定恒定任务 Tag（`nuntia_task_<id>`），发送横幅前直接扫描系统 `NotificationManager.activeNotifications` 实测清理同任务跨重启残留旧通知并等待 ROM 防合并延迟，彻底解决进程被清理重启后 ID 归零引发的横幅被吞与跨任务通知覆盖。
- **模式 B 悬浮窗受限降级横幅留存与窗口异常类名拆分（`OverlayPopupManager` / `ReminderForegroundService`）**：
  - 升级 `OverlayShowResult` 为密封接口，精确区分无权限/系统安全窗口临时限制（`OverlayDegraded`）与真实窗口挂载异常（`OverlayError:<ExceptionClass>`）；
  - 降级横幅取消 3 秒自动撤回（`timeoutAfterMs = null`），留存通知栏直至用户查阅或下次触发更新，防止安全密码输入场景下无痕漏看。

### 修复（Fixed）
- **修复内置短音效（风铃 750ms / 叮咚 650ms）被固定 450ms 提前释放硬截断及 `SoundPool` 流失败无声漏播的问题（`AudioVibrationEngine` / `BuiltInSound`）**：
  - 为 `BuiltInSound` 标注实测毫秒时长，动态计算末次尾音保护（时长 + 150ms）与连播防重叠间隔；当 `SoundPool.play()` 返回 `0`（流分配失败）时自动按剩余次数无缝回退至 `MediaPlayer` 续播。
- **修复模式 C 未授予全屏通知权限时单次触发重复写入两条日志的问题（`ReminderForegroundService`）**：
  - 将无全屏权限及异步音频异常统一收敛至当前执行态降级备注，在最终关闭、稍后提醒或超时结束时合并落库唯一一条日志记录，消除诊断统计重复计数。

---

## v1.4.6（2026-12-22）· 小迭代
### 修复（Fixed）
- **修复自愈重排误命中差量跳过缓存导致在途逾期闹钟空转 5 分钟漏报的问题（`AlarmScheduler` / `ScheduleSelfHealPolicy` / `AlarmReceiver`）**：
  - `AlarmReceiver` 收到系统闹钟广播消费槽位时立即失效内存槽位缓存；
  - 自愈触发（如 `TASK_STALE_EXACT_GRACE_EXCEEDED`）、系统事件恢复或首槽已到达时强制绕过差量跳过并以最小未来偏移重挂 `AlarmManager`，彻底消除自愈返回成功却零 IPC 空转直至超时的缺陷。
- **修复并发批次中轻触关闭模式 B 或结束模式 C 时重入竞态吞掉下一条排队任务的缺陷（`ReminderQueueManager` / `ReminderForegroundService` / `OverlayPopupManager`）**：
  - 为每次出队执行引入单调递增 `token` 两阶段原子完成认领机制与按 `token` 精准绑定的协程取消保护，确保单条提醒无论轻触连点、自动结束、超时或通知栏动作碰撞均仅推进一次队列、绝不误杀已出队的下一条任务；
  - `OverlayPopupManager` 增加 `AtomicBoolean` 一次性点击守卫与淡出期禁点保护，并将模式 B 定时淡出协程纳入结构化并发作用域随父任务联动销毁。
- **修复冷启动前台服务被拦截时保底横幅无声零震动导致漏感知的问题（`NotificationHelper` / `AlarmReceiver` / `strings.xml`）**：
  - 新增独立有声+震动保底提醒通知渠道 `nuntia_fallback_alert_v2`，在 `goAsync()` 兜底路径中联动通话避让策略同步触发任务震动与有声高优横幅提醒，并强制重挂后续 4 槽闹钟。
- **修复进程冷重启后非精确降级态过期阈值误缩为 5 分钟及副槽注册失败被缓存掩盖的问题（`TriggerExpiryPolicy` / `AlarmScheduler` / `SystemBootReceiver` / `TaskRepository`）**：
  - 当内存 `lastRegisteredAlarmApi` 为空时，自动结合实时 `canScheduleExactAlarms()` 授权真值推断有效调度 API（未授精确闹钟保持 15 分钟阈值），防止误杀等待系统批处理的合法提醒；
  - 仅在主槽与全部规划兜底槽均注册成功时才提交差量缓存，确保副槽偶发注册失败后可在后续巡检中自动补齐。

---

## v1.4.5（2026-12-21）· 小迭代
### 修复（Fixed）
- **恢复触发日志页列表调试信息（`LogsScreen`）**：还原日志列表行底部的分发路径、实际唤醒 API 与屏幕状态标签（如 `热分发 · setAlarmClock · 亮屏解锁`）以及 `.txt` 诊断报告导出原格式标识，方便真机直接排查调试。

---

## v1.4.4（2026-12-21）· 小迭代
### 优化（Changed）
- **全站界面文案极致去噪与术语统一**：
  - **编辑任务页（`TaskEditorScreen` / `TaskEditorViewModel`）**：保持定时规则结构不变，后续 4 次预计触发编号由 `2./3./4./5.` 升级为圆圈序号 `②/③/④/⑤`；精简测试按钮与导入音频提示文案。
  - **任务首页（`HomeScreen`）**：任务卡片标签与编辑页统一为「轻提示 / 轻弹窗 / 强闹钟」；精简全局暂停横幅、恢复调度文案、更多操作菜单及空态快速开始模板文案（隐藏原始 Cron 表达式）。
  - **设置页、权限页与隐私引导页（`SettingsScreen` / `PermissionHealthScreen` / `RomStrategies` / `PrivacyOnboardingScreen`）**：精简通话避让、实体音量键（移除残留 `（Snooze）`）、关于弹窗、ROM 系统策略名、手动核验复查弹窗与首次启动隐私说明。
  - **触发日志页（`LogsScreen`）**：日志列表外简内详——隐藏列表行底部的底层技术标签（点击单条详情弹窗与导出 `.txt` 报告仍完整保留全部诊断字段），并精简导出弹窗文案。

---

## v1.4.3（2026-12-21）· 小迭代
### 新增（Added）
- **极简 24 小时环形睡眠免打扰表盘（`DndSleepDial`）**：
  - 替换原有加减号步进器，采用极简瑞士表盘风格（保留 `0/6/12/18` 方位刻度与圆心免打扰总时长），支持拖拽月亮/太阳端点按 5 分钟步进吸附调节与拖拽高亮弧段整体平移，配合细腻触觉反馈与跨午夜自动标注「次日」，底部保存按钮精简为「保存免打扰时段」。

### 优化（Changed）
- **首页权限提示全量计入 7 项核心权限（`PermissionChecker` / `HomeScreen`）**：
  - 首页「有 N 项提醒权限未完善」统一按全部 7 项（含国产 ROM「允许应用自启动」与「后台弹出界面」）统计，避免计数与权限体检页不一致。
- **全面简化设置页、全局暂停与机型保活指引文案（`SettingsScreen` / `HomeScreen` / `RomStrategies` / `MotionConfig`）**：
  - 去掉全局临时暂停弹窗、全局睡眠免打扰弹窗、动态壁纸取色及备份与恢复弹窗中的冗余说明文字；
  - 全局界面动画选项精简为「流畅 / 极速 / 关闭」；强提醒关闭手势精简为「右滑关闭 / 长按关闭」；
  - 后台常驻守护关闭确认弹窗精简为单句核心提示；「备份与恢复」移除 `（JSON）` 后缀；
  - 精简小米 / 华为 / OPPO / vivo / 原生 Android 五类「机型专属保活指引」为 2–3 条短句。

---

## v1.4.2（2026-12-21）· 小迭代
### 优化（Changed）
- **编辑任务页视觉间距与交互进一步极简去噪（`TaskEditorScreen` / `TaskEditorViewModel`）**：
  - 移除外层列表与 `SettingsSectionTitle` 叠加的冗余垂直间距，使「提醒方式」「声音与细节」与下方内容卡片保持与其他页面一致的紧凑 6dp 间距。
  - 定时规则下的预计触发预览在展开后改为仅展示第 2–5 次（不再与折叠态已显示的「下次」重复），双列对齐更规整。
  - 取消「更多细节设置」折叠层，改为点选「轻提示 / 轻弹窗 / 强闹钟」三档卡片即时切换下方对应配置项，「穿透全局睡眠免打扰」直接常驻可见；移除三档副标题、音频通道括号说明、横幅与免打扰补充文案、以及「稍后提醒」后的 `（Snooze）` 后缀；轻弹窗停留时长移除固定 5 秒选项，简化为「固定 3 秒 / 跟随音频 +1 秒」。
- **权限体检页极简合并（`PermissionHealthScreen`）**：
  - 将「系统自动检测」与「本机关键保活」合并为单一「权限列表」卡片，移除所有权限行的冗余副标题说明文字，同时完整保留「允许应用自启动」与「后台弹出界面」的一键跳转及返回轻确认闭环。

---

## v1.4.1（2026-12-21）· 小迭代
### 新增（Added）
- **统一一级与二级页面顶栏组件（`NuntiaTopBars.kt`）**：
  - 抽象 `NuntiaTabTopBar` 供「任务 / 待办 / 设置」三个一级 Tab 共享，统一 16dp 网格边距、大标题排版与吸顶固定效果，并支持列表下滑时平滑淡入 0.5dp 分割线。
  - 抽象 52dp 紧凑 `NuntiaSubTopBar` 供「编辑任务 / 权限体检 / 触发日志」二级页面共享，并配合 `contentWindowInsets = WindowInsets(0.dp)` 彻底消除与外层 `MainActivity` 叠加的双重状态栏留白断层。
- **权限体检新增「允许应用自启动」及诚实手动核验闭环（`PermissionHealthScreen` / `PermissionChecker` / `UserPreferencesRepository`）**：
  - 将权限体检明确分层为「系统自动检测（5 项公开 API 实测）」与「本机关键保活（国产定制 ROM 无公开查询接口：允许应用自启动 + 后台弹出界面）」，绝不对厂商私有权限造假。
  - 引入本地持久化手动核验态（`autoStartVerified` / `backgroundPopupVerified`）：点击一键跳转系统设置页后，返回页面自动展示轻量确认条（「我已开启」/「还没开」），确认后标记为 `✓ 已确认` 并同步更新设置页 `7/7` 进度与首页横幅提醒，且随时支持点击复查或重置。

### 优化（Changed）
- **重构编辑任务页视觉与「提醒方式与声音」渐进式交互（`TaskEditorScreen` / `TaskEditorViewModel`）**：
  - 顶栏去标题化：左侧「取消」改为返回箭头，去掉中部「编辑任务 / 新建任务」标题，右侧「保存」升级为高辨识度主色圆角胶囊按钮，大幅收紧顶部留白。
  - 定时规则下方的「未来 5 次预计触发」默认折叠为单行校验胶囊（展示语义描述 + 最近一次触发时刻），点击原地平滑展开紧凑双列 5 次时间网格，显著释放首屏垂直空间。
  - 将原本复杂且强耦合的「重复方式 + 模式 A/B/C 提醒界面」收敛为 **「轻提示 / 轻弹窗 / 强闹钟」三档可视化卡片**（新手一步直选并智能联动合理默认通道与音效）；主卡片仅保留高频「提示音 + 震动」，将其余参数（音频通道、播报次数与间隔、弹窗停留时长、强闹钟超时与 Snooze、横幅通知、穿透免打扰）收纳至带实时摘要的「更多细节设置」可折叠区，兼顾新手零门槛与极客全自由度。
- **修复设置页标题随列表滚走的问题**：`SettingsScreen` 接入 `NuntiaTabTopBar` 固定吸顶，滚动内容独立滑动。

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
