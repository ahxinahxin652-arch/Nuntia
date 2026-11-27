package com.ahxin.nuntia.feature.cron.reminder

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ahxin.nuntia.core.database.DismissGestureType
import com.ahxin.nuntia.core.scheduler.ActiveFullscreenAlert
import com.ahxin.nuntia.ui.theme.AlertLockBgBottom
import com.ahxin.nuntia.ui.theme.AlertLockBgTop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun FullscreenAlertScreen(
    alert: ActiveFullscreenAlert,
    onDismiss: () -> Unit,
    onSnooze: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "breath")
    val breathAlpha by infiniteTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathAlpha"
    )
    val borderAlpha = if (alert.reduceFlashMotion) 0.85f else breathAlpha

    var nowText by remember { mutableStateOf(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    var remainingSec by remember {
        mutableLongStateOf((alert.timeoutDurationMs / 1000L).coerceAtLeast(0L))
    }

    LaunchedEffect(alert.startedAtMillis) {
        while (true) {
            nowText = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
            val elapsed = System.currentTimeMillis() - alert.startedAtMillis
            remainingSec = ((alert.timeoutDurationMs - elapsed) / 1000L).coerceAtLeast(0L)
            delay(1_000L)
        }
    }

    val remMin = remainingSec / 60
    val remS = remainingSec % 60
    val timeoutLabel = "${remMin.toString().padStart(2, '0')}:${remS.toString().padStart(2, '0')}"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(AlertLockBgTop, AlertLockBgBottom)))
            .border(
                width = if (alert.reduceFlashMotion) 4.dp else 6.dp,
                color = Color(0xFFFBBF24).copy(alpha = borderAlpha)
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp, vertical = 32.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Clock & Status Pill
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0x33F59E0B))
                        .padding(horizontal = 14.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = buildString {
                            append(if (alert.reduceFlashMotion) "静态高对比" else "强提醒")
                            if (alert.isMuted) append(" · 已静音")
                        },
                        color = Color(0xFFFDE68A),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = nowText,
                    color = Color.White,
                    fontSize = 64.sp,
                    fontWeight = FontWeight.Light,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "超时自动停止 $timeoutLabel",
                    color = Color(0x99FFFFFF),
                    fontSize = 13.sp
                )
            }

            // Center Title & Body
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = alert.title,
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                if (alert.content.isNotBlank()) {
                    Text(
                        text = alert.content,
                        color = Color(0xCCEEF2FF),
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 24.sp
                    )
                }
            }

            // Bottom Safe-Zone Dismiss Control + Snooze (Zero conflict with bottom Home swipe)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (alert.dismissGestureType) {
                    DismissGestureType.SWIPE_RIGHT -> SwipeRightDismissTrack(onDismiss = onDismiss)
                    DismissGestureType.LONG_PRESS -> LongPressDismissButton(onDismiss = onDismiss)
                }

                val canSnooze = alert.currentSnoozeCount < alert.maxSnoozeCount
                val snoozeMin = (alert.snoozeDurationMs / 60_000L).coerceAtLeast(1L)
                OutlinedButton(
                    onClick = onSnooze,
                    enabled = canSnooze,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = Color.White,
                        disabledContentColor = Color(0x55FFFFFF)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(
                        text = if (canSnooze) {
                            "$snoozeMin 分钟后再提醒 (${alert.currentSnoozeCount}/${alert.maxSnoozeCount})"
                        } else {
                            "已达最大稍后次数 (${alert.maxSnoozeCount}/${alert.maxSnoozeCount})"
                        },
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun SwipeRightDismissTrack(onDismiss: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val thumbSizeDp = 52.dp
    val paddingDp = 4.dp
    val thumbPx = with(density) { thumbSizeDp.toPx() }
    val padPx = with(density) { paddingDp.toPx() }

    var trackWidthPx by remember { mutableFloatStateOf(0f) }
    val offsetX = remember { Animatable(0f) }
    var triggered by remember { mutableStateOf(false) }

    val maxDragPx = (trackWidthPx - thumbPx - padPx * 2f).coerceAtLeast(1f)
    val fillFraction = (offsetX.value / maxDragPx).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(CircleShape)
            .background(Color(0x22FFFFFF))
            .border(1.dp, Color(0x44FFFFFF), CircleShape)
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fillFraction)
                .background(Color(0x55FBBF24))
        )
        Text(
            text = "向右滑动超过 70% 关闭提醒 →",
            color = Color(0xDDFFFFFF),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.Center)
        )
        Box(
            modifier = Modifier
                .padding(paddingDp)
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .size(thumbSizeDp)
                .clip(CircleShape)
                .background(Color(0xFFFBBF24))
                .pointerInput(maxDragPx) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (!triggered) {
                                if (offsetX.value >= maxDragPx * 0.70f) {
                                    triggered = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onDismiss()
                                } else {
                                    scope.launch {
                                        offsetX.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = 400f))
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { offsetX.animateTo(0f, spring()) }
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            if (!triggered) {
                                val next = (offsetX.value + dragAmount).coerceIn(0f, maxDragPx)
                                scope.launch { offsetX.snapTo(next) }
                                if (next >= maxDragPx * 0.72f) {
                                    triggered = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onDismiss()
                                }
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "滑动关闭",
                tint = Color(0xFF11131A)
            )
        }
    }
}

@Composable
private fun LongPressDismissButton(onDismiss: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val fill = remember { Animatable(0f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(CircleShape)
            .background(Color(0x22FFFFFF))
            .border(1.5.dp, Color(0x99FBBF24), CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        val animJob = scope.launch {
                            fill.animateTo(1f, tween(durationMillis = 1500, easing = LinearEasing))
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDismiss()
                        }
                        tryAwaitRelease()
                        if (fill.value < 0.99f) {
                            animJob.cancel()
                            scope.launch { fill.animateTo(0f, tween(180)) }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(fill.value.coerceIn(0f, 1f))
                .background(Color(0x66FBBF24))
        )
        Text(
            text = "长按 1.5 秒关闭提醒",
            color = Color(0xFFFDE68A),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
