package com.ahxin.nuntia.feature.cron.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.cron.CronTemplates
import com.ahxin.nuntia.core.database.ReminderUiMode
import com.ahxin.nuntia.feature.settings.PermissionChecker
import com.ahxin.nuntia.feature.settings.PermissionHealthStatus
import com.ahxin.nuntia.ui.theme.StatusWarning
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onCreateTask: () -> Unit,
    onEditTask: (Long) -> Unit,
    onOpenPermissions: () -> Unit,
    viewModel: HomeViewModel = koinViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var permStatus by remember { mutableStateOf(PermissionChecker.check(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        permStatus = PermissionChecker.check(context)
    }

    var showPauseSheet by remember { mutableStateOf(false) }
    var actionTask by remember { mutableStateOf<HomeTaskUiModel?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onCreateTask,
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "新建任务")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
                .padding(horizontal = 16.dp)
        ) {
            // Minimalist Large Title Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "任务",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    val subtitle = when {
                        uiState.isLoading -> " "
                        uiState.isGlobalPaused -> {
                            val resumeText = Instant.ofEpochMilli(uiState.globalPauseUntil!!)
                                .atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("HH:mm"))
                            "全局已暂停 · $resumeText 自动恢复"
                        }
                        uiState.activeCount == 0 -> "暂无开启中的定时任务"
                        else -> "${uiState.activeCount} 项开启 · 最近 ${uiState.earliestCountdown ?: ""}"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }

                IconButton(
                    onClick = { showPauseSheet = true },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    Icon(
                        imageVector = if (uiState.isGlobalPaused) Icons.Rounded.PlayCircleOutline else Icons.Rounded.PauseCircleOutline,
                        contentDescription = "全局临时暂停",
                        tint = if (uiState.isGlobalPaused) StatusWarning else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Slim single-line permission banner only if permissions are incomplete
            if (!permStatus.isAllReady) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(StatusWarning.copy(alpha = 0.14f))
                        .clickable(onClick = onOpenPermissions)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "有 ${permStatus.missingVerifiableCount} 项提醒权限未完善",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusWarning,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "去处理 ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = StatusWarning,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (uiState.isGlobalPaused) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "全局临时暂停中（零无效唤醒）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "立即恢复",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { viewModel.setGlobalPauseMinutes(null) }
                    )
                }
            }

            if (uiState.isLoading) {
                // 等待 Room 首帧结果返回期间保持干净背景，杜绝空态提示卡片短暂闪烁
                Spacer(modifier = Modifier.fillMaxSize())
            } else if (uiState.tasks.isEmpty()) {
                EmptyTasksCard(
                    onPickTemplate = { template ->
                        viewModel.addFromTemplate(template)
                        scope.launch { snackbarHostState.showSnackbar("已添加「${template.title}」") }
                    }
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(uiState.tasks, key = { it.entity.id }) { item ->
                        MinimalTaskCard(
                            item = item,
                            onClick = { onEditTask(item.entity.id) },
                            onToggle = { enabled -> viewModel.toggleEnabled(item.entity.id, enabled) },
                            onMoreClick = { actionTask = item }
                        )
                    }
                }
            }
        }
    }

    // Pause duration BottomSheet
    if (showPauseSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPauseSheet = false },
            sheetState = rememberModalBottomSheetState()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("全局临时暂停", style = MaterialTheme.typography.titleMedium)
                Text(
                    "暂停期间直接跳过排程，不唤醒 CPU，到期自动恢复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                listOf(30 to "暂停 30 分钟", 60 to "暂停 1 小时", 120 to "暂停 2 小时").forEach { (mins, label) ->
                    SheetActionRow(label = label) {
                        viewModel.setGlobalPauseMinutes(mins)
                        showPauseSheet = false
                        scope.launch { snackbarHostState.showSnackbar("已$label") }
                    }
                }
                if (uiState.isGlobalPaused) {
                    SheetActionRow(label = "立即恢复全部调度", highlight = true) {
                        viewModel.setGlobalPauseMinutes(null)
                        showPauseSheet = false
                        scope.launch { snackbarHostState.showSnackbar("已恢复定时调度") }
                    }
                }
            }
        }
    }

    // Task secondary actions BottomSheet (keeps home cards clean!)
    actionTask?.let { selected ->
        ModalBottomSheet(
            onDismissRequest = { actionTask = null },
            sheetState = rememberModalBottomSheetState()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = selected.entity.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                SheetActionRow(label = "5 秒后测试触发（可锁屏实测）", highlight = true) {
                    val ok = viewModel.triggerFiveSecondTest(selected.entity.id)
                    actionTask = null
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            if (ok) "已排程 5 秒后测试触发，可锁屏或切后台体验"
                            else "已排程测试（未授精确闹钟权限可能略有延迟）"
                        )
                    }
                }
                SheetActionRow(label = if (selected.entity.skipNext) "取消跳过下一次" else "跳过下一次触发") {
                    viewModel.toggleSkipNext(selected.entity.id)
                    actionTask = null
                }
                SheetActionRow(label = "编辑任务") {
                    val id = selected.entity.id
                    actionTask = null
                    onEditTask(id)
                }
                SheetActionRow(label = "删除任务", destructive = true) {
                    viewModel.deleteTask(selected.entity.id)
                    actionTask = null
                    scope.launch { snackbarHostState.showSnackbar("已删除「${selected.entity.title}」") }
                }
            }
        }
    }
}

@Composable
private fun MinimalTaskCard(
    item: HomeTaskUiModel,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onMoreClick: () -> Unit
) {
    val task = item.entity
    val dotColor = when (task.uiMode) {
        ReminderUiMode.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
        ReminderUiMode.TRANSIENT_OVERLAY -> MaterialTheme.colorScheme.primary
        ReminderUiMode.FULLSCREEN_FLASH -> StatusWarning
    }
    val modeLabel = when (task.uiMode) {
        ReminderUiMode.NONE -> "静默"
        ReminderUiMode.TRANSIENT_OVERLAY -> "轻弹窗"
        ReminderUiMode.FULLSCREEN_FLASH -> "强提醒"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (task.isEnabled) 1f else 0.55f)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val skipPrefix = if (task.skipNext) "已跳下次 · " else ""
            Text(
                text = "$skipPrefix${item.nextCountdownText} · $modeLabel · ${item.semanticSummary}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMoreClick, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "更多操作",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Switch(
                checked = task.isEnabled,
                onCheckedChange = onToggle
            )
        }
    }
}

@Composable
private fun EmptyTasksCard(
    onPickTemplate: (com.ahxin.nuntia.core.cron.CronPresetTemplate) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("快速开始", style = MaterialTheme.typography.titleMedium)
        Text(
            "还没有定时提醒，点选下方常用模板即可一键创建，或点击右下角「+」自定义 5 位 Cron。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        CronTemplates.presets.forEach { preset ->
            OutlinedButton(
                onClick = { onPickTemplate(preset) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("${preset.title}（${preset.cronExpr}）", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    label: String,
    highlight: Boolean = false,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val bg = when {
        destructive -> Color(0x1FEF4444)
        highlight -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        destructive -> Color(0xFFEF4444)
        highlight -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = fg,
            fontWeight = if (highlight || destructive) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}
