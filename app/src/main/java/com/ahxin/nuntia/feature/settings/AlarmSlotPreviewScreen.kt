package com.ahxin.nuntia.feature.settings

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.scheduler.PlannedSlotSourceType
import com.ahxin.nuntia.ui.components.NuntiaSubTopBar
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import com.ahxin.nuntia.ui.theme.StatusError
import com.ahxin.nuntia.ui.theme.StatusWarning
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 单个闹钟槽位在水平时间轴上的拓扑坐标（相对画布宽度的归一化比例，保证 1~4 个点均零交叉对称排布）。
 */
internal data class AlarmSlotNodeTopology(
    val slotIndex: Int,
    val isTop: Boolean,
    val dotXFraction: Float,
    val cardCenterXFraction: Float,
    val cardWidthFraction: Float
)

/**
 * 根据实际槽位数量（0..4）计算零交叉水平时间轴与上下交错卡片的归一化拓扑坐标：
 * - 1 个点：正中上方单卡；
 * - 2 个点：左上 + 右下对角平衡；
 * - 3 个点：左上 + 正下 + 右上三角对称；
 * - 4 个点：左上 + 左下 + 右上 + 右下经典交错，四根 45° 引线互不交叉。
 */
internal fun computeAlarmSlotTopology(count: Int): List<AlarmSlotNodeTopology> = when (count.coerceIn(0, 4)) {
    0 -> emptyList()
    1 -> listOf(
        AlarmSlotNodeTopology(
            slotIndex = 0,
            isTop = true,
            dotXFraction = 0.50f,
            cardCenterXFraction = 0.50f,
            cardWidthFraction = 0.58f
        )
    )
    2 -> listOf(
        AlarmSlotNodeTopology(
            slotIndex = 0,
            isTop = true,
            dotXFraction = 0.30f,
            cardCenterXFraction = 0.28f,
            cardWidthFraction = 0.48f
        ),
        AlarmSlotNodeTopology(
            slotIndex = 1,
            isTop = false,
            dotXFraction = 0.70f,
            cardCenterXFraction = 0.72f,
            cardWidthFraction = 0.48f
        )
    )
    3 -> listOf(
        AlarmSlotNodeTopology(
            slotIndex = 0,
            isTop = true,
            dotXFraction = 0.20f,
            cardCenterXFraction = 0.245f,
            cardWidthFraction = 0.47f
        ),
        AlarmSlotNodeTopology(
            slotIndex = 1,
            isTop = false,
            dotXFraction = 0.50f,
            cardCenterXFraction = 0.50f,
            cardWidthFraction = 0.50f
        ),
        AlarmSlotNodeTopology(
            slotIndex = 2,
            isTop = true,
            dotXFraction = 0.80f,
            cardCenterXFraction = 0.755f,
            cardWidthFraction = 0.47f
        )
    )
    else -> listOf(
        AlarmSlotNodeTopology(
            slotIndex = 0,
            isTop = true,
            dotXFraction = 0.14f,
            cardCenterXFraction = 0.245f,
            cardWidthFraction = 0.47f
        ),
        AlarmSlotNodeTopology(
            slotIndex = 1,
            isTop = false,
            dotXFraction = 0.38f,
            cardCenterXFraction = 0.245f,
            cardWidthFraction = 0.47f
        ),
        AlarmSlotNodeTopology(
            slotIndex = 2,
            isTop = true,
            dotXFraction = 0.62f,
            cardCenterXFraction = 0.755f,
            cardWidthFraction = 0.47f
        ),
        AlarmSlotNodeTopology(
            slotIndex = 3,
            isTop = false,
            dotXFraction = 0.86f,
            cardCenterXFraction = 0.755f,
            cardWidthFraction = 0.47f
        )
    )
}

/**
 * 极简横轴时间线「闹钟槽预览」可视化二级页。
 *
 * @description 采用极简数据可视化设计主义：屏幕中央呈现水平时间轴与动态 1~4 个节点，通过零交叉 45° 折线交替延申至左上 / 左下 / 右上 / 右下卡片展示闹钟时间与对应任务/待办；底部提供「重排闹钟」按钮，点击后以「收回 → 轴线光波扫描 → 节点依次点亮 → 折线生长 → 卡片弹性浮现」三段式编排动画展示最新排程结果。
 * @author Ahxin
 * @date 2026-12-25
 */
@Composable
fun AlarmSlotPreviewScreen(
    onBack: () -> Unit,
    viewModel: AlarmSlotPreviewViewModel = koinViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val motion = LocalNuntiaMotion.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val dotAnims = remember { List(4) { Animatable(0f) } }
    val lineAnims = remember { List(4) { Animatable(0f) } }
    val cardAnims = remember { List(4) { Animatable(0f) } }
    val scanSweepAnim = remember { Animatable(-0.35f) }
    val refreshSpinAnim = remember { Animatable(0f) }

    val scaleFactor = when (motion.level) {
        AnimationLevel.NONE -> 0f
        AnimationLevel.FAST -> 0.62f
        AnimationLevel.STANDARD -> 1f
    }

    // 每次数据加载或重排完成后执行错峰入场编排动画（扫描波 -> 节点弹入 -> 引线生长 -> 卡片浮出）
    LaunchedEffect(uiState.generation, uiState.isLoading) {
        if (uiState.isLoading) return@LaunchedEffect
        val count = uiState.slots.size.coerceAtMost(4)
        if (scaleFactor == 0f) {
            scanSweepAnim.snapTo(1.35f)
            for (i in 0 until 4) {
                val target = if (i < count) 1f else 0f
                dotAnims[i].snapTo(target)
                lineAnims[i].snapTo(target)
                cardAnims[i].snapTo(target)
            }
            return@LaunchedEffect
        }

        for (i in 0 until 4) {
            dotAnims[i].snapTo(0f)
            lineAnims[i].snapTo(0f)
            cardAnims[i].snapTo(0f)
        }
        scanSweepAnim.snapTo(-0.35f)

        val sweepMs = (480 * scaleFactor).roundToInt().coerceAtLeast(120)
        val lineMs = (250 * scaleFactor).roundToInt().coerceAtLeast(80)
        val staggerMs = (55 * scaleFactor).roundToLong().coerceAtLeast(20L)

        coroutineScope {
            launch {
                scanSweepAnim.animateTo(
                    targetValue = 1.35f,
                    animationSpec = tween(durationMillis = sweepMs, easing = FastOutSlowInEasing)
                )
            }
            for (i in 0 until count) {
                launch {
                    delay(40L + i * staggerMs)
                    launch {
                        dotAnims[i].animateTo(
                            targetValue = 1f,
                            animationSpec = spring(dampingRatio = 0.62f, stiffness = 620f)
                        )
                    }
                    delay((55 * scaleFactor).roundToLong().coerceAtLeast(20L))
                    launch {
                        lineAnims[i].animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = lineMs, easing = FastOutSlowInEasing)
                        )
                    }
                    delay((70 * scaleFactor).roundToLong().coerceAtLeast(25L))
                    cardAnims[i].animateTo(
                        targetValue = 1f,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f)
                    )
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            NuntiaSubTopBar(
                onBack = onBack,
                title = "闹钟槽预览",
                backContentDescription = "返回设置"
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 中央可视化主画布：干净居中，零多余调试噪音
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                if (!uiState.isLoading) {
                    AlarmSlotTimelineCanvas(
                        slots = uiState.slots,
                        dotProgress = dotAnims.map { it.value },
                        lineProgress = lineAnims.map { it.value },
                        cardProgress = cardAnims.map { it.value },
                        scanSweep = scanSweepAnim.value
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 底部「重排闹钟」按钮
            Button(
                onClick = {
                    if (uiState.isRescheduling) return@Button
                    view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    if (scaleFactor > 0f) {
                        scope.launch {
                            refreshSpinAnim.snapTo(0f)
                            refreshSpinAnim.animateTo(
                                targetValue = 360f,
                                animationSpec = tween(
                                    durationMillis = (520 * scaleFactor).roundToInt().coerceAtLeast(180),
                                    easing = FastOutSlowInEasing
                                )
                            )
                        }
                    }
                    viewModel.rescheduleAlarms(
                        onBeforeCommit = {
                            if (scaleFactor > 0f && uiState.slots.isNotEmpty()) {
                                val retractMs = (170 * scaleFactor).roundToInt().coerceAtLeast(60)
                                coroutineScope {
                                    (0 until uiState.slots.size.coerceAtMost(4)).flatMap { idx ->
                                        listOf(
                                            async { cardAnims[idx].animateTo(0f, tween(retractMs, easing = FastOutSlowInEasing)) },
                                            async { lineAnims[idx].animateTo(0f, tween(retractMs, easing = FastOutSlowInEasing)) },
                                            async { dotAnims[idx].animateTo(0f, tween(retractMs, easing = FastOutSlowInEasing)) }
                                        )
                                    }.awaitAll()
                                }
                            }
                        }
                    )
                },
                enabled = !uiState.isRescheduling,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = refreshSpinAnim.value }
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (uiState.isRescheduling) "正在重排闹钟…" else "重排闹钟",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun AlarmSlotTimelineCanvas(
    slots: List<AlarmSlotCardUiModel>,
    dotProgress: List<Float>,
    lineProgress: List<Float>,
    cardProgress: List<Float>,
    scanSweep: Float
) {
    val motion = LocalNuntiaMotion.current
    val density = LocalDensity.current
    val topology = remember(slots.size) { computeAlarmSlotTopology(slots.size) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val outlineColor = MaterialTheme.colorScheme.outline
    val outlineVariantColor = MaterialTheme.colorScheme.outlineVariant
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    // 主槽微呼吸涟漪（仅在非关闭动画档位运行）
    val pulseTransition = rememberInfiniteTransition(label = "primarySlotPulse")
    val pulseProgress by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "primarySlotPulseProgress"
    )

    val stageHeightDp = 408.dp
    val cardHeightDp = 112.dp

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(stageHeightDp)
    ) {
        val stageWidthPx = with(density) { maxWidth.toPx() }
        val stageHeightPx = with(density) { stageHeightDp.toPx() }
        val cardHeightPx = with(density) { cardHeightDp.toPx() }
        val axisY = stageHeightPx / 2f
        val topCardTopPx = with(density) { 16.dp.toPx() }
        val topCardBottomPx = topCardTopPx + cardHeightPx
        val bottomCardTopPx = stageHeightPx - with(density) { 16.dp.toPx() } - cardHeightPx
        val axisPadPx = with(density) { 14.dp.toPx() }
        val cardFloatOffsetPx = with(density) { 16.dp.toPx() }

        // 背景横轴 + 扫描光波 + 45° 生长折线 + 发光节点
        Canvas(modifier = Modifier.fillMaxSize()) {
            val axisStart = Offset(axisPadPx, axisY)
            val axisEnd = Offset(size.width - axisPadPx, axisY)
            val axisColor = if (slots.isNotEmpty()) {
                primaryColor.copy(alpha = 0.28f)
            } else {
                outlineVariantColor
            }

            // 1. 中心水平时间轴与两端锚点
            drawLine(
                color = axisColor,
                start = axisStart,
                end = axisEnd,
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            val endCapRadius = 3.5.dp.toPx()
            drawCircle(color = outlineVariantColor, radius = endCapRadius, center = axisStart)
            drawCircle(color = outlineVariantColor, radius = endCapRadius, center = axisEnd)

            // 2. 重排扫描高光脉冲波
            if (scanSweep in -0.3f..1.3f) {
                val axisLen = (axisEnd.x - axisStart.x).coerceAtLeast(1f)
                val waveWidth = axisLen * 0.34f
                val waveCenterX = axisStart.x + axisLen * scanSweep
                val waveStartX = (waveCenterX - waveWidth / 2f).coerceIn(axisStart.x, axisEnd.x)
                val waveEndX = (waveCenterX + waveWidth / 2f).coerceIn(axisStart.x, axisEnd.x)
                if (waveEndX > waveStartX) {
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, primaryColor, Color.Transparent),
                            startX = waveStartX,
                            endX = waveEndX
                        ),
                        start = Offset(waveStartX, axisY),
                        end = Offset(waveEndX, axisY),
                        strokeWidth = 3.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // 3. 逐槽绘制 45° 折线与时间轴节点
            val pathMeasure = PathMeasure()
            topology.forEachIndexed { index, node ->
                val dotX = size.width * node.dotXFraction
                val anchorX = size.width * node.cardCenterXFraction
                val cardEdgeY = if (node.isTop) topCardBottomPx else bottomCardTopPx
                val midY = if (node.isTop) {
                    axisY - (axisY - cardEdgeY) * 0.56f
                } else {
                    axisY + (cardEdgeY - axisY) * 0.56f
                }

                val isPrimary = index == 0
                val lp = lineProgress.getOrElse(index) { 0f }.coerceIn(0f, 1f)
                if (lp > 0.001f) {
                    val fullPath = Path().apply {
                        moveTo(dotX, axisY)
                        if (abs(dotX - anchorX) < 3f) {
                            lineTo(anchorX, cardEdgeY)
                        } else {
                            lineTo(dotX, midY)
                            lineTo(anchorX, cardEdgeY)
                        }
                    }
                    pathMeasure.setPath(fullPath, false)
                    val segmentPath = Path()
                    pathMeasure.getSegment(0f, pathMeasure.length * lp, segmentPath, true)

                    drawPath(
                        path = segmentPath,
                        color = if (isPrimary) primaryColor else outlineColor.copy(alpha = 0.85f),
                        style = Stroke(
                            width = if (isPrimary) 2.dp.toPx() else 1.4.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                val dp = dotProgress.getOrElse(index) { 0f }.coerceAtLeast(0f)
                if (dp > 0.01f) {
                    val dotCenter = Offset(dotX, axisY)
                    if (isPrimary && motion.level != AnimationLevel.NONE && dp >= 0.95f) {
                        val rippleRadius = (6.5.dp.toPx() + 11.dp.toPx() * pulseProgress)
                        val rippleAlpha = (1f - pulseProgress) * 0.34f
                        drawCircle(
                            color = primaryColor.copy(alpha = rippleAlpha),
                            radius = rippleRadius,
                            center = dotCenter
                        )
                    }

                    val outerR = (if (isPrimary) 6.5.dp else 5.2.dp).toPx() * dp
                    val strokeW = 2.4.dp.toPx() * dp.coerceAtMost(1f)
                    drawCircle(
                        color = if (isPrimary) primaryColor else surfaceColor,
                        radius = outerR,
                        center = dotCenter
                    )
                    drawCircle(
                        color = if (isPrimary) primaryColor else mutedColor,
                        radius = outerR,
                        center = dotCenter,
                        style = Stroke(width = strokeW)
                    )
                }
            }
        }

        // 空态纯净提示
        if (slots.isEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 84.dp, start = 24.dp, end = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Alarm,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = "当前暂无待触发闹钟",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "开启定时任务或设置待办提醒后，将在此按时间轴展示未来闹钟槽",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            // 上下交错悬浮卡片层
            topology.forEachIndexed { index, node ->
                val slot = slots.getOrNull(index) ?: return@forEachIndexed
                val progress = cardProgress.getOrElse(index) { 0f }
                val cardWidthDp = maxWidth * node.cardWidthFraction
                val cardWidthPx = stageWidthPx * node.cardWidthFraction
                val cardLeftPx = (stageWidthPx * node.cardCenterXFraction - cardWidthPx / 2f)
                    .coerceIn(0f, (stageWidthPx - cardWidthPx).coerceAtLeast(0f))
                val cardTopPx = if (node.isTop) topCardTopPx else bottomCardTopPx
                val floatOffsetY = (1f - progress) * (if (node.isTop) cardFloatOffsetPx else -cardFloatOffsetPx)
                val scale = 0.94f + 0.06f * progress.coerceIn(0f, 1.1f)

                AlarmSlotFloatingCard(
                    slot = slot,
                    isPrimary = index == 0,
                    modifier = Modifier
                        .offset { IntOffset(cardLeftPx.roundToInt(), cardTopPx.roundToInt()) }
                        .width(cardWidthDp)
                        .height(cardHeightDp)
                        .graphicsLayer {
                            alpha = progress.coerceIn(0f, 1f)
                            translationY = floatOffsetY
                            scaleX = scale
                            scaleY = scale
                        }
                )
            }
        }
    }
}

@Composable
private fun AlarmSlotFloatingCard(
    slot: AlarmSlotCardUiModel,
    isPrimary: Boolean,
    modifier: Modifier = Modifier
) {
    val borderColor = if (isPrimary) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val borderWidth = if (isPrimary) 1.4.dp else 0.8.dp

    val (sourceLabel, sourceBg, sourceFg) = when (slot.sourceType) {
        PlannedSlotSourceType.CRON_TASK -> Triple(
            "周期",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary
        )
        PlannedSlotSourceType.TODO_ITEM -> Triple(
            "待办",
            StatusWarning.copy(alpha = 0.16f),
            StatusWarning
        )
        PlannedSlotSourceType.SNOOZE -> Triple(
            "稍后",
            StatusError.copy(alpha = 0.14f),
            StatusError
        )
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(borderWidth, borderColor),
        shadowElevation = if (isPrimary) 4.dp else 1.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isPrimary) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Text(
                        text = if (isPrimary) "主槽" else "槽位 ${slot.slotIndex + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isPrimary) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Text(
                    text = slot.countdownText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = slot.timeText,
                    fontSize = 22.sp,
                    lineHeight = 25.sp,
                    letterSpacing = (-0.5).sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = slot.dateLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(sourceBg)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = sourceFg
                    )
                }
                Text(
                    text = slot.primaryTitle,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (slot.extraSourceCount > 0) {
                    Text(
                        text = "+${slot.extraSourceCount}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
