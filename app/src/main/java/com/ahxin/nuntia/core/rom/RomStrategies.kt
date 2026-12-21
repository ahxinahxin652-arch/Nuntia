package com.ahxin.nuntia.core.rom

import android.content.ComponentName
import android.content.Intent

/**
 * 标准原生 Android 适配策略（Pixel / 三星 One UI / 标准 AOSP）。
 *
 * @description 执行最精简的标准 Android 路径：零额外通知重发延迟，不展示冗余国产 ROM 弹窗提示，完全遵循原生系统电源与通知规范。
 * @author Ahxin
 * @date 2026-11-24
 */
class AospStandardStrategy : RomCompatStrategy {
    override val romType: RomType = RomType.AOSP_STANDARD
    override val displayName: String = "标准 Android"
    override val isOemCustomized: Boolean = false
    override val cancelBeforeRepostDelayMs: Long = 0L
    override val needsBackgroundPopupPermissionHint: Boolean = false
    override val backgroundPopupPermissionHint: String? = null
    override val keepAliveGuideSteps: String =
        "1. 应用信息 → 电池 → 选择「不受限制」\n2. 开启精确闹钟与悬浮窗权限"
}

/**
 * 小米 HyperOS / MIUI 专属适配策略。
 *
 * @description 针对 HyperOS/MIUI 的后台冻结、SystemUI 同毫秒通知折叠及独立的「后台弹出界面」权限提供定向补丁与安全跳转。
 * @author Ahxin
 * @date 2026-11-24
 */
class XiaomiRomStrategy : RomCompatStrategy {
    override val romType: RomType = RomType.XIAOMI
    override val displayName: String = "小米 HyperOS / MIUI"
    override val isOemCustomized: Boolean = true
    override val cancelBeforeRepostDelayMs: Long = 80L
    override val needsBackgroundPopupPermissionHint: Boolean = true
    override val backgroundPopupPermissionHint: String =
        "小米系统除标准悬浮窗外，请务必在「应用信息 → 权限管理」中同时开启「后台弹出界面」与「锁屏显示」，否则切出 App 后轻弹窗可能被拦截。"
    override val keepAliveGuideSteps: String =
        "1. 省电策略设为「无限制」\n" +
            "2. 权限管理开启「自启动」「悬浮窗」「后台弹出界面」「锁屏显示」\n" +
            "3. 最近任务页锁定 Nuntia"

    override fun buildOemAutoStartIntents(packageName: String): List<Intent> = listOf(
        Intent().setComponent(
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
        ),
        Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity"
            )
            putExtra("extra_pkgname", packageName)
        }
    )
}

/**
 * 华为 HarmonyOS / 荣耀 MagicOS 专属适配策略。
 *
 * @description 针对华为/荣耀应用启动管理与通知合并机制提供 80ms 清旧重发缓冲与启动管理页跳转指引。
 * @author Ahxin
 * @date 2026-11-24
 */
class HuaweiHonorRomStrategy : RomCompatStrategy {
    override val romType: RomType = RomType.HUAWEI_HONOR
    override val displayName: String = "华为 HarmonyOS / 荣耀"
    override val isOemCustomized: Boolean = true
    override val cancelBeforeRepostDelayMs: Long = 80L
    override val needsBackgroundPopupPermissionHint: Boolean = false
    override val backgroundPopupPermissionHint: String? = null
    override val keepAliveGuideSteps: String =
        "1. 应用启动管理关闭「自动管理」，全开三项手动开关\n2. 通知管理开启「横幅通知」与「锁屏通知」"

    override fun buildOemAutoStartIntents(packageName: String): List<Intent> = listOf(
        Intent().setComponent(
            ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            )
        ),
        Intent().setComponent(
            ComponentName(
                "com.hihonor.systemmanager",
                "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            )
        )
    )
}

/**
 * OPPO / 一加 / realme（ColorOS）专属适配策略。
 *
 * @description 针对 ColorOS 后台冻结、通知横幅合并及耗电管控提供定向缓冲与设置引导。
 * @author Ahxin
 * @date 2026-11-24
 */
class OppoFamilyRomStrategy : RomCompatStrategy {
    override val romType: RomType = RomType.OPPO_FAMILY
    override val displayName: String = "OPPO / 一加 ColorOS"
    override val isOemCustomized: Boolean = true
    override val cancelBeforeRepostDelayMs: Long = 80L
    override val needsBackgroundPopupPermissionHint: Boolean = false
    override val backgroundPopupPermissionHint: String? = null
    override val keepAliveGuideSteps: String =
        "1. 耗电管理开启「允许完全后台行为」与「允许自启动」\n2. 通知管理开启横幅提醒，最近任务页锁定 Nuntia"

    override fun buildOemAutoStartIntents(packageName: String): List<Intent> = listOf(
        Intent().setComponent(
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity"
            )
        ),
        Intent().setComponent(
            ComponentName(
                "com.oplus.battery",
                "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"
            )
        )
    )
}

/**
 * vivo / iQOO（OriginOS / FuntouchOS）专属适配策略。
 *
 * @description 针对 OriginOS 后台高耗电限制、独立「后台弹出界面」权限及通知防折叠提供专属适配策略。
 * @author Ahxin
 * @date 2026-11-24
 */
class VivoFamilyRomStrategy : RomCompatStrategy {
    override val romType: RomType = RomType.VIVO_FAMILY
    override val displayName: String = "vivo / iQOO OriginOS"
    override val isOemCustomized: Boolean = true
    override val cancelBeforeRepostDelayMs: Long = 80L
    override val needsBackgroundPopupPermissionHint: Boolean = true
    override val backgroundPopupPermissionHint: String =
        "vivo / iQOO 系统请在「应用管理 → Nuntia → 权限」中同时开启「悬浮窗」「后台弹出界面」与「锁屏显示」，并在电池设置中允许后台高耗电。"
    override val keepAliveGuideSteps: String =
        "1. 电池 → 后台耗电管理 → 选择「允许后台高耗电」\n2. 权限管理开启「自启动」「悬浮窗」「后台弹出界面」「锁屏显示」"

    override fun buildOemAutoStartIntents(packageName: String): List<Intent> = listOf(
        Intent().setComponent(
            ComponentName(
                "com.iqoo.secure",
                "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"
            )
        ),
        Intent().setComponent(
            ComponentName(
                "com.vivo.permissionmanager",
                "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
            )
        )
    )
}

/**
 * ROM 适配策略工厂。
 *
 * @description 根据 RomType 返回对应的策略单例，供调度器、通知引擎、悬浮窗与权限体检页统一注入使用。
 * @author Ahxin
 * @date 2026-11-24
 */
object RomStrategyProvider {

    fun forRom(romType: RomType): RomCompatStrategy = when (romType) {
        RomType.AOSP_STANDARD -> AospStandardStrategy()
        RomType.XIAOMI -> XiaomiRomStrategy()
        RomType.HUAWEI_HONOR -> HuaweiHonorRomStrategy()
        RomType.OPPO_FAMILY -> OppoFamilyRomStrategy()
        RomType.VIVO_FAMILY -> VivoFamilyRomStrategy()
    }

    fun current(): RomCompatStrategy = forRom(RomDetector.detectCurrent())
}
