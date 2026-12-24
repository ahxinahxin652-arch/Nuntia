package com.ahxin.nuntia.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ahxin.nuntia.ui.theme.StatusError

/**
 * 全应用统一单行定高无边框输入框组件。
 *
 * @description 允许占位提示语与输入文字使用不同字号或字重，通过外层固定高度容器与严格单行约束消除高度跳动；内置与 [LocalNuntiaInputController] 的热区注册、焦点联动与离场自动收起键盘，并默认提供 `ImeAction.Done` 一键收起键盘能力。
 * @author Ahxin
 * @date 2026-12-23
 */
@Composable
fun NuntiaSingleLineTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    fixedHeight: Dp = 28.dp,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium.copy(
        color = MaterialTheme.colorScheme.onSurface
    ),
    placeholderStyle: TextStyle = textStyle,
    placeholderColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
    cursorColor: Color = MaterialTheme.colorScheme.primary,
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    keyboardActions: KeyboardActions? = null
) {
    val controller = LocalNuntiaInputController.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val fieldId = remember { NuntiaInputController.nextZoneId() }

    val resolvedActions = keyboardActions ?: remember(controller, focusManager, keyboardController) {
        KeyboardActions(
            onDone = {
                if (controller != null) {
                    controller.dismissKeyboard()
                } else {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                }
            }
        )
    }

    DisposableEffect(controller, fieldId) {
        onDispose {
            if (controller != null && controller.unregisterInput(fieldId)) {
                controller.dismissKeyboard()
            }
        }
    }

    BasicTextField(
        value = value,
        onValueChange = { raw ->
            val sanitized = if (raw.contains('\n') || raw.contains('\r')) {
                raw.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')
            } else {
                raw
            }
            onValueChange(sanitized)
        },
        singleLine = true,
        maxLines = 1,
        textStyle = textStyle,
        cursorBrush = SolidColor(cursorColor),
        keyboardOptions = keyboardOptions,
        keyboardActions = resolvedActions,
        modifier = modifier
            .fillMaxWidth()
            .height(fixedHeight)
            .nuntiaKeepKeyboardOnTap(verticalPadding = 4.dp)
            .onFocusChanged { focusState ->
                controller?.setInputFocused(fieldId, focusState.isFocused)
            },
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = placeholderStyle,
                        color = placeholderColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                innerTextField()
            }
        }
    )
}

/**
 * 全应用统一单行定高圆角描边输入框组件。
 *
 * @description 专为 Cron 表达式等带描边输入场景设计：锁定 52dp 固定高度并强制单行不换行；内置与 [LocalNuntiaInputController] 的热区注册、焦点联动与离场自动收起键盘（如切换「手写 Cron / 快捷构建」时自动收起），并默认提供 `ImeAction.Done` 一键收起键盘能力。
 * @author Ahxin
 * @date 2026-12-23
 */
@Composable
fun NuntiaOutlinedSingleLineTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    fixedHeight: Dp = 52.dp,
    isError: Boolean = false,
    shape: Shape = RoundedCornerShape(14.dp),
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge.copy(
        color = MaterialTheme.colorScheme.onSurface
    ),
    placeholderStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    placeholderColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    keyboardActions: KeyboardActions? = null
) {
    val controller = LocalNuntiaInputController.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val fieldId = remember { NuntiaInputController.nextZoneId() }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val resolvedActions = keyboardActions ?: remember(controller, focusManager, keyboardController) {
        KeyboardActions(
            onDone = {
                if (controller != null) {
                    controller.dismissKeyboard()
                } else {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                }
            }
        )
    }

    DisposableEffect(controller, fieldId) {
        onDispose {
            if (controller != null && controller.unregisterInput(fieldId)) {
                controller.dismissKeyboard()
            }
        }
    }

    val borderColor = when {
        isError -> StatusError
        isFocused -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    val borderWidth = if (isFocused || isError) 1.5.dp else 1.dp

    BasicTextField(
        value = value,
        onValueChange = { raw ->
            val sanitized = if (raw.contains('\n') || raw.contains('\r')) {
                raw.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')
            } else {
                raw
            }
            onValueChange(sanitized)
        },
        singleLine = true,
        maxLines = 1,
        textStyle = textStyle,
        cursorBrush = SolidColor(if (isError) StatusError else MaterialTheme.colorScheme.primary),
        interactionSource = interactionSource,
        keyboardOptions = keyboardOptions,
        keyboardActions = resolvedActions,
        modifier = modifier
            .fillMaxWidth()
            .height(fixedHeight)
            .nuntiaKeepKeyboardOnTap(verticalPadding = 2.dp)
            .onFocusChanged { focusState ->
                controller?.setInputFocused(fieldId, focusState.isFocused)
            }
            .border(width = borderWidth, color = borderColor, shape = shape)
            .padding(horizontal = 14.dp),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = placeholderStyle,
                        color = placeholderColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                innerTextField()
            }
        }
    )
}
