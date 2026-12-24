package com.ahxin.nuntia.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.hypot

/**
 * 全应用统一键盘与输入焦点协调控制器。
 *
 * @description 集中维护当前窗口内所有自定义输入框及显式声明保留键盘热区的根坐标边界与焦点状态；配合外层 `PointerEventPass.Initial` 轻触监听，统一实现「点击空白处 / 交互其他按钮控件 / 页面路由切换 / 输入框离场」自动清除焦点并收起任意系统输入法（Gboard、搜狗、百度、厂商键盘等）。
 * @author Ahxin
 * @date 2026-12-24
 */
@Stable
class NuntiaInputController(
    private val onDismissAction: () -> Unit
) {
    private val keepZones = LinkedHashMap<Long, Rect>()
    private val focusedInputIds = LinkedHashSet<Long>()

    val hasFocusedInput: Boolean
        get() = focusedInputIds.isNotEmpty()

    fun registerKeepZone(id: Long, rect: Rect) {
        keepZones[id] = rect
    }

    fun unregisterKeepZone(id: Long) {
        keepZones.remove(id)
    }

    fun setInputFocused(id: Long, focused: Boolean) {
        if (focused) {
            focusedInputIds.add(id)
        } else {
            focusedInputIds.remove(id)
        }
    }

    fun unregisterInput(id: Long): Boolean {
        keepZones.remove(id)
        return focusedInputIds.remove(id)
    }

    /**
     * 判断一次位于根坐标系的轻触是否应当触发收起键盘。
     *
     * @param tapRootOffset 轻触抬起位置（窗口根坐标）
     * @param isImeVisible 系统 WindowInsets 当前报告的软键盘可见状态
     */
    fun shouldDismissOnTap(tapRootOffset: Offset, isImeVisible: Boolean): Boolean {
        if (!hasFocusedInput && !isImeVisible) return false
        return keepZones.values.none { rect -> rect.contains(tapRootOffset) }
    }

    /**
     * 立即清除焦点并通知底层 IME 收起软键盘。
     */
    fun dismissKeyboard() {
        focusedInputIds.clear()
        onDismissAction()
    }

    companion object {
        private val idGenerator = AtomicLong(1L)

        fun nextZoneId(): Long = idGenerator.getAndIncrement()
    }
}

val LocalNuntiaInputController = staticCompositionLocalOf<NuntiaInputController?> { null }

/**
 * 在当前窗口作用域内创建并记住一个 [NuntiaInputController]。
 */
@Composable
fun rememberNuntiaInputController(
    focusManager: FocusManager = LocalFocusManager.current,
    keyboardController: SoftwareKeyboardController? = LocalSoftwareKeyboardController.current
): NuntiaInputController {
    return remember(focusManager, keyboardController) {
        NuntiaInputController {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }
}

/**
 * 标记该组件区域在轻触时不主动收起软键盘（适用于输入框本体及点击后将立刻聚焦新输入框的按钮，如「添加子任务」）。
 *
 * @param verticalPadding 垂直方向热区容差，避免轻触紧贴文字边缘时误触发收起
 */
fun Modifier.nuntiaKeepKeyboardOnTap(
    verticalPadding: Dp = 0.dp
): Modifier = composed {
    val controller = LocalNuntiaInputController.current ?: return@composed this
    val zoneId = remember { NuntiaInputController.nextZoneId() }
    val verticalPadPx = with(LocalDensity.current) { verticalPadding.toPx() }

    DisposableEffect(controller, zoneId) {
        onDispose {
            controller.unregisterKeepZone(zoneId)
        }
    }

    this.onGloballyPositioned { coordinates ->
        if (coordinates.isAttached) {
            val raw = coordinates.boundsInRoot()
            val adjusted = if (verticalPadPx > 0f) {
                Rect(
                    left = raw.left,
                    top = raw.top - verticalPadPx,
                    right = raw.right,
                    bottom = raw.bottom + verticalPadPx
                )
            } else {
                raw
            }
            controller.registerKeepZone(zoneId, adjusted)
        }
    }
}

/**
 * 在容器根层监听 `PointerEventPass.Initial` 阶段的轻触事件（绝不消费手势，完整保留子按钮/开关/滑动交互）：
 * 当软键盘打开或存在聚焦输入框时，轻触任意空白区域或非输入区按钮控件，均在目标按钮触发前同步清除焦点并收起软键盘。
 */
fun Modifier.nuntiaDismissKeyboardOnOutsideTap(
    controller: NuntiaInputController
): Modifier = composed {
    val view = LocalView.current
    var containerCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    this
        .onGloballyPositioned { coords ->
            containerCoordinates = coords
        }
        .pointerInput(controller, view) {
            val touchSlop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                val downPos = down.position
                var movedBeyondSlop = false
                var lastPos = downPos

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val tracked = event.changes.firstOrNull { it.id == down.id }
                    if (tracked != null) {
                        lastPos = tracked.position
                        if (!movedBeyondSlop &&
                            hypot(lastPos.x - downPos.x, lastPos.y - downPos.y) > touchSlop
                        ) {
                            movedBeyondSlop = true
                        }
                    }
                    val allUp = event.changes.all { !it.pressed }
                    if (allUp) {
                        if (!movedBeyondSlop) {
                            val coords = containerCoordinates
                            val rootOffset = if (coords != null && coords.isAttached) {
                                coords.localToRoot(lastPos)
                            } else {
                                lastPos
                            }
                            val imeVisible = ViewCompat.getRootWindowInsets(view)
                                ?.isVisible(WindowInsetsCompat.Type.ime()) == true
                            if (controller.shouldDismissOnTap(rootOffset, imeVisible)) {
                                controller.dismissKeyboard()
                            }
                        }
                        break
                    }
                }
            }
        }
}

/**
 * 自带统一键盘收起协调作用域的通用容器（适用于独立 Dialog、BottomSheet 或独立页面）。
 */
@Composable
fun NuntiaKeyboardDismissBox(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(NuntiaInputController) -> Unit
) {
    val controller = rememberNuntiaInputController()
    CompositionLocalProvider(LocalNuntiaInputController provides controller) {
        Box(
            modifier = modifier.nuntiaDismissKeyboardOnOutsideTap(controller)
        ) {
            content(controller)
        }
    }
}
