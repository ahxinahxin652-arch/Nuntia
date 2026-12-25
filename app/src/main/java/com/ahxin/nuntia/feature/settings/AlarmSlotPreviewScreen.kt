package com.ahxin.nuntia.feature.settings

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.database.ReminderUiMode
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
 * 极简横轴时间线「闹钟预览」可视化二级页（方案 A 原地聚光灯 + 竖横屏全适配）。
 *
 * @description 采用极简数据可视化设计主义：
 * 1. 屏幕中央呈现水平时间轴与动态 1~4 个节点，通过零交叉 45° 折线交替延申至左上 / 左下 / 右上 / 右下卡片；
 * 2. 点击任意卡片或横轴圆点进入原地聚光灯聚焦态（方案 A）：该节点与折线高亮、其他槽位柔和退隐，选中卡片原地弹性展开呈现同秒合并的全部任务/待办（均以来源色标 + 提醒形态图标 + 标题纯净表达，无文字噪音）；
 * 3. 完整适配竖屏与横屏紧凑高度（动态测算画布尺寸与卡片高宽，零裁切溢出）；
 * 4. 底部「重排闹钟」严格在 Compose 协程作用域内执行收回动画后调用纯数据重排，彻底杜绝 `MonotonicFrameClock` 崩溃，并以三段式编排动效流畅展现新闹钟槽。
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

    var selectedSlotIndex by remember { mutableStateOf<Int?>(null) }
    var isRetracting by remember { mutableStateOf(false) }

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

    // 聚光灯展开态按系统返回键优先收回聚焦，再退出页面
    BackHandler(enabled = selectedSlotIndex != null) {
        selectedSlotIndex = null
    }

    // 每次数据加载或重排完成后执行错峰入场编排动画（扫描波 -> 节点弹入 -> 引线生长 -> 卡片浮出）
    LaunchedEffect(uiState.generation, uiState.isLoading) {
        if (uiState.isLoading) return@LaunchedEffect
        selectedSlotIndex = null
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

    val isBusy = uiState.isRescheduling || isRetracting

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            NuntiaSubTopBar(
                onBack = onBack,
                title = "闹钟预览",
                backContentDescription = "返回设置"
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isLandscape = maxWidth > maxHeight && maxHeight < 420.dp
            val bottomPadding = if (isLandscape) 10.dp else 24.dp
            val buttonHeight = if (isLandscape) 42.dp else 50.dp
            val buttonSpacer = if (isLandscape) 6.dp else 12.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = bottomPadding),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 中央可视化主画布：自适应竖屏与横屏空间，轻触空白区退出聚光灯聚焦
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { selectedSlotIndex = null }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (!uiState.isLoading) {
                        AlarmSlotTimelineCanvas(
                            slots = uiState.slots,
                            selectedSlotIndex = selectedSlotIndex,
                            isLandscape = isLandscape,
                            dotProgress = dotAnims.map { it.value },
                            lineProgress = lineAnims.map { it.value },
                            cardProgress = cardAnims.map { it.value },
                            scanSweep = scanSweepAnim.value,
                            onToggleSlot = { index ->
                                if (isBusy) return@AlarmSlotTimelineCanvas
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                selectedSlotIndex = if (selectedSlotIndex == index) null else index
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(buttonSpacer))

                // 底部「重排闹钟」按钮（横屏限宽居中防过度拉伸，竖屏全宽饱满）
                Button(
                    onClick = {
                        if (isBusy) return@Button
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        selectedSlotIndex = null
                        val currentSlotCount = uiState.slots.size.coerceAtMost(4)
                        scope.launch {
                            isRetracting = true
                            try {
                                if (scaleFactor > 0f) {
                                    launch {
                                        refreshSpinAnim.snapTo(0f)
                                        refreshSpinAnim.animateTo(
                                            targetValue = 360f,
                                            animationSpec = tween(
                                                durationMillis = (520 * scaleFactor).roundToInt().coerceAtLeast(180),
                                                easing = FastOutSlowInEasing
                                            )
                                        )
                                    }
                                    if (currentSlotCount > 0) {
                                        val retractMs = (165 * scaleFactor).roundToInt().coerceAtLeast(60)
                                        coroutineScope {
                                            (0 until currentSlotCount).flatMap { idx ->
                                                listOf(
                                                    async { cardAnims[idx].animateTo(0f, tween(retractMs, easing = FastOutSlowInEasing)) },
                                                    async { lineAnims[idx].animateTo(0f, tween(retractMs, easing = FastOutSlowInEasing)) },
                                                    async { dotAnims[idx].animateTo(0f, tween(retractMs, easing = FastOutSlowInEasing)) }
                                                )
                                            }.awaitAll()
                                        }
                                    }
                                }
                                viewModel.rescheduleAlarms()
                            } finally {
                                isRetracting = false
                            }
                        }
                    },
                    enabled = !isBusy,
                    shape = RoundedCornerShape(18.dp),
                    modifier = if (isLandscape) {
                        Modifier
                            .widthIn(min = 200.dp, max = 260.dp)
                            .height(buttonHeight)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .height(buttonHeight)
                    }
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
                        text = if (isBusy) "正在重排闹钟…" else "重排闹钟",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun AlarmSlotTimelineCanvas(
    slots: List<AlarmSlotCardUiModel>,
    selectedSlotIndex: Int?,
    isLandscape: Boolean,
    dotProgress: List<Float>,
    lineProgress: List<Float>,
    cardProgress: List<Float>,
    scanSweep: Float,
    onToggleSlot: (Int) -> Unit
) {
    val motion = LocalNuntiaMotion.current
    val density = LocalDensity.current
    val topology = remember(slots.size) { computeAlarmSlotTopology(slots.size) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val outlineColor = MaterialTheme.colorScheme.outline
    val outlineVariantColor = MaterialTheme.colorScheme.outlineVariant
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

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

    val spotlightFloatSpec = remember(motion.level) {
        if (motion.level == AnimationLevel.NONE) snap()
        else tween<Float>(durationMillis = motion.screenFadeMs.coerceAtLeast(100), easing = FastOutSlowInEasing)
    }
    val spotlightDpSpec = remember(motion.level) {
        if (motion.level == AnimationLevel.NONE) snap()
        else spring<Dp>(dampingRatio = 0.78f, stiffness = 420f)
    }
    val spotlightColorSpec = remember(motion.level) {
        if (motion.level == AnimationLevel.NONE) snap()
        else tween<Color>(durationMillis = motion.screenFadeMs.coerceAtLeast(90), easing = FastOutSlowInEasing)
    }

    // 预计算每个槽位的聚光灯高亮/退隐插值，驱动折线与节点实时柔和过渡
    val lineAlphas = List(4) { idx ->
        val target = when {
            selectedSlotIndex == null -> 1f
            selectedSlotIndex == idx -> 1f
            else -> 0.22f
        }
        animateFloatAsState(
            targetValue = target,
            animationSpec = spotlightFloatSpec,
            label = "slotLineAlpha_$idx"
        ).value
    }
    val lineColors = List(4) { idx ->
        val highlighted = selectedSlotIndex == idx || (selectedSlotIndex == null && idx == 0)
        animateColorAsState(
            targetValue = if (highlighted) primaryColor else outlineColor.copy(alpha = 0.85f),
            animationSpec = spotlightColorSpec,
            label = "slotLineColor_$idx"
        ).value
    }
    val dotScaleMultipliers = List(4) { idx ->
        val target = when {
            selectedSlotIndex == idx -> 1.24f
            selectedSlotIndex != null -> 0.88f
            else -> 1f
        }
        animateFloatAsState(
            targetValue = target,
            animationSpec = spotlightFloatSpec,
            label = "slotDotScale_$idx"
        ).value
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        // 严格依据可用高度与宽度自适配，彻底解决横屏裁切与挤压问题
        val stageWidthDp = maxWidth
        val stageHeightDp = if (isLandscape) maxHeight else minOf(maxHeight, 432.dp)
        val stageTopOffsetDp = ((maxHeight - stageHeightDp) / 2f).coerceAtLeast(0.dp)
        val verticalMarginDp = if (isLandscape) 4.dp else 14.dp
        val centerCorridorDp = if (isLandscape) 42.dp else 132.dp
        val compactCardHeightDp = ((stageHeightDp - verticalMarginDp * 2f - centerCorridorDp) / 2f)
            .coerceIn(78.dp, 112.dp)
        val maxCardWidthDp = if (isLandscape) 236.dp else stageWidthDp

        val stageWidthPx = with(density) { stageWidthDp.toPx() }
        val stageHeightPx = with(density) { stageHeightDp.toPx() }
        val cardHeightPx = with(density) { compactCardHeightDp.toPx() }
        val verticalMarginPx = with(density) { verticalMarginDp.toPx() }
        val axisY = stageHeightPx / 2f
        val topCardTopPx = verticalMarginPx
        val topCardBottomPx = topCardTopPx + cardHeightPx
        val bottomCardTopPx = stageHeightPx - verticalMarginPx - cardHeightPx
        val axisPadPx = with(density) { 14.dp.toPx() }
        val cardFloatOffsetPx = with(density) { (if (isLandscape) 10.dp else 16.dp).toPx() }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(stageHeightDp)
                .offset(y = stageTopOffsetDp)
        ) {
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
                    val isSelected = selectedSlotIndex == index
                    val highlightVisual = isSelected || (selectedSlotIndex == null && isPrimary)
                    val slotAlpha = lineAlphas[index]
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
                            color = lineColors[index].copy(alpha = lineColors[index].alpha * slotAlpha),
                            style = Stroke(
                                width = if (highlightVisual) 2.2.dp.toPx() else 1.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }

                    val dp = dotProgress.getOrElse(index) { 0f }.coerceAtLeast(0f)
                    if (dp > 0.01f) {
                        val dotCenter = Offset(dotX, axisY)
                        if (isSelected) {
                            drawCircle(
                                color = primaryColor.copy(alpha = 0.22f),
                                radius = 12.dp.toPx() * dp,
                                center = dotCenter
                            )
                        } else if (isPrimary && selectedSlotIndex == null && motion.level != AnimationLevel.NONE && dp >= 0.95f) {
                            val rippleRadius = (6.5.dp.toPx() + 11.dp.toPx() * pulseProgress)
                            val rippleAlpha = (1f - pulseProgress) * 0.34f
                            drawCircle(
                                color = primaryColor.copy(alpha = rippleAlpha),
                                radius = rippleRadius,
                                center = dotCenter
                            )
                        }

                        val outerR = (if (isPrimary) 6.5.dp else 5.2.dp).toPx() * dp * dotScaleMultipliers[index]
                        val strokeW = 2.4.dp.toPx() * dp.coerceAtMost(1f)
                        drawCircle(
                            color = (if (highlightVisual) primaryColor else surfaceColor).copy(alpha = slotAlpha.coerceAtLeast(0.35f)),
                            radius = outerR,
                            center = dotCenter
                        )
                        drawCircle(
                            color = (if (highlightVisual) primaryColor else mutedColor).copy(alpha = slotAlpha.coerceAtLeast(0.35f)),
                            radius = outerR,
                            center = dotCenter,
                            style = Stroke(width = strokeW)
                        )
                    }
                }
            }

            // 横轴节点 40dp 隐形点击热区（点击圆点同样流畅触发方案 A 聚光灯展开）
            if (slots.isNotEmpty()) {
                val touchSizePx = with(density) { 40.dp.toPx() }
                topology.forEachIndexed { index, node ->
                    val dotX = stageWidthPx * node.dotXFraction
                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = (dotX - touchSizePx / 2f).roundToInt(),
                                    y = (axisY - touchSizePx / 2f).roundToInt()
                                )
                            }
                            .size(40.dp)
                            .clip(CircleShape)
                            .zIndex(15f)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onToggleSlot(index) }
                            )
                    )
                }
            }

            // 空态纯净提示
            if (slots.isEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(
                            top = if (isLandscape) 12.dp else 80.dp,
                            start = 24.dp,
                            end = 24.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isLandscape) 36.dp else 44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Alarm,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(if (isLandscape) 18.dp else 22.dp)
                        )
                    }
                    Text(
                        text = "当前暂无待触发闹钟",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!isLandscape) {
                        Text(
                            text = "开启定时任务或设置待办提醒后，将在此按时间轴展示未来闹钟槽",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                // 上下交错悬浮卡片层（方案 A：点击后原地聚光灯弹性展开，其余卡片轻柔退隐）
                topology.forEachIndexed { index, node ->
                    val slot = slots.getOrNull(index) ?: return@forEachIndexed
                    val enterProgress = cardProgress.getOrElse(index) { 0f }
                    val isSelected = selectedSlotIndex == index
                    val isDimmed = selectedSlotIndex != null && !isSelected

                    val baseCardWidthDp = minOf(stageWidthDp * node.cardWidthFraction, maxCardWidthDp)
                    val baseCardLeftDp = (stageWidthDp * node.cardCenterXFraction - baseCardWidthDp / 2f)
                        .coerceIn(0.dp, (stageWidthDp - baseCardWidthDp).coerceAtLeast(0.dp))
                    val baseCardTopDp = if (node.isTop) {
                        verticalMarginDp
                    } else {
                        stageHeightDp - verticalMarginDp - compactCardHeightDp
                    }

                    // 聚光灯展开目标几何：竖屏留在自身半区保留轴线与折线；横屏高度紧凑时居中舒展防裁切
                    val expandedWidthDp = minOf(stageWidthDp - 12.dp, if (isLandscape) 360.dp else 328.dp)
                    val expandedLeftDp = ((stageWidthDp - expandedWidthDp) / 2f).coerceAtLeast(0.dp)
                    val desiredExpandedHeightDp = (76.dp + 30.dp * slot.sources.size).coerceAtLeast(116.dp)
                    val halfAvailableDp = (stageHeightDp / 2f) - 18.dp
                    val fitOnOwnSide = halfAvailableDp >= 148.dp
                    val expandedHeightDp = if (fitOnOwnSide) {
                        desiredExpandedHeightDp.coerceAtMost(halfAvailableDp.coerceAtLeast(compactCardHeightDp))
                    } else {
                        desiredExpandedHeightDp.coerceAtMost((stageHeightDp - 12.dp).coerceAtLeast(compactCardHeightDp))
                    }
                    val expandedTopDp = if (fitOnOwnSide) {
                        if (node.isTop) {
                            (stageHeightDp / 2f - 18.dp - expandedHeightDp).coerceAtLeast(4.dp)
                        } else {
                            (stageHeightDp / 2f + 18.dp).coerceAtMost((stageHeightDp - expandedHeightDp - 4.dp).coerceAtLeast(0.dp))
                        }
                    } else {
                        ((stageHeightDp - expandedHeightDp) / 2f).coerceAtLeast(4.dp)
                    }

                    val animWidth by animateDpAsState(
                        targetValue = if (isSelected) expandedWidthDp else baseCardWidthDp,
                        animationSpec = spotlightDpSpec,
                        label = "slotCardW_$index"
                    )
                    val animHeight by animateDpAsState(
                        targetValue = if (isSelected) expandedHeightDp else compactCardHeightDp,
                        animationSpec = spotlightDpSpec,
                        label = "slotCardH_$index"
                    )
                    val animLeft by animateDpAsState(
                        targetValue = if (isSelected) expandedLeftDp else baseCardLeftDp,
                        animationSpec = spotlightDpSpec,
                        label = "slotCardX_$index"
                    )
                    val animTop by animateDpAsState(
                        targetValue = if (isSelected) expandedTopDp else baseCardTopDp,
                        animationSpec = spotlightDpSpec,
                        label = "slotCardY_$index"
                    )
                    val spotlightAlpha by animateFloatAsState(
                        targetValue = if (isDimmed) 0.24f else 1f,
                        animationSpec = spotlightFloatSpec,
                        label = "slotCardDimAlpha_$index"
                    )
                    val spotlightScale by animateFloatAsState(
                        targetValue = if (isDimmed) 0.95f else 1f,
                        animationSpec = spotlightFloatSpec,
                        label = "slotCardDimScale_$index"
                    )

                    val floatOffsetY = (1f - enterProgress) * (if (node.isTop) cardFloatOffsetPx else -cardFloatOffsetPx)
                    val combinedScale = (0.94f + 0.06f * enterProgress.coerceIn(0f, 1.1f)) * spotlightScale

                    AlarmSlotFloatingCard(
                        slot = slot,
                        isPrimary = index == 0,
                        isSelected = isSelected,
                        isCompact = isLandscape && !isSelected,
                        onClick = { onToggleSlot(index) },
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = with(density) { animLeft.toPx() }.roundToInt(),
                                    y = with(density) { animTop.toPx() }.roundToInt()
                                )
                            }
                            .width(animWidth)
                            .height(animHeight)
                            .zIndex(if (isSelected) 30f else 10f)
                            .graphicsLayer {
                                alpha = enterProgress.coerceIn(0f, 1f) * spotlightAlpha
                                translationY = floatOffsetY
                                scaleX = combinedScale
                                scaleY = combinedScale
                            }
                    )
                }
            }
        }
    }
}

@Composable
private fun AlarmSlotFloatingCard(
    slot: AlarmSlotCardUiModel,
    isPrimary: Boolean,
    isSelected: Boolean,
    isCompact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val highlightBorder = isSelected || isPrimary
    val borderColor = if (highlightBorder) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val borderWidth = when {
        isSelected -> 1.6.dp
        isPrimary -> 1.3.dp
        else -> 0.8.dp
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(borderWidth, borderColor),
        shadowElevation = when {
            isSelected -> 8.dp
            isPrimary -> 3.dp
            else -> 1.dp
        },
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = if (isSelected) 14.dp else 11.dp,
                    vertical = if (isCompact) 7.dp else 10.dp
                ),
            verticalArrangement = if (isSelected) Arrangement.spacedBy(6.dp) else Arrangement.SpaceBetween
        ) {
            // 顶行：主槽/槽位号 + 相对倒计时
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isPrimary || isSelected) {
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
                        color = if (isPrimary || isSelected) {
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

            // 中行：大字号等宽时间 + 日期（展开态含多条时右侧轻标合并数量）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = slot.timeText,
                        fontSize = if (isCompact) 18.sp else 22.sp,
                        lineHeight = if (isCompact) 21.sp else 25.sp,
                        letterSpacing = (-0.5).sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = slot.dateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 1.dp)
                    )
                }
                if (isSelected && slot.sources.size > 1) {
                    Text(
                        text = "共 ${slot.sources.size} 项",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 1.dp)
                    )
                }
            }

            // 底行：未选中态展示主项 + 图标 + (+N)；选中聚光灯态展示全部合并明细（来源标签 + 图标 + 标题）
            if (isSelected) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    slot.sources.forEach { src ->
                        AlarmSlotSourceRow(
                            source = src,
                            extraCount = 0
                        )
                    }
                }
            } else {
                AlarmSlotSourceRow(
                    source = slot.primarySource,
                    extraCount = slot.extraSourceCount
                )
            }
        }
    }
}

/**
 * 槽位内单条任务/待办极简呈现行：[来源色标] + [提醒方式图标] + [标题]（不附多余文字提示）。
 */
@Composable
private fun AlarmSlotSourceRow(
    source: AlarmSlotSourceUiModel,
    extraCount: Int
) {
    val (sourceLabel, sourceBg, sourceFg) = when (source.type) {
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

    val modeIcon = when (source.uiMode) {
        ReminderUiMode.FULLSCREEN_FLASH -> Icons.Rounded.Alarm
        ReminderUiMode.TRANSIENT_OVERLAY -> Icons.Rounded.PictureInPictureAlt
        ReminderUiMode.NONE -> Icons.Rounded.NotificationsNone
    }
    val modeTint = when (source.uiMode) {
        ReminderUiMode.FULLSCREEN_FLASH -> StatusWarning
        ReminderUiMode.TRANSIENT_OVERLAY -> MaterialTheme.colorScheme.primary
        ReminderUiMode.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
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
        Icon(
            imageVector = modeIcon,
            contentDescription = null,
            tint = modeTint,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = source.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (extraCount > 0) {
            Text(
                text = "+$extraCount",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
