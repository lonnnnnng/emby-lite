package com.yellowgm.emby.ui.offline

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.R
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.versionLabel
import com.yellowgm.emby.data.offline.DownloadProblem
import com.yellowgm.emby.data.offline.DownloadStatus
import com.yellowgm.emby.data.offline.OfflineDownload
import com.yellowgm.emby.data.offline.OfflineDownloadService
import com.yellowgm.emby.data.offline.OfflineDownloads
import com.yellowgm.emby.data.offline.offlineEligibility
import com.yellowgm.emby.ui.common.HillsTopBar
import com.yellowgm.emby.ui.common.LoadingIndicator
import com.yellowgm.emby.ui.common.formatClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun DownloadsScreen(
    downloads: OfflineDownloads,
    focusedId: String?,
    onBack: () -> Unit,
    onPlay: (String) -> Unit,
) {
    val context = LocalContext.current
    val index by downloads.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var loadError by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    var selectedCompleteTab by rememberSaveable(focusedId) { mutableStateOf<Boolean?>(null) }
    var confirm by remember { mutableStateOf<DeleteDownload?>(null) }
    var batchConfirm by remember { mutableStateOf<BatchDownloadConfirmation?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var pending by remember { mutableStateOf(false) }
    LaunchedEffect(focusedId) {
        try {
            downloads.ready.await()
            ready = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadError = "无法读取本机下载记录"
        }
    }

    fun runAction(action: suspend () -> Unit) {
        if (pending) return
        pending = true
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                snackbar.showSnackbar((failure as? DownloadProblem)?.message ?: "操作失败，请重试")
            } finally {
                pending = false
            }
        }
    }

    val active = index.downloads.count { it.status != DownloadStatus.COMPLETE }
    val completed = index.downloads.size - active
    // long：快速完成的任务直接定位到完成项。用户主动切换标签后按用户选择显示。
    val completeTab = selectedCompleteTab ?: if (focusedId == null) active == 0 && completed > 0 else
        index.downloads.any { it.id == focusedId && it.status == DownloadStatus.COMPLETE }
    val rows = index.downloads.asReversed().filter { (it.status == DownloadStatus.COMPLETE) == completeTab }
        .sortedByDescending { it.id == focusedId }
    val selectedRows = rows.filter { it.id in selectedIds }

    fun runBatch(action: BatchDownloadAction, tasks: List<OfflineDownload>) {
        if (pending || tasks.isEmpty()) return
        pending = true
        scope.launch {
            // long：下载队列按单任务运行，批量动作逐项串行处理并继续执行其余项，最后汇总部分失败。
            val failures = mutableListOf<Pair<OfflineDownload, String>>()
            var succeeded = 0
            try {
                tasks.forEach { task ->
                    try {
                        when (action) {
                            BatchDownloadAction.PAUSE -> downloads.pause(task.id)
                            BatchDownloadAction.RESUME -> downloads.resume(task.id, restart = task.restartRequired)
                            BatchDownloadAction.DELETE -> downloads.delete(task.id)
                        }
                        succeeded++
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        failures += task to ((failure as? DownloadProblem)?.message ?: "操作失败")
                    }
                }
                if (action == BatchDownloadAction.RESUME && succeeded > 0) {
                    OfflineDownloadService.start(context, downloads)
                }
                selectedIds = failures.mapTo(linkedSetOf()) { it.first.id }
                selectionMode = failures.isNotEmpty()
                val actionName = when (action) {
                    BatchDownloadAction.PAUSE -> "暂停"
                    BatchDownloadAction.RESUME -> "继续"
                    BatchDownloadAction.DELETE -> "删除"
                }
                val summary = if (failures.isEmpty()) "已${actionName} $succeeded 项"
                else "已${actionName} $succeeded 项，${failures.size} 项失败：${failures.first().second}"
                snackbar.showSnackbar(summary)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                snackbar.showSnackbar((failure as? DownloadProblem)?.message ?: "批量操作未能完成")
            } finally {
                pending = false
            }
        }
    }

    fun requestBatch(action: BatchDownloadAction) {
        val candidates = when (action) {
            BatchDownloadAction.PAUSE -> selectedRows.filter {
                it.status in setOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_WIFI, DownloadStatus.DOWNLOADING)
            }
            BatchDownloadAction.RESUME -> selectedRows.filter {
                it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED
            }
            BatchDownloadAction.DELETE -> selectedRows
        }
        if (candidates.isEmpty()) return
        when (action) {
            BatchDownloadAction.DELETE -> batchConfirm = BatchDownloadConfirmation(action, candidates)
            BatchDownloadAction.RESUME -> if (candidates.any { it.restartRequired }) {
                batchConfirm = BatchDownloadConfirmation(action, candidates)
            } else runBatch(action, candidates)
            BatchDownloadAction.PAUSE -> runBatch(action, candidates)
        }
    }

    Scaffold(topBar = { HillsTopBar("下载", onBack) }, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("仅通过 Wi-Fi 下载", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = index.wifiOnly, enabled = ready && !pending,
                    onCheckedChange = { enabled -> runAction { downloads.setWifiOnly(enabled) } },
                )
            }
            PrimaryTabRow(selectedTabIndex = if (completeTab) 1 else 0) {
                Tab(!completeTab, enabled = !pending, onClick = {
                    selectedCompleteTab = false
                    selectionMode = false
                    selectedIds = emptySet()
                }, text = { Text("任务 · $active") })
                Tab(completeTab, enabled = !pending, onClick = {
                    selectedCompleteTab = true
                    selectionMode = false
                    selectedIds = emptySet()
                }, text = { Text("已完成 · $completed") })
            }
            if (ready && rows.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (selectionMode) "已选 ${selectedRows.size} 项" else "",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (selectionMode) {
                        TextButton(enabled = !pending, onClick = {
                            selectedIds = if (selectedRows.size == rows.size) emptySet() else rows.mapTo(linkedSetOf()) { it.id }
                        }) { Text(if (selectedRows.size == rows.size) "取消全选" else "全选") }
                        TextButton(enabled = !pending, onClick = {
                            selectionMode = false
                            selectedIds = emptySet()
                        }) { Text("取消") }
                    } else {
                        TextButton(enabled = !pending, onClick = {
                            selectionMode = true
                            selectedIds = emptySet()
                        }) { Text("选择") }
                    }
                }
            }
            if (!ready || rows.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (!ready && loadError == null) LoadingIndicator()
                    else Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Icon(painterResource(R.drawable.ic_offline_download), null, Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            loadError ?: if (completeTab) "暂无已完成的下载" else "暂无下载任务",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (ready && !completeTab) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "可从影片或单集详情添加下载",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(rows, key = { it.id }) { task ->
                    DownloadRow(
                        task = task,
                        enabled = !pending,
                        selectionMode = selectionMode,
                        selected = task.id in selectedIds,
                        onSelectedChange = { selected ->
                            selectedIds = if (selected) selectedIds + task.id else selectedIds - task.id
                        },
                        onPlay = { onPlay(task.id) },
                        onPause = { runAction { downloads.pause(task.id) } },
                        onResume = { restart ->
                            if (restart) confirm = DeleteDownload(task, restart = true)
                            else runAction {
                                downloads.resume(task.id, restart = false)
                                OfflineDownloadService.start(context, downloads)
                            }
                        },
                        onDelete = { confirm = DeleteDownload(task) },
                    )
                }
            }
            if (selectionMode && selectedRows.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val hasActive = selectedRows.any {
                            it.status in setOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_WIFI, DownloadStatus.DOWNLOADING)
                        }
                        val hasResumable = selectedRows.any {
                            it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED
                        }
                        TextButton(
                            modifier = Modifier.weight(1f),
                            enabled = !pending && hasActive,
                            onClick = { requestBatch(BatchDownloadAction.PAUSE) },
                        ) { Text("暂停") }
                        TextButton(
                            modifier = Modifier.weight(1f),
                            enabled = !pending && hasResumable,
                            onClick = { requestBatch(BatchDownloadAction.RESUME) },
                        ) { Text("继续") }
                        TextButton(
                            modifier = Modifier.weight(1f),
                            enabled = !pending,
                            onClick = { requestBatch(BatchDownloadAction.DELETE) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("删除") }
                    }
                }
            }
        }
    }

    confirm?.let { action ->
        val task = action.task
        val completedTask = task.status == DownloadStatus.COMPLETE
        val label = when {
            action.restart -> "重新下载"
            completedTask -> "删除下载"
            else -> "取消任务"
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(label) },
            text = { Text(if (action.restart) "将清除已下载的部分文件并重新开始。" else "将从本机移除「${task.title}」的下载文件。") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    runAction {
                        if (action.restart) {
                            downloads.resume(task.id, restart = true)
                            OfflineDownloadService.start(context, downloads)
                        } else downloads.delete(task.id)
                    }
                }) { Text(label) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("返回") } },
        )
    }

    batchConfirm?.let { action ->
        val restartCount = action.tasks.count { it.restartRequired }
        val deleting = action.action == BatchDownloadAction.DELETE
        AlertDialog(
            onDismissRequest = { if (!pending) batchConfirm = null },
            title = { Text(if (deleting) "删除 ${action.tasks.size} 项下载？" else "重新下载 ${restartCount} 项？") },
            text = {
                Text(if (deleting) "将从本机移除所选任务及其已下载文件。"
                else "其中 $restartCount 项需要清除已下载的部分文件并重新开始，其余任务会从现有进度继续。")
            },
            confirmButton = {
                TextButton(enabled = !pending, onClick = {
                    batchConfirm = null
                    runBatch(action.action, action.tasks)
                }) { Text(if (deleting) "删除" else "继续") }
            },
            dismissButton = { TextButton(enabled = !pending, onClick = { batchConfirm = null }) { Text("取消") } },
        )
    }
}

private data class DeleteDownload(val task: OfflineDownload, val restart: Boolean = false)
private enum class BatchDownloadAction { PAUSE, RESUME, DELETE }
private data class BatchDownloadConfirmation(val action: BatchDownloadAction, val tasks: List<OfflineDownload>)

@Composable
private fun DownloadRow(
    task: OfflineDownload,
    enabled: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val completed = task.status == DownloadStatus.COMPLETE
    val size = Formatter.formatShortFileSize(context, task.receivedBytes)
    val total = (task.totalBytes ?: task.expectedBytes)?.let { Formatter.formatShortFileSize(context, it) }
    val fraction = (task.totalBytes ?: task.expectedBytes)?.takeIf { it > 0 }
        ?.let { (task.receivedBytes.toDouble() / it).toFloat().coerceIn(0f, 1f) }
    val status = when (task.status) {
        DownloadStatus.QUEUED -> "排队中"
        DownloadStatus.WAITING_WIFI -> "等待 Wi-Fi"
        DownloadStatus.DOWNLOADING -> "下载中"
        DownloadStatus.PAUSED -> "已暂停"
        DownloadStatus.FAILED -> "下载失败"
        DownloadStatus.COMPLETE -> task.positionMs.takeIf { it > 0 }?.let { "续播 ${formatClock(it)}" } ?: "可离线播放"
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selectionMode) {
                    Checkbox(
                        checked = selected,
                        enabled = enabled,
                        onCheckedChange = onSelectedChange,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(task.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOf(task.ownerLabel, task.version).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (!selectionMode && completed) {
                    IconButton(enabled = enabled, onClick = onPlay) { Icon(Icons.Filled.PlayArrow, "离线播放") }
                }
                if (!selectionMode) Box {
                    IconButton(enabled = enabled, onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "管理下载") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(if (completed) "删除下载" else "取消任务") },
                            onClick = { menu = false; onDelete() })
                    }
                }
            }
            if (!completed && fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(end = 8.dp, top = 8.dp))
            } else if (task.status == DownloadStatus.DOWNLOADING) {
                LoadingIndicator(Modifier.fillMaxWidth().padding(end = 8.dp, top = 8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(top = 8.dp, end = 4.dp)) {
                    Text("$status · ${if (completed || total == null) size else "$size / $total"}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    task.message?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                        color = if (task.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (!selectionMode) when (task.status) {
                    DownloadStatus.QUEUED, DownloadStatus.WAITING_WIFI, DownloadStatus.DOWNLOADING ->
                        TextButton(enabled = enabled, onClick = onPause) { Text("暂停") }
                    DownloadStatus.PAUSED, DownloadStatus.FAILED ->
                        TextButton(enabled = enabled, onClick = { onResume(task.restartRequired) }) {
                            Text(when {
                                task.restartRequired -> "重新下载"
                                task.status == DownloadStatus.FAILED -> "重试"
                                else -> "继续"
                            })
                        }
                    DownloadStatus.COMPLETE -> Unit
                }
            }
        }
    }
}

@Composable
internal fun StartDownloadDialog(
    downloads: OfflineDownloads,
    accountId: String,
    item: EmbyItem,
    source: MediaSource?,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val existing = downloads.state.collectAsStateWithLifecycle().value.let {
        source?.id?.let { downloads.existing(accountId, item.id, it) }
    }
    val eligibility = item.offlineEligibility(source)
    var available by remember { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val expected = source?.size?.takeIf { it > 0 }
    LaunchedEffect(Unit) {
        try {
            available = downloads.freeBytes()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "无法读取可用空间"
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("下载") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(listOfNotNull(item.episodeLabel, item.name).joinToString(" · "), style = MaterialTheme.typography.titleSmall)
                val version = source?.versionLabel(item.mediaSources.indexOf(source).coerceAtLeast(0))
                Text(listOfNotNull(version, expected?.let { Formatter.formatShortFileSize(context, it) } ?: "文件大小未知")
                    .joinToString(" · "))
                available?.let { Text("可用空间 ${Formatter.formatShortFileSize(context, it)}") }
                val message = error ?: eligibility ?: if (existing == null && expected != null && expected > (available ?: Long.MAX_VALUE))
                    "设备存储空间不足" else null
                message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (existing != null) {
                TextButton(onClick = { onOpen(existing.id) }) { Text("查看任务") }
            } else if (source != null && eligibility == null) {
                TextButton(enabled = !busy && available != null && (expected ?: 0) <= (available ?: 0), onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val task = downloads.enqueue(accountId, item, source)
                            OfflineDownloadService.start(context, downloads)
                            onOpen(task.id)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = (failure as? DownloadProblem)?.message ?: "无法创建下载任务"
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(if (busy) "正在创建…" else "开始下载") }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("关闭") } },
    )
}
