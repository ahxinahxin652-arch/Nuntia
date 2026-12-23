package com.ahxin.nuntia.ui.components

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * 全局共享一级页面 SnackbarHostState（挂载于顶层 Scaffold，与 NuntiaAddFab 自动协调防遮挡）。
 */
val LocalNuntiaSnackbarHostState = staticCompositionLocalOf<SnackbarHostState?> { null }

/**
 * 全应用统一右下角「新建/添加」悬浮按钮组件。
 *
 * @description 收敛任务页与待办页的新建入口至唯一可复用组件并托管于顶层宿主 Scaffold，彻底消除一级 Tab 切换动画（先淡出后延迟淡入）导致的按钮闪白重绘现象，同时完整保留按钮自身按压涟漪、阴影抬升等原生交互动画；后续只需修改本组件即可同步调整全应用所有添加按钮效果。
 * @author Ahxin
 * @date 2026-12-23
 */
@Composable
fun NuntiaAddFab(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    visible: Boolean = true
) {
    if (!visible) return
    FloatingActionButton(
        onClick = onClick,
        modifier = modifier,
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = contentDescription
        )
    }
}
