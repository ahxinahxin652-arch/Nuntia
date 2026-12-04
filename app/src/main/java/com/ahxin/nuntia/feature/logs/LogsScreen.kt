package com.ahxin.nuntia.feature.logs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahxin.nuntia.core.database.ReminderLogEntity
import com.ahxin.nuntia.core.database.ReminderLogResult
import com.ahxin.nuntia.core.diagnostics.TriggerEnvSnapshot
import com.ahxin.nuntia.ui.theme.StatusError
import com.ahxin.nuntia.ui.theme.StatusSuccess
import com.ahxin.nuntia.ui.theme.StatusWarning
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(
    onBack: () -> Unit,
    viewModel: LogsViewModel = koinViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var showClearDialog by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var selectedLog by remember { mutableStateOf<ReminderLogEntity?>(null) }

    val listTimeFmt = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm:ss") }
    val detailTimeFmt = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS") }

    // 切换筛选条件时回到顶部
    LaunchedEffect(state.selectedFilter) {
        listState.scrollToItem(0)
    }

    // 滑动接近底部时自动触发下一页（每批 50 条）懒加载
    LaunchedEffect(listState, state.logs.size, state.hasMore, state.isLoadingMore) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            totalItems > 0 && lastVisible >= totalItems - 6
        }
            .distinctUntilChanged()
            .collect { nearBottom ->
                if (nearBottom && state.hasMore && !state.isLoadingMore && !state.isInitialLoading) {
                    viewModel.loadNextPage()
                }
            }
    }

    val saveTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            viewModel.saveDiagnosticsToUri(context, uri) { msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回设置")
                    }
                },
                title = { Text("触发日志与延迟诊断", style = MaterialTheme.typography.titleMedium) },
                actions = {
                    TextButton(onClick = { showExportSheet = true }) {
                        Text("导出")
                    }
                    if (state.diagnostics.totalCount > 0 || state.logs.isNotEmpty()) {
                        TextButton(onClick = { showClearDialog = true }) {
                            Text("清空", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 7-day Diagnostic Summary Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(vertical = 16.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                DiagMetric(
                    value = formatDelay(state.diagnostics.avgDelayMs),
                    label = "7日平均延迟",
                    accent = StatusSuccess
                )
                DiagMetric(
                    value = formatDelay(state.diagnostics.maxDelayMs),
                    label = "最大正常延迟",
                    accent = MaterialTheme.colorScheme.onSurface
                )
                DiagMetric(
                    value = "${state.diagnostics.degradedCount} / ${state.diagnostics.missedCount}",
                    label = "降级 / 错过",
                    accent = StatusWarning
                )
            }

            // Filter Chips
            val filters = listOf(
                null to "全部",
                ReminderLogResult.AUTO_COMPLETED to "自动完成",
                ReminderLogResult.USER_DISMISSED to "用户关闭",
                ReminderLogResult.SNOOZED to "稍后",
                ReminderLogResult.DEGRADED to "降级",
                ReminderLogResult.MISSED to "错过",
                ReminderLogResult.TIMEOUT to "超时",
                ReminderLogResult.FAILED to "异常"
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filters.forEach { (resultFilter, label) ->
                    val selected = state.selectedFilter == resultFilter
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surface
                            )
                            .clickable { viewModel.selectFilter(resultFilter) }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (state.isInitialLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                }
            } else if (state.logs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "近 7 日暂无触发记录",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    itemsIndexed(state.logs, key = { _, item -> item.id }) { idx, log ->
                        val snapshot = remember(log.id, log.envSnapshot) {
                            TriggerEnvSnapshot.fromJson(log.envSnapshot)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedLog = log }
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = log.taskTitleSnapshot,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = resultLabel(log.result),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = resultColor(log.result),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            val schedStr = Instant.ofEpochMilli(log.scheduledAt)
                                .atZone(ZoneId.systemDefault()).format(listTimeFmt)
                            val trigStr = Instant.ofEpochMilli(log.triggeredAt)
                                .atZone(ZoneId.systemDefault()).format(listTimeFmt)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "$schedStr → $trigStr",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatDelay(log.delayMs),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (log.delayMs > 2_000L) StatusError else StatusSuccess
                                )
                            }
                            if (!log.detailNote.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = log.detailNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (snapshot != null) {
                                Spacer(modifier = Modifier.height(3.dp))
                                val apiTag = TriggerEnvSnapshot.shortAlarmApiName(snapshot.actualAlarmApi)
                                    ?: TriggerEnvSnapshot.formatScheduleMode(snapshot.effectiveScheduleMode)
                                Text(
                                    text = "${TriggerEnvSnapshot.formatDispatchPath(snapshot.dispatchPath)} · $apiTag · ${TriggerEnvSnapshot.formatScreenState(snapshot.screenState)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        if (idx < state.logs.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                    }

                    // 列表底部懒加载状态栏
                    item(key = "footer_loader") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                state.isLoadingMore -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Text(
                                            text = "正在加载下一批日志…",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                state.hasMore -> {
                                    TextButton(onClick = { viewModel.loadNextPage() }) {
                                        Text("点击或上滑加载更多", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                else -> {
                                    Text(
                                        text = "已加载全部近 7 日记录（共 ${state.logs.size} 条）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    // 单条日志详细调试弹窗
    selectedLog?.let { log ->
        val snapshot = remember(log.id, log.envSnapshot) {
            TriggerEnvSnapshot.fromJson(log.envSnapshot)
        }
        val zone = remember { ZoneId.systemDefault() }
        val schedFull = Instant.ofEpochMilli(log.scheduledAt).atZone(zone).format(detailTimeFmt)
        val trigFull = Instant.ofEpochMilli(log.triggeredAt).atZone(zone).format(detailTimeFmt)

        ModalBottomSheet(
            onDismissRequest = { selectedLog = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = log.taskTitleSnapshot,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(resultColor(log.result).copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = resultLabel(log.result),
                            style = MaterialTheme.typography.labelMedium,
                            color = resultColor(log.result),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // 基础时间与任务信息卡片
                DetailSectionCard(title = "基础与时间信息") {
                    DetailKeyValueRow("日志编号", "#${log.id}")
                    DetailKeyValueRow("关联任务 ID", log.taskId?.toString() ?: "无（系统级事件）")
                    DetailKeyValueRow("执行结果", "${resultLabel(log.result)} (${log.result.name})")
                    DetailKeyValueRow("计划触发时间", schedFull, monospace = true)
                    DetailKeyValueRow("实际触发时间", trigFull, monospace = true)
                    DetailKeyValueRow(
                        label = "触发延迟",
                        value = formatDetailedDelay(log.delayMs),
                        valueColor = if (log.delayMs > 2_000L) StatusError else StatusSuccess,
                        monospace = true
                    )
                    if (!log.detailNote.isNullOrBlank()) {
                        DetailKeyValueRow("执行备注", log.detailNote)
                    }
                }

                // 触发瞬间权限与运行现场卡片
                if (snapshot != null) {
                    DetailSectionCard(title = "发生时系统权限（实测）") {
                        DetailBoolRow(
                            "通知权限",
                            snapshot.notifGranted,
                            trueText = "已开启（${TriggerEnvSnapshot.formatChannelImportance(snapshot.popupChannelImportance)}）",
                            falseText = "未开启"
                        )
                        DetailBoolRow("精确闹钟权限", snapshot.exactAlarm)
                        DetailBoolRow("后台无限制运行", snapshot.batteryUnrestricted)
                        DetailBoolRow(
                            "后台运行受限",
                            !snapshot.backgroundRestricted,
                            trueText = "未受限",
                            falseText = "已被系统限制"
                        )
                        DetailKeyValueRow("应用待机分组", snapshot.standbyBucket, monospace = true)
                        DetailBoolRow("悬浮窗权限", snapshot.overlay)
                        DetailBoolRow("全屏通知权限", snapshot.fullScreenIntent)
                    }

                    DetailSectionCard(title = "发生时策略与设备现场") {
                        DetailKeyValueRow("唤醒路径", TriggerEnvSnapshot.formatDispatchApi(snapshot.dispatchPath))
                        DetailKeyValueRow(
                            label = "实际唤醒 API",
                            value = snapshot.actualAlarmApi ?: "旧版记录未采集",
                            monospace = true
                        )
                        if (snapshot.wakingAlarmAt != null && kotlin.math.abs(snapshot.wakingAlarmAt - log.scheduledAt) > 1_000L) {
                            val batchAlarmStr = Instant.ofEpochMilli(snapshot.wakingAlarmAt)
                                .atZone(zone).format(detailTimeFmt)
                            DetailKeyValueRow(
                                label = "批次闹钟原定",
                                value = batchAlarmStr,
                                valueColor = StatusWarning,
                                monospace = true
                            )
                        }
                        if (!snapshot.taskExpectedApi.isNullOrBlank() &&
                            !snapshot.actualAlarmApi.isNullOrBlank() &&
                            snapshot.actualAlarmApi != TriggerEnvSnapshot.API_NONE &&
                            snapshot.taskExpectedApi != snapshot.actualAlarmApi
                        ) {
                            DetailKeyValueRow(
                                label = "任务期望 API",
                                value = "${snapshot.taskExpectedApi}（与实际不一致）",
                                valueColor = StatusWarning,
                                monospace = true
                            )
                        }
                        if (!snapshot.deliveryApi.isNullOrBlank()) {
                            DetailKeyValueRow("提醒呈递 API", snapshot.deliveryApi, monospace = true)
                        }
                        DetailKeyValueRow("实际排程模式", TriggerEnvSnapshot.formatScheduleMode(snapshot.effectiveScheduleMode))
                        DetailBoolRow("后台常驻守护", snapshot.keepAliveEnabled, trueText = "开启", falseText = "关闭")
                        if (!snapshot.preferAlarmClock) {
                            DetailBoolRow("历史强准点开关", false, trueText = "开启", falseText = "关闭（旧版）")
                        }
                        DetailKeyValueRow("睡眠免打扰", if (snapshot.dndEnabled) "开启" else "关闭")
                        DetailKeyValueRow("触发时屏幕态", TriggerEnvSnapshot.formatScreenState(snapshot.screenState))
                        DetailKeyValueRow("系统省电模式", if (snapshot.powerSaveMode) "开启" else "关闭")
                        DetailKeyValueRow("系统 Doze 休眠", if (snapshot.deviceIdleDoze) "是" else "否")
                        if (!snapshot.lastProcessExitReason.isNullOrBlank()) {
                            DetailKeyValueRow(
                                label = "上次进程退出",
                                value = snapshot.lastProcessExitReason,
                                valueColor = StatusWarning,
                                monospace = true
                            )
                        }
                    }
                } else {
                    DetailSectionCard(title = "发生时权限与现场") {
                        Text(
                            text = "该记录产生于旧版本，未采集触发瞬间的权限与应用状态快照。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        val singleText = buildSingleLogCopyText(log, schedFull, trigFull, snapshot, zone)
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("nuntia_log_${log.id}", singleText))
                        selectedLog = null
                        scope.launch { snackbarHostState.showSnackbar("已复制该条日志完整调试信息") }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("复制本条调试信息")
                }
            }
        }
    }

    if (showExportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showExportSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("导出近 7 日诊断报告 (.txt)", style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = {
                        showExportSheet = false
                        viewModel.prepareDiagnosticsShareFile(context) { res ->
                            res.onSuccess { (uri, fileName) ->
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, "Nuntia 近 7 日诊断报告 ($fileName)")
                                    clipData = ClipData.newRawUri(fileName, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching {
                                    context.startActivity(Intent.createChooser(shareIntent, "分享 .txt 诊断报告"))
                                }.onFailure {
                                    scope.launch { snackbarHostState.showSnackbar("未找到可用的文件分享应用") }
                                }
                            }.onFailure { err ->
                                scope.launch {
                                    snackbarHostState.showSnackbar("生成报告失败：${err.message ?: err.javaClass.simpleName}")
                                }
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("分享 .txt 文件")
                }
                OutlinedButton(
                    onClick = {
                        showExportSheet = false
                        saveTxtLauncher.launch(viewModel.buildDefaultExportFileName())
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("保存 .txt 到本地")
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空全部日志？") },
            text = { Text("此操作会删除所有本地触发记录与延迟统计，无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearAll()
                    showClearDialog = false
                }) { Text("确认清空", color = StatusError) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun DetailSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
        )
        content()
    }
}

@Composable
private fun DetailKeyValueRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    monospace: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = valueColor,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}

@Composable
private fun DetailBoolRow(
    label: String,
    ok: Boolean,
    trueText: String = "已开启",
    falseText: String = "未开启"
) {
    DetailKeyValueRow(
        label = label,
        value = if (ok) trueText else falseText,
        valueColor = if (ok) StatusSuccess else StatusWarning
    )
}

@Composable
private fun DiagMetric(value: String, label: String, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
            color = accent,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

private fun buildSingleLogCopyText(
    log: ReminderLogEntity,
    schedFull: String,
    trigFull: String,
    snapshot: TriggerEnvSnapshot?,
    zone: ZoneId
): String = buildString {
    appendLine("日志 #${log.id} | [${log.result.name}] ${log.taskTitleSnapshot} (taskId=${log.taskId ?: "N/A"})")
    appendLine("计划：$schedFull -> 实际：$trigFull (${formatDetailedDelay(log.delayMs)})")
    if (!log.detailNote.isNullOrBlank()) {
        appendLine("备注：${log.detailNote}")
    }
    if (snapshot != null) {
        appendLine("现场：${snapshot.toCompactSummary(taskScheduledAt = log.scheduledAt, zoneId = zone)}")
    } else {
        appendLine("现场：历史版本记录（无触发时权限快照）")
    }
}

private fun formatDelay(ms: Long): String =
    String.format(Locale.US, "+%.2fs", ms / 1000.0)

private fun formatDetailedDelay(ms: Long): String = when {
    ms < 1_000L -> "+${ms}ms"
    ms < 60_000L -> String.format(Locale.US, "+%.2fs (%dms)", ms / 1000.0, ms)
    else -> {
        val totalSec = ms / 1000L
        "+${totalSec / 60L}m${totalSec % 60L}s (${ms}ms)"
    }
}

private fun resultLabel(result: ReminderLogResult): String = when (result) {
    ReminderLogResult.AUTO_COMPLETED -> "自动完成"
    ReminderLogResult.USER_DISMISSED -> "用户关闭"
    ReminderLogResult.SNOOZED -> "稍后提醒"
    ReminderLogResult.TIMEOUT -> "超时停止"
    ReminderLogResult.SKIPPED -> "已跳过"
    ReminderLogResult.DEGRADED -> "降级执行"
    ReminderLogResult.MISSED -> "错过未补发"
    ReminderLogResult.FAILED -> "执行异常"
}

@Composable
private fun resultColor(result: ReminderLogResult) = when (result) {
    ReminderLogResult.AUTO_COMPLETED -> StatusSuccess
    ReminderLogResult.USER_DISMISSED -> MaterialTheme.colorScheme.primary
    ReminderLogResult.SNOOZED -> MaterialTheme.colorScheme.primary
    ReminderLogResult.DEGRADED, ReminderLogResult.TIMEOUT -> StatusWarning
    ReminderLogResult.MISSED, ReminderLogResult.FAILED -> StatusError
    ReminderLogResult.SKIPPED -> MaterialTheme.colorScheme.onSurfaceVariant
}
