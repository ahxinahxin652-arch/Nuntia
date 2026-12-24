package com.ahxin.nuntia.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 统一软键盘收起控制器单元测试。
 *
 * @description 校验输入热区内外命中判定、输入框切换无闪烁、无焦点/无键盘不误触发、点击外部按钮触发收起以及离场清理逻辑。
 * @author Ahxin
 * @date 2026-12-24
 */
class NuntiaInputControllerTest {

    @Test
    fun tapOutsideDoesNothingWhenNoInputFocusedAndImeHidden() {
        var dismissCount = 0
        val controller = NuntiaInputController { dismissCount++ }
        controller.registerKeepZone(1L, Rect(0f, 0f, 300f, 80f))

        assertFalse(controller.shouldDismissOnTap(Offset(500f, 500f), isImeVisible = false))
        assertEquals(0, dismissCount)
    }

    @Test
    fun tapInsideFocusedFieldOrKeepZoneDoesNotDismiss() {
        val controller = NuntiaInputController {}
        controller.registerKeepZone(1L, Rect(20f, 100f, 400f, 160f))
        controller.registerKeepZone(2L, Rect(20f, 200f, 400f, 260f))
        controller.setInputFocused(1L, true)

        // 轻触当前输入框内部
        assertFalse(controller.shouldDismissOnTap(Offset(120f, 130f), isImeVisible = true))
        // 轻触另一个输入框内部（切换输入焦点不先闪烁收起）
        assertFalse(controller.shouldDismissOnTap(Offset(120f, 230f), isImeVisible = true))
    }

    @Test
    fun tapOnBlankAreaOrOtherButtonDismissesKeyboard() {
        var dismissCount = 0
        val controller = NuntiaInputController { dismissCount++ }
        controller.registerKeepZone(1L, Rect(20f, 100f, 400f, 160f))
        controller.setInputFocused(1L, true)

        assertTrue(controller.shouldDismissOnTap(Offset(120f, 500f), isImeVisible = true))
        controller.dismissKeyboard()

        assertEquals(1, dismissCount)
        assertFalse(controller.hasFocusedInput)
    }

    @Test
    fun tapOutsideDismissesEvenWhenOnlySystemImeIsVisible() {
        val controller = NuntiaInputController {}
        controller.registerKeepZone(1L, Rect(20f, 100f, 400f, 160f))

        assertTrue(controller.shouldDismissOnTap(Offset(10f, 10f), isImeVisible = true))
    }

    @Test
    fun unregisterFocusedInputReportsWasFocusedAndCleansUpZone() {
        val controller = NuntiaInputController {}
        controller.registerKeepZone(10L, Rect(0f, 0f, 200f, 60f))
        controller.setInputFocused(10L, true)

        assertTrue(controller.hasFocusedInput)
        assertTrue(controller.unregisterInput(10L))
        assertFalse(controller.hasFocusedInput)
        // 热区已移除，若系统 IME 仍可见则原区域轻触也应允许收起
        assertTrue(controller.shouldDismissOnTap(Offset(50f, 30f), isImeVisible = true))
    }
}
