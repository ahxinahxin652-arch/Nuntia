package com.ahxin.nuntia.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ahxin.nuntia.ui.theme.LocalNuntiaMotion

/**
 * 一级底部导航页面（任务 / 待办 / 设置）统一固定顶栏组件。
 *
 * @description 统一三个一级 Tab 页面的顶部留白、标题排版、副标题与右侧操作区，并在内容区向下滚动时平滑淡入极细底部分割线；外层 MainActivity Scaffold 已统一消费系统状态栏高度，组件内部不重复叠加 statusBarsPadding。
 * @author Ahxin
 * @date 2026-12-21
 */
@Composable
fun NuntiaTabTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    isScrolled: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val motion = LocalNuntiaMotion.current
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 0.65f else 0f,
        animationSpec = tween(durationMillis = motion.screenFadeMs),
        label = "tabTopBarDividerAlpha"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                content = actions
            )
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha)
        )
    }
}

/**
 * 二级详情/编辑页面（编辑任务 / 权限体检 / 触发日志）统一紧凑顶栏组件。
 *
 * @description 采用 52dp 轻盈紧凑高度与统一左返回箭头，彻底避免与外层 MainActivity Scaffold 产生双重 statusBarsPadding 留白断层；支持无标题纯操作栏模式及滚动分割线微反馈。
 * @author Ahxin
 * @date 2026-12-21
 */
@Composable
fun NuntiaSubTopBar(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    backContentDescription: String = "返回",
    isScrolled: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val motion = LocalNuntiaMotion.current
    val dividerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 0.65f else 0f,
        animationSpec = tween(durationMillis = motion.screenFadeMs),
        label = "subTopBarDividerAlpha"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = backContentDescription,
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            if (!title.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                content = actions
            )
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha)
        )
    }
}
