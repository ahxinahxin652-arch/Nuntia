package com.ahxin.nuntia.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 全应用统一自定义底部抽屉组件（零顶部过冲回弹）。
 *
 * @description 替代 Material 3 原生 ModalBottomSheet，将垂直拖拽偏移量严格单向钳制在 `[0, +∞)`：向上拖到顶时纹丝不动、绝不发生上弹与回落，向下拖拽跟手平滑关闭并完整兼容内部滚动视图与环形表盘等子手势；入场与退场时长统一接入 LocalNuntiaMotion。
 * @author Ahxin
 * @date 2026-12-23
 */
@Composable
fun NuntiaBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dragHandleVisible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val motion = LocalNuntiaMotion.current
    val scope = rememberCoroutineScope()
    val latestOnDismiss by rememberUpdatedState(onDismissRequest)

    val enterDurationMs = when (motion.level) {
        AnimationLevel.NONE -> 0
        AnimationLevel.FAST -> 140
        AnimationLevel.STANDARD -> 220
    }
    val exitDurationMs = when (motion.level) {
        AnimationLevel.NONE -> 0
        AnimationLevel.FAST -> 110
        AnimationLevel.STANDARD -> 180
    }

    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    var isDismissing by remember { mutableStateOf(false) }

    // 0f 表示完全收起于屏幕底部外，1f 表示完全贴合展开
    val revealProgress = remember { Animatable(if (enterDurationMs == 0) 1f else 0f) }
    // 单向向下拖拽偏移量，严格禁止 < 0f 以彻底杜绝上拉到顶时的弹起回落
    val dragOffsetY = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        if (enterDurationMs > 0) {
            revealProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = enterDurationMs, easing = FastOutSlowInEasing)
            )
        }
    }

    fun dismissSmoothly() {
        if (isDismissing) return
        isDismissing = true
        if (exitDurationMs == 0) {
            latestOnDismiss()
            return
        }
        scope.launch {
            val targetPx = sheetHeightPx.coerceAtLeast(1f)
            if (dragOffsetY.value > 0f) {
                dragOffsetY.animateTo(
                    targetValue = targetPx,
                    animationSpec = tween(durationMillis = exitDurationMs, easing = FastOutSlowInEasing)
                )
            } else {
                revealProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = exitDurationMs, easing = FastOutSlowInEasing)
                )
            }
            latestOnDismiss()
        }
    }

    fun settleAfterDrag(velocityY: Float) {
        if (isDismissing) return
        val dismissThreshold = (sheetHeightPx * 0.25f).coerceAtLeast(120f)
        if (velocityY > 900f || dragOffsetY.value > dismissThreshold) {
            dismissSmoothly()
        } else if (dragOffsetY.value > 0f) {
            scope.launch {
                dragOffsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = if (exitDurationMs == 0) 0 else 160,
                        easing = FastOutSlowInEasing
                    )
                )
            }
        }
    }

    // 与内部可滚动内容（如日志详情 verticalScroll）联动：到顶下拉可关闭，上拉到顶绝不越界弹起
    val nestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val deltaY = available.y
                // 仅当抽屉已被下拉离开顶部且用户正在向上推回时，先将抽屉平滑推回 0f
                if (deltaY < 0f && dragOffsetY.value > 0f) {
                    val current = dragOffsetY.value
                    val next = (current + deltaY).coerceAtLeast(0f)
                    val consumedY = next - current
                    scope.launch { dragOffsetY.snapTo(next) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                val deltaY = available.y
                // 仅在子滚动体已到顶且仍有向下余量时跟随下拉；向上余量一律忽略，零上弹回落
                if (deltaY > 0f && source == NestedScrollSource.UserInput) {
                    val next = (dragOffsetY.value + deltaY).coerceAtLeast(0f)
                    scope.launch { dragOffsetY.snapTo(next) }
                    return Offset(0f, deltaY)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffsetY.value > 0f) {
                    settleAfterDrag(available.y)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (dragOffsetY.value > 0f) {
                    settleAfterDrag(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val sheetDraggableState = rememberDraggableState { delta ->
        if (isDismissing) return@rememberDraggableState
        // 核心防回弹钳制：向上拉（delta < 0）在 0f 处直接硬停止，绝不产生负偏移或过冲
        val next = (dragOffsetY.value + delta).coerceAtLeast(0f)
        if (next != dragOffsetY.value) {
            scope.launch { dragOffsetY.snapTo(next) }
        }
    }

    Dialog(
        onDismissRequest = { dismissSmoothly() },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        // 关闭系统 Dialog 自带暗化层，完全交由组件内部柔和遮罩控制，避免闪暗叠加
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.setDimAmount(0f)
        }

        val dragFraction = if (sheetHeightPx > 0f) {
            (dragOffsetY.value / sheetHeightPx).coerceIn(0f, 1f)
        } else {
            0f
        }
        val scrimAlpha = (0.42f * revealProgress.value * (1f - dragFraction)).coerceIn(0f, 0.42f)

        val sheetInputController = rememberNuntiaInputController()

        CompositionLocalProvider(LocalNuntiaInputController provides sheetInputController) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .nuntiaDismissKeyboardOnOutsideTap(sheetInputController)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            sheetInputController.dismissKeyboard()
                            dismissSmoothly()
                        }
                    ),
                contentAlignment = Alignment.BottomCenter
            ) {
                val slideOutOffsetPx = if (sheetHeightPx > 0f) {
                    sheetHeightPx * (1f - revealProgress.value)
                } else {
                    0f
                }
                val totalOffsetY = (slideOutOffsetPx + dragOffsetY.value).coerceAtLeast(0f)

                Surface(
                    modifier = modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = 40.dp)
                        .imePadding()
                        .onSizeChanged { size ->
                            if (size.height > 0) {
                                sheetHeightPx = size.height.toFloat()
                            }
                        }
                        .offset { IntOffset(x = 0, y = totalOffsetY.roundToInt()) }
                        .nestedScroll(nestedScrollConnection)
                        .draggable(
                            state = sheetDraggableState,
                            orientation = Orientation.Vertical,
                            onDragStopped = { velocity -> settleAfterDrag(velocity) }
                        )
                        // 拦截点击防止穿透到背景遮罩误关闭
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        ),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    shadowElevation = 12.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        if (dragHandleVisible) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp, bottom = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(36.dp)
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
                                )
                            }
                        }
                        content()
                    }
                }
            }
        }
    }
}
