package com.ahxin.nuntia.ui.components

import android.content.res.Configuration
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePickerColors
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.TimePickerSelectionMode
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.isPm
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val FULL_CIRCLE: Float = (PI * 2.0).toFloat()
private const val HALF_CIRCLE: Float = PI.toFloat()
private const val QUARTER_CIRCLE: Float = (PI / 2.0).toFloat()
private const val RADIANS_PER_HOUR: Float = FULL_CIRCLE / 12f
private const val RADIANS_PER_MINUTE: Float = FULL_CIRCLE / 60f

private val DIAL_SIZE = 256.dp
private const val DIAL_NUMBER_RADIUS_RATIO = 101f / 256f
private val DIAL_HANDLE_SIZE = 48.dp
private val DIAL_TRACK_WIDTH = 2.dp
private val DIAL_CENTER_DOT_SIZE = 8.dp
private val TIME_SELECTOR_WIDTH = 96.dp
private val TIME_SELECTOR_HEIGHT = 80.dp
private val TIME_INPUT_HEIGHT = 72.dp
private val PERIOD_TOGGLE_WIDTH = 52.dp
private val PERIOD_TOGGLE_GAP = 2.dp
private val PERIOD_INNER_CORNER_RESTING = 8.dp
private val PERIOD_INNER_CORNER_PRESSED = 4.dp
private val DISPLAY_SEPARATOR_WIDTH = 24.dp
private val PERIOD_TOGGLE_MARGIN = 12.dp

private val DIAL_HOUR_VALUES = listOf(12, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11)
private val DIAL_MINUTE_VALUES = listOf(0, 5, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55)

/**
 * 12 小时制（上午 / 下午）时间展示模型。
 *
 * @description 与 Material 3 / Google Keep 12 小时制时钟选择器完全对齐：`00:xx` 对应 `上午 12:xx`，`12:xx` 对应 `下午 12:xx`，`13:xx–23:xx` 对应 `下午 01:xx–11:xx`。
 * @author Ahxin
 * @date 2026-12-24
 */
data class TwelveHourTime(
    val isPm: Boolean,
    val periodLabel: String,
    val hour12: Int,
    val minute: Int
) {
    val clockDigits: String
        get() = "%02d:%02d".format(Locale.ROOT, hour12, minute)

    val fullLabel: String
        get() = "$periodLabel $clockDigits"
}

/**
 * 将 24 小时制 `(hour24, minute)` 转换为中文 12 小时制（上午 / 下午）模型。
 */
fun formatTwelveHourTime(hour24: Int, minute: Int): TwelveHourTime {
    val safeHour = hour24.coerceIn(0, 23)
    val safeMinute = minute.coerceIn(0, 59)
    val isPm = safeHour >= 12
    val hour12 = when {
        safeHour % 12 == 0 -> 12
        isPm -> safeHour - 12
        else -> safeHour
    }
    return TwelveHourTime(
        isPm = isPm,
        periodLabel = if (isPm) "下午" else "上午",
        hour12 = hour12,
        minute = safeMinute
    )
}

/**
 * 将 24 小时制小时映射为表盘画布弧度（12 点位于顶部 `-π/2`，顺时针递增）。
 */
internal fun hourToDialAngle(hour24: Int): Float {
    val mod12 = ((hour24 % 12) + 12) % 12
    return RADIANS_PER_HOUR * mod12 - QUARTER_CIRCLE
}

/**
 * 将分钟（0..59）映射为表盘画布弧度（00 分位于顶部 `-π/2`，顺时针递增）。
 */
internal fun minuteToDialAngle(minute: Int): Float {
    val mod60 = ((minute % 60) + 60) % 60
    return RADIANS_PER_MINUTE * mod60 - QUARTER_CIRCLE
}

/**
 * 将画布 `atan2(dy, dx)` 原始弧度转换为以 12 点钟为起点、顺时针 `[0, 2π)` 的角度。
 */
internal fun clockwiseAngleFromTop(rawCanvasAngle: Float): Float {
    val shifted = rawCanvasAngle + QUARTER_CIRCLE
    val mod = shifted % FULL_CIRCLE
    return if (mod < 0f) mod + FULL_CIRCLE else mod
}

/**
 * 由顺时针顶角弧度换算 12 小时制刻度索引（`0` 表示 12 点，`1..11` 表示 1..11 点）。
 */
internal fun angleToHour12(clockwiseAngle: Float): Int =
    (clockwiseAngle / RADIANS_PER_HOUR).roundToInt() % 12

/**
 * 由顺时针顶角弧度换算分钟刻度（点选对齐 5 分钟整刻，拖动支持 1 分钟精细调节）。
 */
internal fun angleToMinute(clockwiseAngle: Float, snapToFiveMinutes: Boolean = false): Int {
    return if (snapToFiveMinutes) {
        ((clockwiseAngle / (RADIANS_PER_MINUTE * 5f)).roundToInt() * 5) % 60
    } else {
        (clockwiseAngle / RADIANS_PER_MINUTE).roundToInt() % 60
    }
}

/**
 * 结合 12 小时制余数 `0..11` 与上下午标志合成 24 小时制小时（`0..23`）。
 */
internal fun resolveHour24(hourMod12: Int, isPm: Boolean): Int {
    val safeMod = ((hourMod12 % 12) + 12) % 12
    return safeMod + if (isPm) 12 else 0
}

/**
 * 在保持 12 小时制刻度不变的前提下切换上午/下午，返回对应 24 小时制小时。
 */
internal fun togglePeriodHour(hour24: Int, targetPm: Boolean): Int =
    resolveHour24(hour24, targetPm)

/**
 * 计算从 `currentAngle` 旋转至 `targetAngle` 的最短弧终点，避免跨 12 点或 ±π 边界时反向绕圈。
 */
internal fun shortestArcTarget(currentAngle: Float, targetAngle: Float): Float {
    var diff = (targetAngle - currentAngle) % FULL_CIRCLE
    if (diff > HALF_CIRCLE) diff -= FULL_CIRCLE
    if (diff <= -HALF_CIRCLE) diff += FULL_CIRCLE
    return currentAngle + diff
}

/**
 * 12 小时制表盘指针控制器（彻底根除 Material 3 1.4.0 切换上下午重建 `Animatable` 导致指针失灵缺陷）。
 *
 * @description 持有单一不可变 `angleAnim: Animatable` 实例（永不重新赋值），所有拖动、点选与小时/分钟切换均通过 `MutatorMutex` 安全驱动同一动画通道；切换上午/下午仅修改 `state.hour ± 12`，表盘绘制订阅永远保持有效。
 * @author Ahxin
 * @date 2026-12-25
 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
private class NuntiaAnalogDialState(
    val state: TimePickerState
) {
    private val angleAnim = Animatable(targetAngleFor(state.selection))
    private val mutex = MutatorMutex()

    val currentAngle: Float
        get() = angleAnim.value

    fun targetAngleFor(selection: TimePickerSelectionMode): Float =
        if (selection == TimePickerSelectionMode.Hour) {
            hourToDialAngle(state.hour)
        } else {
            minuteToDialAngle(state.minute)
        }

    suspend fun animateToSelection(animationSpec: AnimationSpec<Float>) {
        val target = targetAngleFor(state.selection)
        mutex.mutate(MutatePriority.PreventUserInput) {
            val end = shortestArcTarget(angleAnim.value, target)
            angleAnim.animateTo(end, animationSpec)
        }
    }

    suspend fun onDragAngle(rawCanvasAngle: Float) {
        val clockwise = clockwiseAngleFromTop(rawCanvasAngle)
        mutex.mutate(MutatePriority.UserInput) {
            if (state.selection == TimePickerSelectionMode.Hour) {
                state.hour = resolveHour24(angleToHour12(clockwise), state.isPm)
            } else {
                state.minute = angleToMinute(clockwise, snapToFiveMinutes = false)
            }
            val continuousAngle = shortestArcTarget(angleAnim.value, rawCanvasAngle)
            angleAnim.snapTo(continuousAngle)
        }
    }

    suspend fun onDragEnd(
        autoSwitchToMinute: Boolean,
        animationSpec: AnimationSpec<Float>
    ) {
        if (state.selection == TimePickerSelectionMode.Hour && autoSwitchToMinute) {
            state.selection = TimePickerSelectionMode.Minute
        } else {
            animateToSelection(animationSpec)
        }
    }

    suspend fun onTapAngle(
        rawCanvasAngle: Float,
        autoSwitchToMinute: Boolean,
        animationSpec: AnimationSpec<Float>
    ) {
        val clockwise = clockwiseAngleFromTop(rawCanvasAngle)
        val wasHour = state.selection == TimePickerSelectionMode.Hour
        val target = if (wasHour) {
            val nextHour = resolveHour24(angleToHour12(clockwise), state.isPm)
            state.hour = nextHour
            hourToDialAngle(nextHour)
        } else {
            val nextMinute = angleToMinute(clockwise, snapToFiveMinutes = true)
            state.minute = nextMinute
            minuteToDialAngle(nextMinute)
        }
        mutex.mutate(MutatePriority.UserInput) {
            val end = shortestArcTarget(angleAnim.value, target)
            angleAnim.animateTo(end, animationSpec)
        }
        if (wasHour && autoSwitchToMinute) {
            delay(100L)
            state.selection = TimePickerSelectionMode.Minute
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private data class TimePickerHapticSnapshot(
    val hour: Int,
    val minute: Int,
    val isPm: Boolean,
    val selection: TimePickerSelectionMode,
    val displayMode: TimePickerDisplayMode
)

/**
 * 完整复刻 Google Keep / Material 3 Expressive 规范的 12 小时制（上午 / 下午）时间选择弹窗。
 *
 * @description 基于官方 `TimePickerDialog` 容器与自研无缺陷 12 小时制表盘/键盘输入视图构建：
 * 1. 单一不可变 `Animatable` 指针状态机，彻底修复 Material 3 1.4.0 切换上午/下午后表盘指针完全失灵的问题；
 * 2. 完整复刻 Google Keep Material 3 Expressive 竖排互联「上午 / 下午」开关：选中态弹簧形变为全胶囊药丸，未选中态呈现外圆内微弧互联半胶囊，按下时内角收紧至 `4dp` 并伴随弹性互联挤压回弹；
 * 3. 保留表盘最短弧平滑回弹、离屏 `BlendMode` 数字反色、选完小时自动切分钟及原生触觉反馈（刻度步进 `CLOCK_TICK`，模式与上下午切换 `CONTEXT_CLICK`）；
 * 4. 支持表盘/键盘输入丝滑切换，键盘模式下点击空白处、切回表盘或确认/取消时自动收起软键盘。
 * @author Ahxin
 * @date 2026-12-25
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NuntiaTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onDismissRequest: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit
) {
    val timePickerState = rememberTimePickerState(
        initialHour = initialHour.coerceIn(0, 23),
        initialMinute = initialMinute.coerceIn(0, 59),
        is24Hour = false
    )
    var displayMode by remember { mutableStateOf(TimePickerDisplayMode.Picker) }

    val view = LocalView.current
    val motion = LocalNuntiaMotion.current
    val baseContext = LocalContext.current
    val baseConfiguration = LocalConfiguration.current

    // 保证无论设备系统语言为何，弹窗内部标题与按钮均统一显示简体中文标签
    val zhCnContext = remember(baseContext, baseConfiguration) {
        val currentLocale = ConfigurationCompat.getLocales(baseConfiguration).get(0) ?: Locale.getDefault()
        if (currentLocale.language.equals("zh", ignoreCase = true)) {
            baseContext
        } else {
            val zhConfig = Configuration(baseConfiguration).apply {
                setLocale(Locale.SIMPLIFIED_CHINESE)
            }
            baseContext.createConfigurationContext(zhConfig)
        }
    }

    // 与 Google Keep / 原生 Material 时钟对齐的细腻触觉反馈（跳过首帧初始化避免打开即震动）
    LaunchedEffect(timePickerState, view) {
        var previous: TimePickerHapticSnapshot? = null
        snapshotFlow {
            TimePickerHapticSnapshot(
                hour = timePickerState.hour,
                minute = timePickerState.minute,
                isPm = timePickerState.isPm,
                selection = timePickerState.selection,
                displayMode = displayMode
            )
        }.collect { current ->
            val prev = previous
            previous = current
            if (prev == null) return@collect

            when {
                current.displayMode != prev.displayMode -> {
                    view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                }
                current.isPm != prev.isPm -> {
                    // 切换上午/下午时会同步改写 hour ± 12，此处仅触发单次轻脆点击震感，不与刻度震动叠加
                    view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                }
                (current.hour != prev.hour || current.minute != prev.minute) &&
                    current.displayMode == TimePickerDisplayMode.Picker -> {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                current.selection != prev.selection -> {
                    view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                }
            }
        }
    }

    val colors = TimePickerDefaults.colors(
        clockDialColor = MaterialTheme.colorScheme.surfaceVariant,
        clockDialSelectedContentColor = MaterialTheme.colorScheme.onPrimary,
        clockDialUnselectedContentColor = MaterialTheme.colorScheme.onSurface,
        selectorColor = MaterialTheme.colorScheme.primary,
        containerColor = MaterialTheme.colorScheme.surface,
        periodSelectorBorderColor = MaterialTheme.colorScheme.outline,
        periodSelectorSelectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
        periodSelectorUnselectedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        periodSelectorSelectedContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        periodSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        timeSelectorSelectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        timeSelectorUnselectedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        timeSelectorSelectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        timeSelectorUnselectedContentColor = MaterialTheme.colorScheme.onSurface
    )

    TimePickerDialog(
        onDismissRequest = onDismissRequest,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            CompositionLocalProvider(LocalContext provides zhCnContext) {
                TimePickerDialogDefaults.Title(displayMode = displayMode)
            }
        },
        modeToggleButton = {
            val dialogFocusManager = LocalFocusManager.current
            val dialogKeyboard = LocalSoftwareKeyboardController.current
            CompositionLocalProvider(LocalContext provides zhCnContext) {
                TimePickerDialogDefaults.DisplayModeToggle(
                    onDisplayModeChange = {
                        if (displayMode == TimePickerDisplayMode.Input) {
                            dialogFocusManager.clearFocus(force = true)
                            dialogKeyboard?.hide()
                            displayMode = TimePickerDisplayMode.Picker
                        } else {
                            displayMode = TimePickerDisplayMode.Input
                        }
                    },
                    displayMode = displayMode
                )
            }
        },
        dismissButton = {
            val dialogFocusManager = LocalFocusManager.current
            val dialogKeyboard = LocalSoftwareKeyboardController.current
            TextButton(
                onClick = {
                    dialogFocusManager.clearFocus(force = true)
                    dialogKeyboard?.hide()
                    onDismissRequest()
                }
            ) {
                Text("取消")
            }
        },
        confirmButton = {
            val dialogFocusManager = LocalFocusManager.current
            val dialogKeyboard = LocalSoftwareKeyboardController.current
            TextButton(
                onClick = {
                    dialogFocusManager.clearFocus(force = true)
                    dialogKeyboard?.hide()
                    onConfirm(timePickerState.hour, timePickerState.minute)
                }
            ) {
                Text("确定")
            }
        }
    ) {
        val dialogFocusManager = LocalFocusManager.current
        val dialogKeyboard = LocalSoftwareKeyboardController.current
        val blankTapModifier = if (displayMode == TimePickerDisplayMode.Input) {
            Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    dialogFocusManager.clearFocus(force = true)
                    dialogKeyboard?.hide()
                }
            )
        } else {
            Modifier
        }

        val transitionSpec: () -> ContentTransform = {
            if (motion.level == AnimationLevel.NONE) {
                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            } else {
                (fadeIn(tween(motion.screenFadeMs, easing = FastOutSlowInEasing)) +
                    scaleIn(
                        initialScale = 0.96f,
                        animationSpec = tween(motion.screenFadeMs, easing = FastOutSlowInEasing)
                    )) togetherWith
                    fadeOut(tween((motion.screenFadeMs * 0.7f).toInt().coerceAtLeast(45), easing = FastOutSlowInEasing))
            }
        }

        CompositionLocalProvider(LocalContext provides zhCnContext) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(blankTapModifier),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = displayMode,
                    transitionSpec = { transitionSpec() },
                    label = "timePickerDisplayMode"
                ) { mode ->
                    if (mode == TimePickerDisplayMode.Picker) {
                        NuntiaDialTimePicker(
                            state = timePickerState,
                            colors = colors
                        )
                    } else {
                        NuntiaKeyboardTimeInput(
                            state = timePickerState,
                            colors = colors
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NuntiaDialTimePicker(
    state: TimePickerState,
    colors: TimePickerColors
) {
    val motion = LocalNuntiaMotion.current
    val dialState = remember(state) { NuntiaAnalogDialState(state) }
    val dialAnimSpec: AnimationSpec<Float> = remember(motion.level) {
        if (motion.level == AnimationLevel.NONE) {
            snap()
        } else {
            spring(
                dampingRatio = 0.8f,
                stiffness = 380f
            )
        }
    }

    var selectionInitialized by remember(dialState) { mutableStateOf(false) }
    LaunchedEffect(dialState, state.selection, dialAnimSpec) {
        if (!selectionInitialized) {
            selectionInitialized = true
            return@LaunchedEffect
        }
        dialState.animateToSelection(dialAnimSpec)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        NuntiaDialHeader(
            state = state,
            colors = colors
        )
        Spacer(modifier = Modifier.height(36.dp))
        NuntiaClockFace(
            dialState = dialState,
            colors = colors,
            animationSpec = dialAnimSpec
        )
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NuntiaDialHeader(
    state: TimePickerState,
    colors: TimePickerColors
) {
    val twelveHour = formatTwelveHourTime(state.hour, state.minute)

    Row(
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NuntiaTimeDisplayBox(
                    valueText = "%02d".format(Locale.ROOT, twelveHour.hour12),
                    selected = state.selection == TimePickerSelectionMode.Hour,
                    contentDesc = "选择小时 ${twelveHour.hour12}",
                    colors = colors,
                    onClick = { state.selection = TimePickerSelectionMode.Hour }
                )
                Box(
                    modifier = Modifier.size(DISPLAY_SEPARATOR_WIDTH, TIME_SELECTOR_HEIGHT),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ":",
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                }
                NuntiaTimeDisplayBox(
                    valueText = "%02d".format(Locale.ROOT, state.minute),
                    selected = state.selection == TimePickerSelectionMode.Minute,
                    contentDesc = "选择分钟 ${state.minute}",
                    colors = colors,
                    onClick = { state.selection = TimePickerSelectionMode.Minute }
                )
            }
        }

        Spacer(modifier = Modifier.width(PERIOD_TOGGLE_MARGIN))

        NuntiaExpressivePeriodToggle(
            isPm = state.isPm,
            totalHeight = TIME_SELECTOR_HEIGHT,
            colors = colors,
            onSelectPm = { targetPm ->
                if (state.isPm != targetPm) {
                    state.hour = togglePeriodHour(state.hour, targetPm)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NuntiaTimeDisplayBox(
    valueText: String,
    selected: Boolean,
    contentDesc: String,
    colors: TimePickerColors,
    onClick: () -> Unit
) {
    val motion = LocalNuntiaMotion.current
    val colorSpec = if (motion.level == AnimationLevel.NONE) {
        snap()
    } else {
        spring<Color>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1600f)
    }
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            colors.timeSelectorSelectedContainerColor
        } else {
            colors.timeSelectorUnselectedContainerColor
        },
        animationSpec = colorSpec,
        label = "timeDisplayContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            colors.timeSelectorSelectedContentColor
        } else {
            colors.timeSelectorUnselectedContentColor
        },
        animationSpec = colorSpec,
        label = "timeDisplayContent"
    )

    Surface(
        onClick = onClick,
        selected = selected,
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        modifier = Modifier
            .size(TIME_SELECTOR_WIDTH, TIME_SELECTOR_HEIGHT)
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                contentDescription = contentDesc
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = valueText,
                style = MaterialTheme.typography.displayLarge,
                color = contentColor,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * 复刻 Google Keep Material 3 Expressive 竖排互联「上午 / 下午」形变切换控件。
 *
 * @description 严格遵循 Material 3 Expressive `ConnectedButtonGroupSmallTokens` 与 `ExpressiveMotionTokens`：
 * 1. 两枚按钮以 `2dp` 极细缝隙竖排互联，无死板外框线；
 * 2. 外侧圆角恒定为全胶囊半圆；内侧圆角随状态弹性形变：未选中 `8dp`（平直互联半胶囊）、按下收紧至 `4dp`（触感回压）、选中跃升为 `50%`（完整圆润药丸胶囊）；
 * 3. 按压时伴随互联权重微幅推挤（`1.12f : 0.88f`）并在松手后以 `SpringFastSpatial`（`damping = 0.6, stiffness = 800`）弹性回位，容器与文字色彩平滑过渡。
 * @author Ahxin
 * @date 2026-12-25
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NuntiaExpressivePeriodToggle(
    isPm: Boolean,
    totalHeight: Dp,
    colors: TimePickerColors,
    onSelectPm: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = LocalNuntiaMotion.current
    val amInteraction = remember { MutableInteractionSource() }
    val pmInteraction = remember { MutableInteractionSource() }
    val amPressed by amInteraction.collectIsPressedAsState()
    val pmPressed by pmInteraction.collectIsPressedAsState()

    val weightSpec = remember(motion.level) {
        if (motion.level == AnimationLevel.NONE) {
            snap()
        } else {
            spring<Float>(dampingRatio = 0.6f, stiffness = 800f)
        }
    }
    val amTargetWeight = when {
        amPressed && !pmPressed -> 1.12f
        pmPressed && !amPressed -> 0.88f
        else -> 1f
    }
    val pmTargetWeight = when {
        pmPressed && !amPressed -> 1.12f
        amPressed && !pmPressed -> 0.88f
        else -> 1f
    }
    val amWeight by animateFloatAsState(
        targetValue = amTargetWeight,
        animationSpec = weightSpec,
        label = "periodAmWeight"
    )
    val pmWeight by animateFloatAsState(
        targetValue = pmTargetWeight,
        animationSpec = weightSpec,
        label = "periodPmWeight"
    )

    val fullPillRadius = (totalHeight - PERIOD_TOGGLE_GAP) / 4f

    Column(
        modifier = modifier
            .width(PERIOD_TOGGLE_WIDTH)
            .height(totalHeight)
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(PERIOD_TOGGLE_GAP)
    ) {
        NuntiaExpressivePeriodSegment(
            label = "上午",
            checked = !isPm,
            isTop = true,
            isPressed = amPressed,
            fullPillRadius = fullPillRadius,
            interactionSource = amInteraction,
            colors = colors,
            onClick = { onSelectPm(false) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(amWeight.coerceAtLeast(0.5f))
        )
        NuntiaExpressivePeriodSegment(
            label = "下午",
            checked = isPm,
            isTop = false,
            isPressed = pmPressed,
            fullPillRadius = fullPillRadius,
            interactionSource = pmInteraction,
            colors = colors,
            onClick = { onSelectPm(true) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(pmWeight.coerceAtLeast(0.5f))
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NuntiaExpressivePeriodSegment(
    label: String,
    checked: Boolean,
    isTop: Boolean,
    isPressed: Boolean,
    fullPillRadius: Dp,
    interactionSource: MutableInteractionSource,
    colors: TimePickerColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val motion = LocalNuntiaMotion.current
    val cornerSpec = remember(motion.level) {
        if (motion.level == AnimationLevel.NONE) {
            snap()
        } else {
            spring<Dp>(dampingRatio = 0.6f, stiffness = 800f)
        }
    }
    val colorSpec = remember(motion.level) {
        if (motion.level == AnimationLevel.NONE) {
            snap()
        } else {
            spring<Color>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1600f)
        }
    }

    val targetInnerCorner = when {
        isPressed -> PERIOD_INNER_CORNER_PRESSED
        checked -> fullPillRadius
        else -> PERIOD_INNER_CORNER_RESTING
    }
    val animatedInnerCorner by animateDpAsState(
        targetValue = targetInnerCorner,
        animationSpec = cornerSpec,
        label = "periodInnerCorner_$label"
    )
    // 欠阻尼弹簧回弹过程安全夹断至合法圆角范围，杜绝负值异常
    val safeInnerCorner = animatedInnerCorner.coerceIn(0.dp, fullPillRadius)

    val segmentShape = if (isTop) {
        RoundedCornerShape(
            topStart = fullPillRadius,
            topEnd = fullPillRadius,
            bottomStart = safeInnerCorner,
            bottomEnd = safeInnerCorner
        )
    } else {
        RoundedCornerShape(
            topStart = safeInnerCorner,
            topEnd = safeInnerCorner,
            bottomStart = fullPillRadius,
            bottomEnd = fullPillRadius
        )
    }

    val containerColor by animateColorAsState(
        targetValue = if (checked) {
            colors.periodSelectorSelectedContainerColor
        } else {
            colors.periodSelectorUnselectedContainerColor
        },
        animationSpec = colorSpec,
        label = "periodContainer_$label"
    )
    val contentColor by animateColorAsState(
        targetValue = if (checked) {
            colors.periodSelectorSelectedContentColor
        } else {
            colors.periodSelectorUnselectedContentColor
        },
        animationSpec = colorSpec,
        label = "periodContent_$label"
    )

    Surface(
        onClick = onClick,
        shape = segmentShape,
        color = containerColor,
        contentColor = contentColor,
        interactionSource = interactionSource,
        modifier = modifier.semantics {
            role = Role.RadioButton
            selected = checked
            contentDescription = label
        }
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NuntiaClockFace(
    dialState: NuntiaAnalogDialState,
    colors: TimePickerColors,
    animationSpec: AnimationSpec<Float>
) {
    val scope = rememberCoroutineScope()
    val motion = LocalNuntiaMotion.current
    val latestAnimSpec by rememberUpdatedState(animationSpec)
    var dialCenter by remember { mutableStateOf(IntOffset.Zero) }

    val crossfadeSpec = remember(motion.level) {
        if (motion.level == AnimationLevel.NONE) {
            tween<Float>(0)
        } else {
            tween<Float>(durationMillis = motion.screenFadeMs.coerceAtLeast(80), easing = FastOutSlowInEasing)
        }
    }

    Box(
        modifier = Modifier
            .size(DIAL_SIZE)
            .clip(CircleShape)
            .background(colors.clockDialColor)
            .onSizeChanged { size -> dialCenter = size.center }
            .pointerInput(dialState) {
                detectTapGestures { offset ->
                    val rawAngle = atan2(
                        (offset.y - dialCenter.y).toDouble(),
                        (offset.x - dialCenter.x).toDouble()
                    ).toFloat()
                    scope.launch {
                        dialState.onTapAngle(
                            rawCanvasAngle = rawAngle,
                            autoSwitchToMinute = true,
                            animationSpec = latestAnimSpec
                        )
                    }
                }
            }
            .pointerInput(dialState) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        val rawAngle = atan2(
                            (startOffset.y - dialCenter.y).toDouble(),
                            (startOffset.x - dialCenter.x).toDouble()
                        ).toFloat()
                        scope.launch {
                            dialState.onDragAngle(rawAngle)
                        }
                    },
                    onDragEnd = {
                        scope.launch {
                            dialState.onDragEnd(
                                autoSwitchToMinute = true,
                                animationSpec = latestAnimSpec
                            )
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            dialState.animateToSelection(latestAnimSpec)
                        }
                    }
                ) { change, _ ->
                    change.consume()
                    val pos = change.position
                    val rawAngle = atan2(
                        (pos.y - dialCenter.y).toDouble(),
                        (pos.x - dialCenter.x).toDouble()
                    ).toFloat()
                    scope.launch {
                        dialState.onDragAngle(rawAngle)
                    }
                }
            }
    ) {
        // 离屏合成层绘制表盘刻度与指针：保留 Material 3 原生圆环滑过数字时的实时反色效果
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    val angle = dialState.currentAngle
                    val handleRadius = DIAL_HANDLE_SIZE.toPx() / 2f
                    val orbitRadius = size.minDimension * DIAL_NUMBER_RADIUS_RATIO
                    val selectorCenter = Offset(
                        x = size.center.x + orbitRadius * cos(angle),
                        y = size.center.y + orbitRadius * sin(angle)
                    )
                    val selectorColor = colors.selectorColor

                    drawCircle(
                        radius = handleRadius,
                        center = selectorCenter,
                        color = Color.Black,
                        blendMode = BlendMode.Clear
                    )

                    drawContent()

                    drawCircle(
                        radius = handleRadius,
                        center = selectorCenter,
                        color = selectorColor,
                        blendMode = BlendMode.Xor
                    )

                    val trackEnd = Offset(
                        x = selectorCenter.x - handleRadius * cos(angle),
                        y = selectorCenter.y - handleRadius * sin(angle)
                    )
                    drawLine(
                        color = selectorColor,
                        start = size.center,
                        end = trackEnd,
                        strokeWidth = DIAL_TRACK_WIDTH.toPx(),
                        blendMode = BlendMode.SrcOver
                    )

                    drawCircle(
                        color = selectorColor,
                        radius = DIAL_CENTER_DOT_SIZE.toPx() / 2f,
                        center = size.center
                    )

                    drawCircle(
                        radius = handleRadius,
                        center = selectorCenter,
                        color = colors.clockDialSelectedContentColor,
                        blendMode = BlendMode.DstOver
                    )

                    // 选中非 5 分钟整刻时在指示圆中心点缀微型原点，清晰标示精确分钟位置
                    if (dialState.state.selection == TimePickerSelectionMode.Minute &&
                        dialState.state.minute % 5 != 0
                    ) {
                        drawCircle(
                            color = colors.clockDialSelectedContentColor,
                            radius = 2.dp.toPx(),
                            center = selectorCenter,
                            blendMode = BlendMode.SrcOver
                        )
                    }
                }
        ) {
            Crossfade(
                targetState = dialState.state.selection,
                animationSpec = crossfadeSpec,
                label = "clockDialFaceValues"
            ) { selectionMode ->
                val labels = if (selectionMode == TimePickerSelectionMode.Minute) {
                    DIAL_MINUTE_VALUES
                } else {
                    DIAL_HOUR_VALUES
                }
                ClockDialCircularLayout(
                    modifier = Modifier.fillMaxSize(),
                    radiusRatio = DIAL_NUMBER_RADIUS_RATIO
                ) {
                    CompositionLocalProvider(
                        LocalContentColor provides colors.clockDialUnselectedContentColor
                    ) {
                        labels.forEach { number ->
                            val labelText = if (selectionMode == TimePickerSelectionMode.Minute) {
                                "%02d".format(Locale.ROOT, number)
                            } else {
                                number.toString()
                            }
                            Box(
                                modifier = Modifier.size(48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = labelText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.clockDialUnselectedContentColor,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClockDialCircularLayout(
    modifier: Modifier = Modifier,
    radiusRatio: Float,
    content: @Composable () -> Unit
) {
    Layout(
        modifier = modifier,
        content = content
    ) { measurables, constraints ->
        val radiusPx = constraints.maxHeight * radiusRatio
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(childConstraints) }
        val stepAngle = if (placeables.isNotEmpty()) FULL_CIRCLE / placeables.size else 0f

        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, placeable ->
                val centerX = constraints.maxWidth / 2f - placeable.width / 2f
                val centerY = constraints.maxHeight / 2f - placeable.height / 2f
                val angle = stepAngle * index - QUARTER_CIRCLE
                val x = (radiusPx * cos(angle) + centerX).roundToInt()
                val y = (radiusPx * sin(angle) + centerY).roundToInt()
                placeable.place(x, y)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NuntiaKeyboardTimeInput(
    state: TimePickerState,
    colors: TimePickerColors
) {
    val twelveHour = formatTwelveHourTime(state.hour, state.minute)
    var hourField by remember {
        val text = "%02d".format(Locale.ROOT, twelveHour.hour12)
        mutableStateOf(TextFieldValue(text = text, selection = TextRange(text.length)))
    }
    var minuteField by remember {
        val text = "%02d".format(Locale.ROOT, state.minute)
        mutableStateOf(TextFieldValue(text = text, selection = TextRange(text.length)))
    }

    val hourFocusRequester = remember { FocusRequester() }
    val minuteFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(state.selection) {
        if (state.selection == TimePickerSelectionMode.Hour) {
            hourFocusRequester.requestFocus()
        } else {
            minuteFocusRequester.requestFocus()
        }
    }

    Row(
        modifier = Modifier.padding(bottom = 24.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.Center
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(verticalAlignment = Alignment.Top) {
                NuntiaTimeNumberField(
                    value = hourField,
                    supportingLabel = "小时",
                    selected = state.selection == TimePickerSelectionMode.Hour,
                    colors = colors,
                    focusRequester = hourFocusRequester,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { state.selection = TimePickerSelectionMode.Minute }
                    ),
                    onFocusGained = {
                        state.selection = TimePickerSelectionMode.Hour
                        hourField = hourField.copy(selection = TextRange(0, hourField.text.length))
                    },
                    onValueChange = { incoming ->
                        val digits = incoming.text.filter { it.isDigit() }.take(2)
                        if (digits.isEmpty()) {
                            hourField = incoming.copy(text = "", selection = TextRange(0))
                            return@NuntiaTimeNumberField
                        }
                        val parsed = digits.toIntOrNull() ?: return@NuntiaTimeNumberField
                        if (parsed > 12) return@NuntiaTimeNumberField
                        hourField = incoming.copy(
                            text = digits,
                            selection = TextRange(digits.length)
                        )
                        if (parsed in 1..12) {
                            state.hour = resolveHour24(parsed % 12, state.isPm)
                            if (digits.length == 2 || parsed >= 2) {
                                state.selection = TimePickerSelectionMode.Minute
                            }
                        }
                    }
                )

                Box(
                    modifier = Modifier.size(DISPLAY_SEPARATOR_WIDTH, TIME_INPUT_HEIGHT),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ":",
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                }

                NuntiaTimeNumberField(
                    value = minuteField,
                    supportingLabel = "分钟",
                    selected = state.selection == TimePickerSelectionMode.Minute,
                    colors = colors,
                    focusRequester = minuteFocusRequester,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            focusManager.clearFocus(force = true)
                            keyboardController?.hide()
                        }
                    ),
                    onFocusGained = {
                        state.selection = TimePickerSelectionMode.Minute
                        minuteField = minuteField.copy(selection = TextRange(0, minuteField.text.length))
                    },
                    onValueChange = { incoming ->
                        val digits = incoming.text.filter { it.isDigit() }.take(2)
                        if (digits.isEmpty()) {
                            minuteField = incoming.copy(text = "", selection = TextRange(0))
                            state.minute = 0
                            return@NuntiaTimeNumberField
                        }
                        val parsed = digits.toIntOrNull() ?: return@NuntiaTimeNumberField
                        if (parsed > 59) return@NuntiaTimeNumberField
                        minuteField = incoming.copy(
                            text = digits,
                            selection = TextRange(digits.length)
                        )
                        state.minute = parsed
                    }
                )
            }
        }

        Spacer(modifier = Modifier.width(PERIOD_TOGGLE_MARGIN))

        NuntiaExpressivePeriodToggle(
            isPm = state.isPm,
            totalHeight = TIME_INPUT_HEIGHT,
            colors = colors,
            onSelectPm = { targetPm ->
                if (state.isPm != targetPm) {
                    state.hour = togglePeriodHour(state.hour, targetPm)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NuntiaTimeNumberField(
    value: TextFieldValue,
    supportingLabel: String,
    selected: Boolean,
    colors: TimePickerColors,
    focusRequester: FocusRequester,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
    onFocusGained: () -> Unit,
    onValueChange: (TextFieldValue) -> Unit
) {
    val containerColor = if (selected) {
        colors.timeSelectorSelectedContainerColor
    } else {
        colors.timeSelectorUnselectedContainerColor
    }
    val contentColor = if (selected) {
        colors.timeSelectorSelectedContentColor
    } else {
        colors.timeSelectorUnselectedContentColor
    }
    val border = if (selected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }

    Column(horizontalAlignment = Alignment.Start) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = containerColor,
            border = border,
            modifier = Modifier.size(TIME_SELECTOR_WIDTH, TIME_INPUT_HEIGHT)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.displayMedium.copy(
                        color = contentColor,
                        textAlign = TextAlign.Center
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { focusState ->
                            if (focusState.isFocused) {
                                onFocusGained()
                            }
                        }
                )
            }
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = supportingLabel,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
