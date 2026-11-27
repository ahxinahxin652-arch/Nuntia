package com.ahxin.nuntia.feature.logs

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahxin.nuntia.core.database.LatencyDiagnostics
import com.ahxin.nuntia.core.database.LogRepository
import com.ahxin.nuntia.core.database.ReminderLogEntity
import com.ahxin.nuntia.core.database.ReminderLogResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private data class LogsPageState(
    val items: List<ReminderLogEntity> = emptyList(),
    val isInitialLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false
)

data class LogsUiState(
    val selectedFilter: ReminderLogResult? = null,
    val logs: List<ReminderLogEntity> = emptyList(),
    val diagnostics: LatencyDiagnostics = LatencyDiagnostics(0, 0, 0, 0, 0),
    val isInitialLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false
)

/**
 * 触发日志与延迟诊断页 ViewModel。
 *
 * @description 聚合近 7 日触发延迟统计并采用每批 50 条的真分页懒加载机制提供历史日志流，支持单条详情查看、生成带精确时间与权限快照的 .txt 诊断报告文件（FileProvider 附件分享与 SAF 保存至本地）以及清空日志。
 * @author Ahxin
 * @date 2026-11-24
 */
class LogsViewModel(
    private val logRepository: LogRepository
) : ViewModel() {

    companion object {
        const val PAGE_SIZE = 50
    }

    private val fileTimestampFmt = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
    private val filterFlow = MutableStateFlow<ReminderLogResult?>(null)
    private val pageStateFlow = MutableStateFlow(LogsPageState())
    private val diagnosticsFlow = logRepository.observeSevenDayDiagnostics()

    private var loadJob: Job? = null

    val uiState: StateFlow<LogsUiState> = combine(
        filterFlow,
        pageStateFlow,
        diagnosticsFlow
    ) { filter, page, diag ->
        LogsUiState(
            selectedFilter = filter,
            logs = page.items,
            diagnostics = diag,
            isInitialLoading = page.isInitialLoading,
            isLoadingMore = page.isLoadingMore,
            hasMore = page.hasMore
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LogsUiState())

    init {
        loadFirstPage()
        // 当近 7 日日志总数发生变动（新增触发或清空）时，同步刷新当前列表
        viewModelScope.launch {
            diagnosticsFlow
                .map { it.totalCount }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    val targetCount = maxOf(PAGE_SIZE, pageStateFlow.value.items.size)
                    refreshCurrentWindow(targetCount)
                }
        }
    }

    fun selectFilter(filter: ReminderLogResult?) {
        if (filterFlow.value == filter) return
        filterFlow.value = filter
        loadFirstPage()
    }

    fun loadNextPage() {
        val current = pageStateFlow.value
        if (current.isInitialLoading || current.isLoadingMore || !current.hasMore) return

        val activeFilter = filterFlow.value
        val offset = current.items.size
        pageStateFlow.value = current.copy(isLoadingMore = true)

        loadJob = viewModelScope.launch {
            val (nextItems, hasMore) = logRepository.getSevenDayLogsPage(
                filter = activeFilter,
                offset = offset,
                pageSize = PAGE_SIZE
            )
            if (filterFlow.value != activeFilter) return@launch
            val existingIds = current.items.asSequence().map { it.id }.toHashSet()
            val merged = current.items + nextItems.filter { it.id !in existingIds }
            pageStateFlow.value = LogsPageState(
                items = merged,
                isInitialLoading = false,
                isLoadingMore = false,
                hasMore = hasMore
            )
        }
    }

    private fun loadFirstPage() {
        loadJob?.cancel()
        val activeFilter = filterFlow.value
        pageStateFlow.value = LogsPageState(isInitialLoading = true)
        loadJob = viewModelScope.launch {
            val (firstPage, hasMore) = logRepository.getSevenDayLogsPage(
                filter = activeFilter,
                offset = 0,
                pageSize = PAGE_SIZE
            )
            if (filterFlow.value != activeFilter) return@launch
            pageStateFlow.value = LogsPageState(
                items = firstPage,
                isInitialLoading = false,
                isLoadingMore = false,
                hasMore = hasMore
            )
        }
    }

    private fun refreshCurrentWindow(targetCount: Int) {
        loadJob?.cancel()
        val activeFilter = filterFlow.value
        loadJob = viewModelScope.launch {
            val (rows, hasMore) = logRepository.getSevenDayLogsPage(
                filter = activeFilter,
                offset = 0,
                pageSize = targetCount
            )
            if (filterFlow.value != activeFilter) return@launch
            pageStateFlow.value = LogsPageState(
                items = rows,
                isInitialLoading = false,
                isLoadingMore = false,
                hasMore = hasMore
            )
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            logRepository.clearAll()
            pageStateFlow.value = LogsPageState(
                items = emptyList(),
                isInitialLoading = false,
                isLoadingMore = false,
                hasMore = false
            )
        }
    }

    fun buildDefaultExportFileName(): String =
        "nuntia_diagnostics_${LocalDateTime.now().format(fileTimestampFmt)}.txt"

    /**
     * 在应用缓存目录生成 UTF-8 .txt 诊断报告并通过 FileProvider 返回可分享的临时只读 Uri。
     */
    fun prepareDiagnosticsShareFile(context: Context, onReady: (Result<Pair<Uri, String>>) -> Unit) {
        viewModelScope.launch {
            val result = runCatching {
                val reportText = logRepository.buildDiagnosticsText()
                val fileName = buildDefaultExportFileName()
                withContext(Dispatchers.IO) {
                    val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                    exportDir.listFiles()?.filter { it.name.startsWith("nuntia_diagnostics_") }?.forEach {
                        runCatching { it.delete() }
                    }
                    val targetFile = File(exportDir, fileName)
                    targetFile.writeText(reportText, Charsets.UTF_8)
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        targetFile
                    )
                    uri to fileName
                }
            }
            onReady(result)
        }
    }

    /**
     * 通过 SAF 将 UTF-8 .txt 诊断报告写入用户选定的本地文件位置。
     */
    fun saveDiagnosticsToUri(context: Context, uri: Uri, onResult: (String) -> Unit) {
        viewModelScope.launch {
            runCatching {
                val reportText = logRepository.buildDiagnosticsText()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(reportText.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }.onSuccess {
                onResult("诊断报告 .txt 已保存到本地")
            }.onFailure { err ->
                onResult("保存失败：${err.message ?: err.javaClass.simpleName}")
            }
        }
    }
}
