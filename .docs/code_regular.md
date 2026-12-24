# Nuntia 项目开发规范（Code Regular）

> 本规范为 Nuntia Android 项目的强制开发约束，每次需求迭代、Bug 修复或架构重构均必须严格遵守。

---

## 一、语义化版本迭代规范（SemVer）

每次解决完一批需求或修复问题后，必须同步升级 `app/build.gradle.kts` 中的 `versionCode`（严格递增 +1）与 `versionName`（格式：`X.Y.Z`）：

| 迭代级别 | 版本号变化示例 | 触发条件 |
| :--- | :--- | :--- |
| **小迭代（Patch）** | `v1.0.0` → `v1.0.1` | 修复小型 Bug、UI 细节优化、文案微调、体验打磨或轻量设置项补充 |
| **中迭代（Minor）** | `v1.0.2` → `v1.1.0` | 修复或新增较大的核心特性/功能（如新增常驻守护服务、ROM 策略适配层、通知引擎重写等），且向后兼容 |
| **大迭代（Major）** | `v1.1.3` → `v2.0.0` | 新增大型独立业务模块（例如新增「待办」完整模块、「Markdown 笔记」模块）或重构底层框架 / 技术栈 |

---

## 二、版本变更记录规范（Changelog）

1. 每次开发并验证完成后，**必须**将本次修改、新增、优化或修复内容同步记录到 `.docs/version_lists.md` 中。
2. 记录格式参考 GitHub Releases，**从上到下严格按高版本到低版本倒序排列**。
3. 每个版本条目需包含：版本号、发布日期、迭代类型标签，以及按 `新增 (Added)` / `优化 (Changed)` / `修复 (Fixed)` 分组的清晰变更说明。

---

## 三、代码注释与架构质量规范

1. **关键类中文 KDoc 注释**：所有核心业务类、引擎、仓库、Service、Receiver、Activity、ViewModel 及策略类必须包含规范中文类注释，至少包含：
   - 类作用描述（`@description`）
   - 作者（`@author Ahxin`）
   - 创建日期（`@date YYYY-MM-DD`）
2. **统一全局动效**：新增页面跳转、弹窗或列表交互须遵循 `ui/theme/MotionConfig.kt` 中定义的 `LocalNuntiaMotion` 规范，禁止随意硬编码超长慢速渐变导致重影。
3. **ROM 分层适配原则**：涉及系统闹钟、通知行为、悬浮窗与后台保活的差异化逻辑，须统一收敛至 `core/rom/` 策略模式中（标准原生 Android 与国产定制 ROM 分离）。
4. **应用商店合规红线**：严禁引入 `USE_EXACT_ALARM` 或直接弹窗式的 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`。
5. **发布前验证门禁**：每次迭代交付前须确保 `testDebugUnitTest`、`assembleDebug`、`assembleRelease` 全部零错误零警告通过，并对产出的 Debug 与 Release APK 执行签名与包信息验证。

---

## 四、APK 签名与安装包校验规范（防 `packageInfo is null` 红线）

> 历史踩坑记录：Android / 国产定制系统安装器在解析**未签名（`*-unsigned.apk`）**或**签名方案缺失 / 损坏**的安装包时，会直接抛出 `packageInfo is null`（解析安装包失败）导致无法安装。

1. **严禁交付未签名 APK（`*-unsigned.apk`）**：
   - `app/build.gradle.kts` 中的 `release` 构建类型必须配置 `signingConfig`：若项目根目录存在 `keystore.properties`，自动加载正式发布签名；若本地开发阶段尚无正式密钥，则自动回退 `debug` 签名，确保产出的是可直接安装并覆盖升级的已签名 `app-release.apk`。
2. **强制开启 V1 + V2 + V3 全方案签名**：
   - `signingConfigs` 中必须显式启用 `enableV1Signing = true`、`enableV2Signing = true`、`enableV3Signing = true`，兼顾原生 Android 与小米/华为/OPPO/vivo 等国产定制 ROM 安装器解析兼容性。
3. **交付前必跑 `apksigner verify` 与 `aapt2` 门禁**：
   - 每次打包后必须对交付的 `app-debug.apk` 与 `app-release.apk` 运行：
     - `apksigner verify --verbose <apk>` 确认输出 `Verifies`（且 V1/V2/V3 生效）；
     - `aapt2 dump badging <apk>` 确认 `package`、`versionCode`、`versionName`、`minSdkVersion`、`targetSdkVersion` 解析正常。
4. **覆盖安装与密钥安全**：
   - 覆盖安装须保证 `versionCode` 严格递增且签名一致（若从本地调试签名切换为正式上架签名，需先卸载旧版再安装）；
   - 严禁将 `keystore.properties`、`*.jks`、`*.keystore` 提交到 Git 仓库（已在 `.gitignore` 屏蔽）。
5. **最终交付回复必附可点击 APK 路径链接**：
   - 每次完成迭代打包并校验通过后，最终回复中**必须**直接给出本次产出的 Debug 与 Release APK 的可点击 `file:///` Markdown 跳转链接（点击即可在 Antigravity 右侧定位文件）：
     - `app/build/outputs/apk/debug/app-debug.apk`
     - `app/build/outputs/apk/release/app-release.apk`

---

## 五、Git 版本自动提交规范（两段式提交）

每次完成一个版本并通过构建、测试与 APK 签名校验后，**必须自动执行以下两段式本地 Git 提交**（不自动 `git push`，除非用户明确要求）：

1. **第 1 笔提交（业务与文档变更）**：
   - 暂存并提交本次所有修改/新增的代码、单元测试与文档（排除 `app/build.gradle.kts`），commit message 清晰概括本次修改内容。
2. **第 2 笔提交（版本升级归档）**：
   - 单独暂存并提交 `app/build.gradle.kts`，commit message **严格为本次版本号**（格式：`vX.Y.Z`，例如 `v1.4.5`）。
   - 若 `app/build.gradle.kts` 同期包含依赖或构建脚本改动，请先将非版本号改动归入第 1 笔提交，或明确区分，确保版本号升级提交干净纯粹。
