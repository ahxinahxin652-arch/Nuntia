package com.ahxin.nuntia.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 全局界面动画速度档位枚举。
 *
 * @description 允许用户在设置页自由切换应用整体过渡动画风格（流畅标准 / 极速轻快 / 关闭动画），兼顾丝滑观感与极致响应速度。
 * @author Ahxin
 * @date 2026-11-24
 */
enum class AnimationLevel(val displayName: String, val description: String) {
    STANDARD("流畅标准", "无重影快切 Tab + 丝滑二级页侧滑（推荐）"),
    FAST("极速轻快", "更短过渡时长，响应更跟手"),
    NONE("关闭动画", "零延迟瞬切，最省电且无晕动干扰")
}

/**
 * 全局统一动效规范参数容器。
 *
 * @description 集中管理一级 Tab 切换、二级页面推入/弹出与弹窗淡入淡出时长，避免各页面各自硬编码动画导致体验割裂或重影。
 * @author Ahxin
 * @date 2026-11-24
 */
@Immutable
data class NuntiaMotionSpec(
    val level: AnimationLevel,
    val tabEnterMs: Int,
    val tabEnterDelayMs: Int,
    val tabExitMs: Int,
    val screenSlideMs: Int,
    val screenFadeMs: Int,
    val overlayFadeInMs: Long,
    val overlayFadeOutMs: Long
) {
    fun tabEnterTransition(): EnterTransition = when (level) {
        AnimationLevel.NONE -> EnterTransition.None
        else -> fadeIn(
            animationSpec = tween(
                durationMillis = tabEnterMs,
                delayMillis = tabEnterDelayMs,
                easing = FastOutSlowInEasing
            )
        )
    }

    fun tabExitTransition(): ExitTransition = when (level) {
        AnimationLevel.NONE -> ExitTransition.None
        else -> fadeOut(
            animationSpec = tween(
                durationMillis = tabExitMs,
                easing = FastOutSlowInEasing
            )
        )
    }

    fun subScreenEnterTransition(): EnterTransition = when (level) {
        AnimationLevel.NONE -> EnterTransition.None
        else -> slideInHorizontally(
            animationSpec = tween(screenSlideMs, easing = FastOutSlowInEasing),
            initialOffsetX = { fullWidth -> fullWidth / 4 }
        ) + fadeIn(tween(screenFadeMs, easing = FastOutSlowInEasing))
    }

    fun subScreenExitTransition(): ExitTransition = when (level) {
        AnimationLevel.NONE -> ExitTransition.None
        else -> slideOutHorizontally(
            animationSpec = tween(screenSlideMs, easing = FastOutSlowInEasing),
            targetOffsetX = { fullWidth -> -fullWidth / 8 }
        ) + fadeOut(tween((screenFadeMs * 0.75f).toInt().coerceAtLeast(40), easing = FastOutSlowInEasing))
    }

    fun subScreenPopEnterTransition(): EnterTransition = when (level) {
        AnimationLevel.NONE -> EnterTransition.None
        else -> slideInHorizontally(
            animationSpec = tween(screenSlideMs, easing = FastOutSlowInEasing),
            initialOffsetX = { fullWidth -> -fullWidth / 8 }
        ) + fadeIn(tween(screenFadeMs, easing = FastOutSlowInEasing))
    }

    fun subScreenPopExitTransition(): ExitTransition = when (level) {
        AnimationLevel.NONE -> ExitTransition.None
        else -> slideOutHorizontally(
            animationSpec = tween(screenSlideMs, easing = FastOutSlowInEasing),
            targetOffsetX = { fullWidth -> fullWidth / 4 }
        ) + fadeOut(tween((screenFadeMs * 0.75f).toInt().coerceAtLeast(40), easing = FastOutSlowInEasing))
    }

    companion object {
        fun fromLevel(level: AnimationLevel): NuntiaMotionSpec = when (level) {
            AnimationLevel.STANDARD -> NuntiaMotionSpec(
                level = level,
                tabEnterMs = 120,
                tabEnterDelayMs = 45,
                tabExitMs = 60,
                screenSlideMs = 210,
                screenFadeMs = 160,
                overlayFadeInMs = 200L,
                overlayFadeOutMs = 160L
            )
            AnimationLevel.FAST -> NuntiaMotionSpec(
                level = level,
                tabEnterMs = 70,
                tabEnterDelayMs = 20,
                tabExitMs = 35,
                screenSlideMs = 120,
                screenFadeMs = 90,
                overlayFadeInMs = 110L,
                overlayFadeOutMs = 90L
            )
            AnimationLevel.NONE -> NuntiaMotionSpec(
                level = level,
                tabEnterMs = 0,
                tabEnterDelayMs = 0,
                tabExitMs = 0,
                screenSlideMs = 0,
                screenFadeMs = 0,
                overlayFadeInMs = 0L,
                overlayFadeOutMs = 0L
            )
        }
    }
}

val LocalNuntiaMotion = staticCompositionLocalOf {
    NuntiaMotionSpec.fromLevel(AnimationLevel.STANDARD)
}
