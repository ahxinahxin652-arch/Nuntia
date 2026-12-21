# Nuntia Workspace Development Rules

在每次开展 Nuntia 项目的需求分析、功能开发、Bug 修复或代码重构前，请务必遵循以下项目级开发规范（源文件位于 `.docs/code_regular.md`）：

@[Nuntia Code Regular](.docs/code_regular.md)

## 每次迭代必做核对清单
1. **同步需求文档**：如涉及需求或架构变更，同步更新 `.docs/` 中最新版本的 PRD 文档。
2. **语义化版本升级**：开发完成并测试通过后，按 `.docs/code_regular.md` 的小/中/大迭代规则递增 `app/build.gradle.kts` 中的 `versionCode` 与 `versionName`。
3. **倒序登记版本历史**：在 `.docs/version_lists.md` 顶部追加本次版本的修改/新增/修复记录（高版本在上，低版本在下）。
4. **中文类注释**：新增或重构的关键类须保留规范中文 KDoc（含 `@description`、`@author Ahxin`、`@date YYYY-MM-DD`）。
5. **构建、测试与签名验证门禁**：交付前确认 `testDebugUnitTest`、`assembleDebug`、`assembleRelease` 零错误零警告通过，并确认产出已签名 `app-release.apk` 通过 `apksigner verify` 与 `aapt2 dump badging` 校验（严禁交付未签名 APK 引发 `packageInfo is null`）。
6. **自动执行两段式 Git 提交**：完成构建与签名校验后，先提交本次所有修改的代码与文档（commit message 描述修改内容，排除 `app/build.gradle.kts`），再单独提交 `app/build.gradle.kts`（commit message 严格为当前版本号，如 `v1.4.5`）。
