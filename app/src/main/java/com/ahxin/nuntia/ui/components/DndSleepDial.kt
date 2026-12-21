package com.ahxin.nuntia.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class DialDragTarget {
    START, END, ARC
}

/**
 * 极简 24 小时环形睡眠免打扰时间选择器。
 *
 * @description 采用极简瑞士表盘视觉（仅保留 0/6/12/18 四个方位刻度与圆心时长），支持拖动月亮/太阳端点按 5 分钟步进吸附调节，或拖动高亮弧段整体平移区间，并在步进切换时提供细腻触觉反馈。
 * @author Ahxin
 * @date 2026-12-21
 */
@Composable
fun DndSleepDial(
    startMinute: Int,
    endMinute: Int,
    enabled: Boolean,
    onRangeChange: (startMinute: Int, endMinute: Int) -> Unit,
    modifier: Modifier = Modifier,
    dialSize: Dp = 228.dp
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val handleBgColor = MaterialTheme.colorScheme.surface
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)

    val latestStart by rememberUpdatedState(startMinute)
    val latestEnd by rememberUpdatedState(endMinute)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnRangeChange by rememberUpdatedState(onRangeChange)

    var dragTarget by remember { mutableStateOf<DialDragTarget?>(null) }
    var dragOriginTouchMin by remember { mutableIntStateOf(0) }
    var dragOriginStart by remember { mutableIntStateOf(0) }
    var dragOriginEnd by remember { mutableIntStateOf(0) }

    val strokeWidthPx = with(density) { 18.dp.toPx() }
    val handleRadiusPx = with(density) { 14.dp.toPx() }
    val touchSlopRadiusPx = with(density) { 36.dp.toPx() }

    val spanMinutes = remember(startMinute, endMinute) {
        val raw = endMinute - startMinute
        if (raw <= 0) raw + 1440 else raw
    }
    val durationLabel = remember(spanMinutes) {
        val h = spanMinutes / 60
        val m = spanMinutes % 60
        if (m == 0) "$h 小时" else "${h}h ${m}m"
    }

    Box(
        modifier = modifier.size(dialSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(dialSize)
                .pointerInput(Unit) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val ringRadius = (minOf(size.width, size.height) / 2f) - handleRadiusPx - 6f

                    fun minuteToOffset(minute: Int): Offset {
                        val rad = (minute / 1440.0) * 2.0 * PI - PI / 2.0
                        return Offset(
                            x = center.x + (ringRadius * cos(rad)).toFloat(),
                            y = center.y + (ringRadius * sin(rad)).toFloat()
                        )
                    }

                    fun offsetToSnappedMinute(pos: Offset): Int {
                        var rad = atan2((pos.y - center.y).toDouble(), (pos.x - center.x).toDouble()) + PI / 2.0
                        if (rad < 0.0) rad += 2.0 * PI
                        val snapped = ((rad / (2.0 * PI)) * 1440.0 / 5.0).roundToInt() * 5
                        return ((snapped % 1440) + 1440) % 1440
                    }

                    fun isAngleInsideArc(min: Int, start: Int, end: Int): Boolean {
                        return if (start < end) {
                            min in start..end
                        } else {
                            min >= start || min <= end
                        }
                    }

                    detectDragGestures(
                        onDragStart = { downPos ->
                            if (!latestEnabled) return@detectDragGestures
                            val startPt = minuteToOffset(latestStart)
                            val endPt = minuteToOffset(latestEnd)
                            val distStart = hypot(downPos.x - startPt.x, downPos.y - startPt.y)
                            val distEnd = hypot(downPos.x - endPt.x, downPos.y - endPt.y)

                            dragTarget = when {
                                distStart <= touchSlopRadiusPx && distStart <= distEnd -> DialDragTarget.START
                                distEnd <= touchSlopRadiusPx -> DialDragTarget.END
                                else -> {
                                    val distToCenter = hypot(downPos.x - center.x, downPos.y - center.y)
                                    val touchMin = offsetToSnappedMinute(downPos)
                                    if (kotlin.math.abs(distToCenter - ringRadius) <= touchSlopRadiusPx &&
                                        isAngleInsideArc(touchMin, latestStart, latestEnd)
                                    ) {
                                        dragOriginTouchMin = touchMin
                                        dragOriginStart = latestStart
                                        dragOriginEnd = latestEnd
                                        DialDragTarget.ARC
                                    } else {
                                        null
                                    }
                                }
                            }
                        },
                        onDragEnd = { dragTarget = null },
                        onDragCancel = { dragTarget = null },
                        onDrag = { change, _ ->
                            val target = dragTarget ?: return@detectDragGestures
                            if (!latestEnabled) return@detectDragGestures
                            change.consume()
                            val currentMin = offsetToSnappedMinute(change.position)

                            var nextStart = latestStart
                            var nextEnd = latestEnd
                            when (target) {
                                DialDragTarget.START -> {
                                    val gap = ((latestEnd - currentMin) + 1440) % 1440
                                    if (gap in 15..1425) {
                                        nextStart = currentMin
                                    }
                                }
                                DialDragTarget.END -> {
                                    val gap = ((currentMin - latestStart) + 1440) % 1440
                                    if (gap in 15..1425) {
                                        nextEnd = currentMin
                                    }
                                }
                                DialDragTarget.ARC -> {
                                    val delta = currentMin - dragOriginTouchMin
                                    nextStart = ((dragOriginStart + delta) % 1440 + 1440) % 1440
                                    nextEnd = ((dragOriginEnd + delta) % 1440 + 1440) % 1440
                                }
                            }
                            if (nextStart != latestStart || nextEnd != latestEnd) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestOnRangeChange(nextStart, nextEnd)
                            }
                        }
                    )
                }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val ringRadius = (minOf(size.width, size.height) / 2f) - handleRadiusPx - 6f
            val arcTopLeft = Offset(center.x - ringRadius, center.y - ringRadius)
            val arcSize = Size(ringRadius * 2f, ringRadius * 2f)

            // 1. 极简底环轨道
            drawCircle(
                color = trackColor,
                radius = ringRadius,
                center = center,
                style = Stroke(width = strokeWidthPx)
            )

            // 2. 免打扰高亮弧段
            val startAngleDeg = (startMinute / 1440f) * 360f - 90f
            val sweepAngleDeg = (spanMinutes / 1440f) * 360f
            drawArc(
                color = primaryColor,
                startAngle = startAngleDeg,
                sweepAngle = sweepAngleDeg,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
            )

            // 3. 起点 & 终点圆形把手底盘
            fun drawHandleBase(minute: Int) {
                val rad = (minute / 1440.0) * 2.0 * PI - PI / 2.0
                val pt = Offset(
                    x = center.x + (ringRadius * cos(rad)).toFloat(),
                    y = center.y + (ringRadius * sin(rad)).toFloat()
                )
                drawCircle(
                    color = handleBgColor,
                    radius = handleRadiusPx,
                    center = pt
                )
                drawCircle(
                    color = primaryColor,
                    radius = handleRadiusPx,
                    center = pt,
                    style = Stroke(width = 2.5.dp.toPx())
                )
            }
            drawHandleBase(startMinute)
            drawHandleBase(endMinute)
        }

        // 四个极简主方位刻度（0 / 6 / 12 / 18）
        val cardinalOffset = (dialSize / 2) - 42.dp
        DialCardinalLabel("0", labelColor, angleDeg = -90.0, radius = cardinalOffset)
        DialCardinalLabel("6", labelColor, angleDeg = 0.0, radius = cardinalOffset)
        DialCardinalLabel("12", labelColor, angleDeg = 90.0, radius = cardinalOffset)
        DialCardinalLabel("18", labelColor, angleDeg = 180.0, radius = cardinalOffset)

        // 把手中心极简小图标（月亮 / 太阳）
        val handleOrbit = (dialSize / 2) - 14.dp - with(density) { 6f.toDp() }
        DialHandleIcon(
            minute = startMinute,
            radius = handleOrbit,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = null,
                    tint = primaryColor,
                    modifier = Modifier.size(14.dp)
                )
            }
        )
        DialHandleIcon(
            minute = endMinute,
            radius = handleOrbit,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WbSunny,
                    contentDescription = null,
                    tint = primaryColor,
                    modifier = Modifier.size(14.dp)
                )
            }
        )

        // 圆心极简时长显示
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = durationLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun DialCardinalLabel(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    angleDeg: Double,
    radius: Dp
) {
    val rad = Math.toRadians(angleDeg)
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
        color = color,
        modifier = Modifier.polarOffset(radius = radius, angleRad = rad)
    )
}

@Composable
private fun DialHandleIcon(
    minute: Int,
    radius: Dp,
    icon: @Composable () -> Unit
) {
    val rad = (minute / 1440.0) * 2.0 * PI - PI / 2.0
    Box(
        modifier = Modifier.polarOffset(radius = radius, angleRad = rad),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

private fun Modifier.polarOffset(radius: Dp, angleRad: Double): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val rPx = radius.toPx()
    val dx = (rPx * cos(angleRad)).roundToInt()
    val dy = (rPx * sin(angleRad)).roundToInt()
    layout(placeable.width, placeable.height) {
        placeable.place(dx, dy)
    }
}
