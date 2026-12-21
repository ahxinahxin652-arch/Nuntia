package com.ahxin.nuntia.core.datastore

import com.ahxin.nuntia.core.cron.ScheduleWindowPolicy
import com.ahxin.nuntia.core.database.CallConflictPolicy
import com.ahxin.nuntia.core.database.DismissGestureType
import com.ahxin.nuntia.core.database.VolumeKeyAction
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.ThemeMode

/**
 * 全局用户偏好配置不可变模型。
 *
 * @description 聚合隐私同意状态、主题外观、后台常驻守护开关、自定义睡眠免打扰时段、全局临时暂停及提醒交互偏好。
 * @author Ahxin
 * @date 2026-11-24
 */
data class UserPreferences(
    val privacyAccepted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val animationLevel: AnimationLevel = AnimationLevel.STANDARD,
    val keepAliveServiceEnabled: Boolean = true,
    val globalPauseUntil: Long? = null,
    val dndEnabled: Boolean = true,
    val dndStartMinute: Int = 23 * 60 + 30,
    val dndEndMinute: Int = 8 * 60 + 30,
    val dismissGestureType: DismissGestureType = DismissGestureType.SWIPE_RIGHT,
    val reduceFlashMotion: Boolean = false,
    val volumeKeyAction: VolumeKeyAction = VolumeKeyAction.MUTE_ONLY,
    val callConflictPolicy: CallConflictPolicy = CallConflictPolicy.VIBRATE_ONLY,
    val allowFullscreenWhenUnlocked: Boolean = false,
    val autoStartVerified: Boolean = false,
    val backgroundPopupVerified: Boolean = false
) {
    fun toScheduleWindowPolicy(nowMillis: Long): ScheduleWindowPolicy {
        val activePause = globalPauseUntil?.takeIf { it > nowMillis }
        return ScheduleWindowPolicy(
            dndEnabled = dndEnabled,
            dndStartMinute = dndStartMinute,
            dndEndMinute = dndEndMinute,
            globalPauseUntilMillis = activePause
        )
    }

    fun formatDndRange(): String {
        if (!dndEnabled) return "已关闭"
        val start = formatMinuteOfDay(dndStartMinute)
        val end = formatMinuteOfDay(dndEndMinute)
        return if (dndStartMinute > dndEndMinute) "$start - 次日 $end" else "$start - $end"
    }

    companion object {
        fun formatMinuteOfDay(minuteOfDay: Int): String {
            val safe = minuteOfDay.coerceIn(0, 23 * 60 + 59)
            val h = safe / 60
            val m = safe % 60
            return "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
        }
    }
}
