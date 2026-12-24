package com.ahxin.nuntia.ui.components

import android.content.res.Configuration
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.TimePickerSelectionMode
import androidx.compose.material3.isPm
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.core.os.ConfigurationCompat
import com.ahxin.nuntia.ui.theme.AnimationLevel
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion
import java.util.Locale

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

@OptIn(ExperimentalMaterial3Api::class)
private data class TimePickerHapticSnapshot(
    val hour: Int,
    val minute: Int,
    val isPm: Boolean,
    val selection: TimePickerSelectionMode,
    val displayMode: TimePickerDisplayMode
)

/**
 * 完整复刻 Google Keep / Material 3 规范的 12 小时制（上午 / 下午）时间选择弹窗。
 *
 * @description 基于 Material 3 官方 `TimePickerDialog`、`TimePicker(is24Hour = false)` 与 `TimeInput` 构建：
 * 1. 采用单圈 12 刻度表盘与竖排「上午 / 下午」分段切换，彻底消除 24 刻度双圈拥挤变形；
 * 2. 完整保留原生时钟指针最短弧平滑回弹、选中数字实时反色与选完小时自动切分钟交互；
 * 3. 补齐与 Google Keep / Google 时钟一致的原生触觉反馈（表盘刻度步进 `CLOCK_TICK`、上午/下午与小时/分钟及输入模式切换 `CONTEXT_CLICK`）；
 * 4. 支持左下角表盘/键盘输入自由切换，并在键盘模式下点击弹窗空白处、切回表盘或确认/取消时自动收起软键盘。
 * @author Ahxin
 * @date 2026-12-24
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

    // 保证无论设备系统语言为何，弹窗内部 AM/PM 均统一显示「上午 / 下午」与简体中文标签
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
        periodSelectorUnselectedContainerColor = Color.Transparent,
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
                        TimePicker(
                            state = timePickerState,
                            colors = colors
                        )
                    } else {
                        TimeInput(
                            state = timePickerState,
                            colors = colors
                        )
                    }
                }
            }
        }
    }
}
