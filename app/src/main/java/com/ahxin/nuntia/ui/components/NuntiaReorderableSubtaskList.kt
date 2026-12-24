package com.ahxin.nuntia.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import kotlin.math.hypot

/**
 * 纯 Kotlin 列表重排工具函数，供 UI 拖拽落位与数据仓库持久化统一复用。
 */
fun <T> reorderList(items: List<T>, fromIndex: Int, toIndex: Int): List<T> {
    if (fromIndex == toIndex || fromIndex !in items.indices || toIndex !in items.indices) {
        return items
    }
    val mutable = items.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    return mutable
}

/**
 * 根据各行实测像素高度与当前垂直拖拽偏移量，计算被拖拽子项跨越后的目标索引。
 */
fun computeDragTargetIndex(
    startIndex: Int,
    dragOffsetY: Float,
    itemHeightsPx: List<Float>,
    spacingPx: Float
): Int {
    if (itemHeightsPx.isEmpty() || startIndex !in itemHeightsPx.indices) return startIndex
    val tops = FloatArray(itemHeightsPx.size)
    var cursor = 0f
    for (i in itemHeightsPx.indices) {
        tops[i] = cursor
        cursor += itemHeightsPx[i] + spacingPx
    }
    val draggedCenterY = tops[startIndex] + itemHeightsPx[startIndex] / 2f + dragOffsetY
    var target = startIndex
    if (dragOffsetY > 0f) {
        for (i in (startIndex + 1) until itemHeightsPx.size) {
            val mid = tops[i] + itemHeightsPx[i] / 2f
            if (draggedCenterY > mid) target = i else break
        }
    } else if (dragOffsetY < 0f) {
        for (i in (startIndex - 1) downTo 0) {
            val mid = tops[i] + itemHeightsPx[i] / 2f
            if (draggedCenterY < mid) target = i else break
        }
    }
    return target
}

/**
 * 根据指针按下纵坐标定位命中的列表项索引。
 */
internal fun hitTestRowIndex(
    yPx: Float,
    itemHeightsPx: List<Float>,
    spacingPx: Float
): Int? {
    var top = 0f
    for (i in itemHeightsPx.indices) {
        val bottom = top + itemHeightsPx[i]
        if (yPx in top..bottom) return i
        top = bottom + spacingPx
    }
    return null
}

/**
 * 全应用统一可复用「无手柄长按浮起拖拽排序」子任务列表组件（方案 B）。
 *
 * @description 同时服务于「待办 Tab 展开子任务区」与「待办编辑页子任务录入区」：
 * 1. 保持子任务行零额外手柄图标的极致简洁外观；
 * 2. 长按任意子任务行约 260ms 即触发 `LONG_PRESS` 震动与柔和浮起（1.025x + 阴影 + 主色微描边），并自动收起软键盘；
 * 3. 拖拽时实时根据各行实测高度计算换位并触发 `CLOCK_TICK` 轻震，相邻行平滑弹簧让位；普通点击与上下滑屏零手势冲突；
 * 4. 松手统一回调 `onReorder(fromIndex, toIndex)` 并消费抬起事件，彻底杜绝落位误触发勾选。
 * @author Ahxin
 * @date 2026-12-24
 */
@Composable
fun <T> NuntiaReorderableSubtaskList(
    items: List<T>,
    itemKey: (T) -> Any,
    onReorder: (fromIndex: Int, toIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    itemShape: Shape = RoundedCornerShape(13.dp),
    enabled: Boolean = true,
    longPressThresholdMs: Long = 260L,
    itemContent: @Composable (item: T, isDragging: Boolean) -> Unit
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val motion = LocalNuntiaMotion.current
    val inputController = LocalNuntiaInputController.current

    val spacingPx = with(density) { spacing.toPx() }
    val elevationPx = with(density) { 8.dp.toPx() }

    val latestItems by rememberUpdatedState(items)
    val latestOnReorder by rememberUpdatedState(onReorder)
    val latestInputController by rememberUpdatedState(inputController)

    val measuredHeights = remember { mutableStateMapOf<Int, Float>() }
    var pressingIndex by remember { mutableStateOf<Int?>(null) }
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var targetIndex by remember { mutableStateOf<Int?>(null) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(enabled, spacingPx, longPressThresholdMs) {
                if (!enabled) return@pointerInput
                val touchSlop = viewConfiguration.touchSlop

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val currentList = latestItems
                    if (currentList.size <= 1) return@awaitEachGesture

                    val heightsSnapshot = List(currentList.size) { idx ->
                        measuredHeights[idx] ?: with(density) { 46.dp.toPx() }
                    }
                    val hitIdx = hitTestRowIndex(down.position.y, heightsSnapshot, spacingPx)
                        ?: return@awaitEachGesture

                    pressingIndex = hitIdx
                    var cancelledBeforeLongPress = false

                    // 等待 260ms 静止按住；若期间提前抬手或移动超 touchSlop，立刻让给普通点击/外层列表滚动
                    val timedOut = withTimeoutOrNull(longPressThresholdMs) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val tracked = event.changes.firstOrNull { it.id == down.id }
                            if (tracked == null || !tracked.pressed) {
                                cancelledBeforeLongPress = true
                                break
                            }
                            val moved = hypot(
                                tracked.position.x - down.position.x,
                                tracked.position.y - down.position.y
                            )
                            if (moved > touchSlop) {
                                cancelledBeforeLongPress = true
                                break
                            }
                        }
                    }

                    pressingIndex = null
                    // 若未超时（即提前抬手或已滑动），直接退出不拦截
                    if (timedOut != null || cancelledBeforeLongPress) {
                        return@awaitEachGesture
                    }

                    // 达到长按阈值：激活拖拽、收起键盘并触发抓起震动
                    latestInputController?.dismissKeyboard()
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    draggingIndex = hitIdx
                    targetIndex = hitIdx
                    dragDeltaY = 0f

                    // 计算列表允许拖拽的上下边界，防止拖出容器
                    var startTop = 0f
                    var totalHeight = 0f
                    for (i in heightsSnapshot.indices) {
                        if (i == hitIdx) startTop = totalHeight
                        totalHeight += heightsSnapshot[i] + if (i < heightsSnapshot.lastIndex) spacingPx else 0f
                    }
                    val draggedHeight = heightsSnapshot[hitIdx]
                    val minDeltaY = -startTop - spacingPx * 0.5f
                    val maxDeltaY = (totalHeight - startTop - draggedHeight) + spacingPx * 0.5f

                    var currentTarget = hitIdx
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val tracked = event.changes.firstOrNull { it.id == down.id }
                        if (tracked == null || !tracked.pressed) {
                            tracked?.consume()
                            break
                        }
                        val dy = tracked.positionChange().y
                        tracked.consume()
                        dragDeltaY = (dragDeltaY + dy).coerceIn(minDeltaY, maxDeltaY)

                        val nextTarget = computeDragTargetIndex(
                            startIndex = hitIdx,
                            dragOffsetY = dragDeltaY,
                            itemHeightsPx = heightsSnapshot,
                            spacingPx = spacingPx
                        )
                        if (nextTarget != currentTarget) {
                            currentTarget = nextTarget
                            targetIndex = nextTarget
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }

                    val finalFrom = hitIdx
                    val finalTo = currentTarget
                    draggingIndex = null
                    targetIndex = null
                    dragDeltaY = 0f

                    if (finalFrom != finalTo) {
                        latestOnReorder(finalFrom, finalTo)
                    }
                }
            },
        verticalArrangement = Arrangement.spacedBy(spacing)
    ) {
        val activeFrom = draggingIndex
        val activeTo = targetIndex
        val draggedStepPx = if (activeFrom != null) {
            (measuredHeights[activeFrom] ?: with(density) { 46.dp.toPx() }) + spacingPx
        } else {
            0f
        }

        items.forEachIndexed { index, item ->
            key(itemKey(item)) {
                val isDragged = activeFrom == index
                val isPressing = pressingIndex == index && activeFrom == null

                val rawShiftPx = when {
                    activeFrom == null || activeTo == null || isDragged -> 0f
                    activeFrom < activeTo && index in (activeFrom + 1)..activeTo -> -draggedStepPx
                    activeFrom > activeTo && index in activeTo until activeFrom -> draggedStepPx
                    else -> 0f
                }

                val animatedShiftPx by animateFloatAsState(
                    targetValue = rawShiftPx,
                    animationSpec = if (motion.level == AnimationLevel.NONE) {
                        tween(0)
                    } else {
                        spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    },
                    label = "subtaskShift_$index"
                )

                val animatedScale by animateFloatAsState(
                    targetValue = if (isDragged) 1.025f else 1f,
                    animationSpec = if (motion.level == AnimationLevel.NONE) {
                        tween(0)
                    } else {
                        tween(durationMillis = motion.screenFadeMs.coerceAtLeast(80))
                    },
                    label = "subtaskScale_$index"
                )

                val borderColor = when {
                    isDragged -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                    isPressing -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    else -> Color.Transparent
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragged) 10f else 0f)
                        .onGloballyPositioned { coords ->
                            measuredHeights[index] = coords.size.height.toFloat()
                        }
                        .graphicsLayer {
                            translationY = when {
                                isDragged -> dragDeltaY
                                activeFrom == null -> 0f
                                else -> animatedShiftPx
                            }
                            scaleX = animatedScale
                            scaleY = animatedScale
                            shadowElevation = if (isDragged) elevationPx else 0f
                            shape = itemShape
                            clip = false
                        }
                        .border(
                            width = if (isDragged || isPressing) 1.4.dp else 0.dp,
                            color = borderColor,
                            shape = itemShape
                        )
                ) {
                    itemContent(item, isDragged)
                }
            }
        }
    }
}
