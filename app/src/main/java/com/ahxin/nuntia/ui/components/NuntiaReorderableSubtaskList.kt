package com.ahxin.nuntia.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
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
import kotlinx.coroutines.delay
import kotlin.math.hypot

/**
 * 嵌套拖拽手势仲裁器：当内层子任务列表响应按下事件时标记占用，防止外层待办卡片列表误抢占子任务长按拖拽。
 */
internal class NestedDragGuard {
    var childPointerActive: Boolean = false
}

internal val LocalNestedDragGuard = staticCompositionLocalOf<NestedDragGuard?> { null }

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
 * 按乐观预期键序对最新上游列表重排，消除松手瞬间至异步 Room 落库回流期间的旧顺序回弹闪烁。
 * 若上游列表发生增删（键集合不再一致），自动回退上游原序。
 */
fun <T> applyOptimisticKeyOrder(
    items: List<T>,
    pendingKeys: List<Any>?,
    itemKey: (T) -> Any
): List<T> {
    if (pendingKeys == null || pendingKeys.size != items.size) return items
    val byKey = HashMap<Any, T>(items.size)
    for (item in items) {
        byKey[itemKey(item)] = item
    }
    if (byKey.size != pendingKeys.size) return items
    val result = ArrayList<T>(items.size)
    for (k in pendingKeys) {
        val found = byKey[k] ?: return items
        result.add(found)
    }
    return result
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
 * 全应用统一可复用「无手柄长按浮起拖拽排序 + 可选长按原地松手多选」列表组件（零松手闪屏版）。
 *
 * @description 同时服务于「待办 Tab 置顶/待完成卡片组」、「待办 Tab 展开子任务区」与「待办编辑页子任务录入区」：
 * 1. 松手瞬间在同一帧同步切换乐观键序 `pendingOrderKeys` 并清零拖拽位移，彻底消除异步落库回流前旧顺序回弹闪现他人文字的问题；
 * 2. 以业务键（而非数组下标）缓存行高与独立兄弟位移动画 `Animatable`，松手即刻 `snapTo(0f)` 杜绝残留弹簧速度；
 * 3. 内置 `LocalNestedDragGuard` 嵌套手势仲裁，确保展开的子任务长按拖拽绝不被外层待办卡片拖拽误抢占。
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
    onDragActiveChange: ((Boolean) -> Unit)? = null,
    onDragMoveStart: (() -> Unit)? = null,
    onLongPressReleaseWithoutDrag: ((item: T) -> Unit)? = null,
    itemContent: @Composable (item: T, isDragging: Boolean) -> Unit
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val motion = LocalNuntiaMotion.current
    val inputController = LocalNuntiaInputController.current
    val parentGuard = LocalNestedDragGuard.current
    val ownChildGuard = remember { NestedDragGuard() }

    val spacingPx = with(density) { spacing.toPx() }
    val elevationPx = with(density) { 8.dp.toPx() }

    // 乐观键序：松手同帧即以新顺序渲染，等待 Room 事务回流匹配后静默清除，实现零闪烁无缝落位
    var pendingOrderKeys by remember { mutableStateOf<List<Any>?>(null) }
    val displayItems = remember(items, pendingOrderKeys) {
        applyOptimisticKeyOrder(items, pendingOrderKeys, itemKey)
    }

    LaunchedEffect(items, pendingOrderKeys) {
        val pending = pendingOrderKeys ?: return@LaunchedEffect
        val upstreamKeys = items.map(itemKey)
        if (upstreamKeys == pending || upstreamKeys.size != pending.size || upstreamKeys.toSet() != pending.toSet()) {
            pendingOrderKeys = null
        } else {
            // 兜底防超时：若外部未落库则 800ms 后自动释放乐观锁
            delay(800L)
            pendingOrderKeys = null
        }
    }

    val latestDisplayItems by rememberUpdatedState(displayItems)
    val latestItemKey by rememberUpdatedState(itemKey)
    val latestOnReorder by rememberUpdatedState(onReorder)
    val latestOnDragActiveChange by rememberUpdatedState(onDragActiveChange)
    val latestOnDragMoveStart by rememberUpdatedState(onDragMoveStart)
    val latestOnLongPressNoDrag by rememberUpdatedState(onLongPressReleaseWithoutDrag)
    val latestInputController by rememberUpdatedState(inputController)

    // 按稳定业务 key 缓存实测高度，避免重排后旧下标高度串位
    val measuredHeightsByKey = remember { mutableStateMapOf<Any, Float>() }
    var pressingKey by remember { mutableStateOf<Any?>(null) }
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var targetIndex by remember { mutableStateOf<Int?>(null) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }

    val gestureActive = enabled || onLongPressReleaseWithoutDrag != null

    CompositionLocalProvider(LocalNestedDragGuard provides ownChildGuard) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .pointerInput(gestureActive, enabled, spacingPx, longPressThresholdMs) {
                    if (!gestureActive) return@pointerInput
                    val touchSlop = viewConfiguration.touchSlop

                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Main
                        )
                        if (ownChildGuard.childPointerActive) {
                            return@awaitEachGesture
                        }
                        val currentList = latestDisplayItems
                        if (currentList.isEmpty()) return@awaitEachGesture
                        val canDragNow = enabled && currentList.size > 1
                        val hasLongPressTap = latestOnLongPressNoDrag != null
                        if (!canDragNow && !hasLongPressTap) return@awaitEachGesture

                        parentGuard?.childPointerActive = true
                        var notifiedDragActive = false
                        try {
                            val defaultRowPx = with(density) { 46.dp.toPx() }
                            fun currentHeightsSnapshot(): List<Float> = currentList.map { item ->
                                measuredHeightsByKey[latestItemKey(item)] ?: defaultRowPx
                            }
                            val initialHeights = currentHeightsSnapshot()
                            val hitIdx = hitTestRowIndex(down.position.y, initialHeights, spacingPx)
                                ?: return@awaitEachGesture
                            val hitKey = latestItemKey(currentList[hitIdx])

                            pressingKey = hitKey
                            var cancelledBeforeLongPress = false

                            val timedOut = withTimeoutOrNull(longPressThresholdMs) {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    if (ownChildGuard.childPointerActive) {
                                        cancelledBeforeLongPress = true
                                        break
                                    }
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

                            pressingKey = null
                            if (timedOut != null || cancelledBeforeLongPress || ownChildGuard.childPointerActive) {
                                return@awaitEachGesture
                            }

                            latestInputController?.dismissKeyboard()
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            if (canDragNow) {
                                notifiedDragActive = true
                                latestOnDragActiveChange?.invoke(true)
                            }
                            draggingIndex = hitIdx
                            targetIndex = hitIdx
                            dragDeltaY = 0f

                            var currentTarget = hitIdx
                            var movedBeyondDragThreshold = false

                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val tracked = event.changes.firstOrNull { it.id == down.id }
                                if (tracked == null || !tracked.pressed) {
                                    tracked?.consume()
                                    break
                                }
                                val dy = tracked.positionChange().y
                                tracked.consume()

                                if (!canDragNow) continue

                                // 实时读取行高：当已展开卡片在起拖瞬间收起为 68dp 时，边界与中线立即对齐最新折叠高度
                                val liveHeights = currentHeightsSnapshot()
                                var startTop = 0f
                                var totalHeight = 0f
                                for (i in liveHeights.indices) {
                                    if (i == hitIdx) startTop = totalHeight
                                    totalHeight += liveHeights[i] + if (i < liveHeights.lastIndex) spacingPx else 0f
                                }
                                val draggedHeight = liveHeights[hitIdx]
                                val minDeltaY = -startTop - spacingPx * 0.5f
                                val maxDeltaY = (totalHeight - startTop - draggedHeight) + spacingPx * 0.5f

                                val nextRawDelta = (dragDeltaY + dy).coerceIn(minDeltaY, maxDeltaY)
                                if (!movedBeyondDragThreshold && kotlin.math.abs(nextRawDelta) > touchSlop * 0.65f) {
                                    movedBeyondDragThreshold = true
                                    latestOnDragMoveStart?.invoke()
                                }
                                dragDeltaY = nextRawDelta

                                val nextTarget = computeDragTargetIndex(
                                    startIndex = hitIdx,
                                    dragOffsetY = dragDeltaY,
                                    itemHeightsPx = liveHeights,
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
                            val hitItem = currentList.getOrNull(hitIdx)

                            // 关键防闪屏：在同一帧内同步写入乐观新顺序并归零偏移，绝不先回弹到旧序再跳回新序
                            if (canDragNow && finalFrom != finalTo) {
                                val nextOrdered = reorderList(currentList, finalFrom, finalTo)
                                pendingOrderKeys = nextOrdered.map(latestItemKey)
                                draggingIndex = null
                                targetIndex = null
                                dragDeltaY = 0f
                                latestOnReorder(finalFrom, finalTo)
                            } else {
                                if (!movedBeyondDragThreshold && hitItem != null) {
                                    latestOnLongPressNoDrag?.invoke(hitItem)
                                }
                                draggingIndex = null
                                targetIndex = null
                                dragDeltaY = 0f
                            }
                        } finally {
                            pressingKey = null
                            if (notifiedDragActive) {
                                latestOnDragActiveChange?.invoke(false)
                            }
                            parentGuard?.childPointerActive = false
                        }
                    }
                },
            verticalArrangement = Arrangement.spacedBy(spacing)
        ) {
            val activeFrom = draggingIndex
            val activeTo = targetIndex
            val defaultRowPx = with(density) { 46.dp.toPx() }
            val draggedStepPx = if (activeFrom != null && activeFrom in displayItems.indices) {
                (measuredHeightsByKey[itemKey(displayItems[activeFrom])] ?: defaultRowPx) + spacingPx
            } else {
                0f
            }

            displayItems.forEachIndexed { index, item ->
                val stableKey = itemKey(item)
                key(stableKey) {
                    val isDragged = activeFrom == index
                    val isPressing = pressingKey == stableKey && activeFrom == null

                    val targetShiftPx = when {
                        activeFrom == null || activeTo == null || isDragged -> 0f
                        activeFrom < activeTo && index in (activeFrom + 1)..activeTo -> -draggedStepPx
                        activeFrom > activeTo && index in activeTo until activeFrom -> draggedStepPx
                        else -> 0f
                    }

                    // 使用独立 Animatable：拖拽结束（activeFrom == null）立即 snapTo(0f) 零残留速度；拖拽中平滑弹簧让位
                    val siblingShift = remember { Animatable(0f) }
                    LaunchedEffect(activeFrom, targetShiftPx, motion.level) {
                        if (activeFrom == null || motion.level == AnimationLevel.NONE) {
                            siblingShift.snapTo(0f)
                        } else {
                            siblingShift.animateTo(
                                targetValue = targetShiftPx,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                        }
                    }

                    val animatedScale by animateFloatAsState(
                        targetValue = if (isDragged) 1.025f else 1f,
                        animationSpec = if (motion.level == AnimationLevel.NONE) {
                            tween(0)
                        } else {
                            tween(durationMillis = motion.screenFadeMs.coerceAtLeast(80))
                        },
                        label = "reorderScale"
                    )

                    val borderColor = when {
                        isDragged -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                        isPressing -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        else -> Color.Transparent
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragged) 10f else 0f)
                            .onGloballyPositioned { coords ->
                                measuredHeightsByKey[stableKey] = coords.size.height.toFloat()
                            }
                            .graphicsLayer {
                                translationY = when {
                                    isDragged -> dragDeltaY
                                    activeFrom == null -> 0f
                                    else -> siblingShift.value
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
}
