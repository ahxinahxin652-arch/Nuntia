package com.ahxin.nuntia.core.rom

import android.content.Intent

/**
 * 安卓系统与国产定制 ROM 兼容性策略接口（Strategy Pattern）。
 *
 * @description 将原生 Android 标准路径与国产魔改 ROM 适配补丁彻底解耦：涵盖闹钟唤醒级别决策、SystemUI 防吞弹窗重发间隔、后台弹出界面专项提示及厂商自启动管理安全跳转。
 * @author Ahxin
 * @date 2026-11-24
 */
interface RomCompatStrategy {
    val romType: RomType
    val displayName: String
    val isOemCustomized: Boolean

    /**
     * 清理同任务旧通知后、以全新递增 ID 发布新横幅通知前的缓冲毫秒数。
     * 原生 Android 为 0ms；国产定制 SystemUI 取 80ms 防止同毫秒内 cancel+notify 被合并吞掉顶部横幅。
     */
    val cancelBeforeRepostDelayMs: Long

    /**
     * 是否需要提醒用户额外检查国产 ROM 独有的「后台弹出界面」权限（如小米 / vivo）。
     */
    val needsBackgroundPopupPermissionHint: Boolean
    val backgroundPopupPermissionHint: String?

    /** 当前机型的针对性保活图文步骤说明 */
    val keepAliveGuideSteps: String

    /**
     * 决策当前批次闹钟是否使用系统最高优先级 setAlarmClock()。
     */
    fun resolveUseAlarmClock(
        taskUseAlarmClock: Boolean,
        globalPreferAlarmClock: Boolean,
        isFullscreenMode: Boolean
    ): Boolean = isFullscreenMode || taskUseAlarmClock || globalPreferAlarmClock

    /**
     * 返回当前厂商自启动 / 后台管理页面的候选跳转 Intent 列表（按优先级尝试，不可用时自动回退至系统应用详情页）。
     */
    fun buildOemAutoStartIntents(packageName: String): List<Intent> = emptyList()
}
