package com.yellowgm.emby.ui.offline

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.data.mediaResolutionLabel
import com.yellowgm.emby.data.preferredVersion
import com.yellowgm.emby.data.video
import com.yellowgm.emby.data.versionLabel
import com.yellowgm.emby.data.offline.DownloadProblem
import com.yellowgm.emby.data.offline.DownloadSpaceEstimate
import com.yellowgm.emby.data.offline.DownloadStatus
import com.yellowgm.emby.data.offline.OfflineDownloadService
import com.yellowgm.emby.data.offline.OfflineDownloads
import com.yellowgm.emby.data.offline.activeDownloadSpaceEstimate
import com.yellowgm.emby.data.offline.estimateDownloadSpace
import com.yellowgm.emby.data.offline.offlineEligibility
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private data class SeasonEpisodeDownloadOption(
    val episode: EmbyItem,
    val sources: List<MediaSource>,
    val sourceId: String?,
    val selected: Boolean,
    val unavailableReason: String? = null,
) {
    val source: MediaSource? get() = sources.firstOrNull { it.id == sourceId }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun SeasonDownloadDialog(
    repository: EmbyRepository,
    downloads: OfflineDownloads,
    accountId: String,
    seriesTitle: String,
    seasonTitle: String,
    episodes: List<EmbyItem>,
    onDismiss: () -> Unit,
    onOpenDownloads: (String?) -> Unit,
) {
    val context = LocalContext.current
    val screenHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
        .takeIf { it > 0.dp } ?: 720.dp
    val playback by repository.playbackPrefs.collectAsStateWithLifecycle()
    val downloadIndex by downloads.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val episodeKey = remember(episodes) { episodes.distinctBy(EmbyItem::id).joinToString("|") { it.id } }
    var options by remember(accountId, episodeKey) { mutableStateOf<List<SeasonEpisodeDownloadOption>>(emptyList()) }
    var loading by remember(accountId, episodeKey) { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var availableBytes by remember { mutableStateOf<Long?>(null) }
    var loadingError by remember(accountId, episodeKey) { mutableStateOf<String?>(null) }
    var resultMessage by remember { mutableStateOf<String?>(null) }
    var resultTaskId by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(accountId, episodeKey, playback.options.versionPreference) {
        loading = true
        loadingError = null
        resultMessage = null
        resultTaskId = null
        actionError = null
        options = emptyList()
        try {
            // long：先恢复本地下载索引，批量清单才能识别重启前已完成或仍在排队的分集。
            downloads.ready.await()
            val owner: StoredAccount = repository.accounts.value.firstOrNull { it.id == accountId }
                ?: error("下载账号已移除")
            val session = owner.toSession()
            val semaphore = Semaphore(4)
            val uniqueEpisodes = episodes.distinctBy(EmbyItem::id)
            val loaded = coroutineScope {
                uniqueEpisodes.map { episode ->
                    async {
                        semaphore.withPermit {
                            try {
                                episode to repository.item(episode.id, session)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                episode to failure
                            }
                        }
                    }
                }.awaitAll()
            }
            options = loaded.map { (episode, response) ->
                val item = response as? EmbyItem
                val sources = item?.mediaSources.orEmpty().filter { item?.offlineEligibility(it) == null }
                val initialSource = sources.preferredVersion(playback.options.versionPreference)
                val reason = when {
                    response is Exception -> "无法读取片源"
                    item?.canDownload == false -> "Emby 未允许下载"
                    sources.isEmpty() -> "没有可下载的原始文件"
                    else -> null
                }
                SeasonEpisodeDownloadOption(
                    episode = item ?: episode,
                    sources = sources,
                    sourceId = initialSource?.id,
                    selected = initialSource != null,
                    unavailableReason = reason,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            loadingError = failure.message?.takeIf(String::isNotBlank) ?: "无法读取本季片源"
        } finally {
            loading = false
        }
        try {
            availableBytes = downloads.freeBytes()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            actionError = "无法读取设备剩余空间"
        }
    }

    fun updateOption(id: String, update: (SeasonEpisodeDownloadOption) -> SeasonEpisodeDownloadOption) {
        options = options.map { option -> if (option.episode.id == id) update(option) else option }
        resultMessage = null
        resultTaskId = null
        actionError = null
    }

    val selectedOptions = options.filter { it.selected && it.source != null }
    val existingTasks = selectedOptions.mapNotNull { option ->
        downloads.existing(accountId, option.episode.id, requireNotNull(option.source?.id))
    }
    val newOptions = selectedOptions.filter { option ->
        downloads.existing(accountId, option.episode.id, requireNotNull(option.source?.id)) == null
    }
    val activeEstimate = activeDownloadSpaceEstimate(downloadIndex.downloads)
    val newEstimate = estimateDownloadSpace(newOptions.map { it.source?.size })
    val totalEstimate: DownloadSpaceEstimate = activeEstimate + newEstimate
    val knownSizeExceedsSpace = availableBytes?.let { totalEstimate.knownBytes > it } == true
    val activeCount = selectedOptions.size - newOptions.size

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
    ) {
        Column(
            Modifier.fillMaxWidth()
                .heightIn(max = (screenHeight * .84f).coerceAtLeast(360.dp))
                .padding(horizontal = 18.dp),
        ) {
            Text("下载本季", style = MaterialTheme.typography.titleLarge)
            Text(
                "$seriesTitle · $seasonTitle · ${episodes.size} 集",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    enabled = !loading && options.any { it.sources.isNotEmpty() },
                    onClick = {
                        val allSelected = options.any { it.sources.isNotEmpty() && !it.selected }
                        options = options.map { option ->
                            if (option.sources.isEmpty()) option else option.copy(selected = allSelected)
                        }
                        resultMessage = null
                        resultTaskId = null
                    },
                ) { Text(if (options.any { it.sources.isNotEmpty() && !it.selected }) "全选可下载集" else "取消全选") }
                Spacer(Modifier.weight(1f))
                Text("已选 ${selectedOptions.size} 集", style = MaterialTheme.typography.labelMedium)
            }

            val available = availableBytes
            val sizeLabel = if (newEstimate.unknownItems > 0) {
                "已知 ${Formatter.formatShortFileSize(context, newEstimate.knownBytes)}，另有 ${newEstimate.unknownItems} 集大小未知"
            } else {
                "预计新增 ${Formatter.formatShortFileSize(context, newEstimate.knownBytes)}"
            }
            Text(sizeLabel, style = MaterialTheme.typography.bodySmall)
            if (available != null) {
                Text(
                    "可用 ${Formatter.formatShortFileSize(context, available)} · 当前队列预留 ${Formatter.formatShortFileSize(context, activeEstimate.knownBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (knownSizeExceedsSpace) {
                Text(
                    "本次与队列中已知文件的预计大小超过可用空间，请减少选择",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (newEstimate.unknownItems > 0 || activeEstimate.unknownItems > 0) {
                Text(
                    "有文件大小未知，下载时仍会逐项检查设备空间",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            actionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            resultMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            Spacer(Modifier.height(6.dp))

            when {
                loading -> Box(
                    Modifier.fillMaxWidth().height(150.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.height(8.dp))
                        Text("正在检查各集版本和文件大小", style = MaterialTheme.typography.bodySmall)
                    }
                }
                loadingError != null -> Text(
                    "无法读取本季资源：$loadingError",
                    Modifier.padding(vertical = 20.dp),
                    color = MaterialTheme.colorScheme.error,
                )
                else -> LazyColumn(
                    Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = screenHeight * .48f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(options, key = { it.episode.id }) { option ->
                        val source = option.source
                        val existing = source?.id?.let { downloads.existing(accountId, option.episode.id, it) }
                        SeasonEpisodeDownloadRow(
                            option = option,
                            existing = existing,
                            onSelected = { checked -> updateOption(option.episode.id) { it.copy(selected = checked) } },
                            onSourceSelected = { sourceId -> updateOption(option.episode.id) { it.copy(sourceId = sourceId) } },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(enabled = !busy, onClick = onDismiss) { Text("关闭") }
                val existingTaskId = existingTasks.firstOrNull()?.id
                val openTaskId = resultTaskId ?: existingTaskId
                if (resultMessage != null) {
                    Button(onClick = { onOpenDownloads(openTaskId) }) { Text("查看下载") }
                } else {
                    val canSubmit = !loading && !busy && available != null && newOptions.isNotEmpty() && !knownSizeExceedsSpace
                    Button(
                        enabled = canSubmit || (!loading && !busy && selectedOptions.isNotEmpty() && newOptions.isEmpty()),
                        onClick = {
                            if (newOptions.isEmpty()) {
                                onOpenDownloads(existingTaskId)
                            } else {
                                busy = true
                                actionError = null
                                scope.launch {
                                    var added = 0
                                    var alreadyPresent = 0
                                    var failed = 0
                                    var firstTaskId: String? = null
                                    var failureHint: String? = null
                                    try {
                                        val currentAvailable = downloads.freeBytes()
                                        availableBytes = currentAvailable
                                        val currentTasks = downloads.state.value.downloads
                                        val currentQueueEstimate = activeDownloadSpaceEstimate(currentTasks)
                                        val selectedFresh = newOptions.filter { option ->
                                            val sourceId = requireNotNull(option.source?.id)
                                            downloads.existing(accountId, option.episode.id, sourceId) == null
                                        }
                                        val currentNewEstimate = estimateDownloadSpace(selectedFresh.map { it.source?.size })
                                        val currentTotal = currentQueueEstimate + currentNewEstimate
                                        if (currentTotal.knownBytes > currentAvailable) {
                                            actionError = "可用空间已变化，请减少选择后重试"
                                            return@launch
                                        }
                                        for (option in selectedFresh) {
                                            val source = option.source ?: continue
                                            val existingNow = downloads.existing(accountId, option.episode.id, source.id.orEmpty())
                                            if (existingNow != null) {
                                                alreadyPresent++
                                                if (firstTaskId == null) firstTaskId = existingNow.id
                                                continue
                                            }
                                            try {
                                                val task = downloads.enqueue(accountId, option.episode, source)
                                                added++
                                                if (firstTaskId == null) firstTaskId = task.id
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (failure: Exception) {
                                                failed++
                                                if (failureHint == null) {
                                                    failureHint = (failure as? DownloadProblem)?.message ?: "部分任务未能加入队列"
                                                }
                                            }
                                        }
                                        if (added > 0) OfflineDownloadService.start(context, downloads)
                                        if (failed > 0) actionError = failureHint
                                        resultMessage = "已加入 $added 集，已有任务 ${activeCount + alreadyPresent} 集，失败 $failed 集"
                                        resultTaskId = firstTaskId
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        actionError = (failure as? DownloadProblem)?.message ?: "无法创建批量下载任务"
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        },
                    ) {
                        Text(if (busy) "正在加入…" else if (newOptions.isEmpty()) "查看已有任务" else "加入下载队列")
                    }
                }
            }
        }
    }
}

@Composable
private fun SeasonEpisodeDownloadRow(
    option: SeasonEpisodeDownloadOption,
    existing: com.yellowgm.emby.data.offline.OfflineDownload?,
    onSelected: (Boolean) -> Unit,
    onSourceSelected: (String) -> Unit,
) {
    var sourceMenuExpanded by remember(option.episode.id, option.sourceId) { mutableStateOf(false) }
    val source = option.source
    val sourceIndex = option.sources.indexOfFirst { it.id == source?.id }.coerceAtLeast(0)
    val sourceLabel = source?.let { seasonSourceLabel(option.episode, it, sourceIndex) }
    val label = when (existing?.status) {
        DownloadStatus.QUEUED -> "排队中"
        DownloadStatus.WAITING_WIFI -> "等待 Wi-Fi"
        DownloadStatus.DOWNLOADING -> "下载中"
        DownloadStatus.PAUSED -> "已暂停"
        DownloadStatus.FAILED -> "下载失败"
        DownloadStatus.COMPLETE -> "已完成"
        null -> option.unavailableReason
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = option.selected,
            enabled = source != null,
            onCheckedChange = onSelected,
            modifier = Modifier.size(44.dp),
        )
        Column(Modifier.weight(1f).padding(start = 2.dp, end = 6.dp)) {
            Text(
                listOfNotNull(option.episode.episodeLabel, option.episode.name.takeIf { it != option.episode.episodeLabel })
                    .joinToString(" · ").ifBlank { option.episode.name },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                label ?: source?.size?.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(LocalContext.current, it) }
                    ?: "文件大小未知",
                style = MaterialTheme.typography.labelSmall,
                color = if (existing?.status == DownloadStatus.FAILED || source == null) {
                    MaterialTheme.colorScheme.error
                } else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (source != null) {
            Box {
                TextButton(
                    enabled = option.sources.size > 1,
                    onClick = { sourceMenuExpanded = true },
                ) {
                    Text(
                        sourceLabel.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    if (option.sources.size > 1) Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = sourceMenuExpanded,
                    onDismissRequest = { sourceMenuExpanded = false },
                ) {
                    option.sources.forEachIndexed { index, candidate ->
                        DropdownMenuItem(
                            text = { Text(seasonSourceLabel(option.episode, candidate, index)) },
                            onClick = {
                                sourceMenuExpanded = false
                                candidate.id?.let(onSourceSelected)
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun seasonSourceLabel(episode: EmbyItem, source: MediaSource, index: Int): String {
    val sourceName = source.name?.takeIf(String::isNotBlank)
    val episodeIdentity = listOfNotNull(episode.name, episode.episodeLabel, episode.seriesName)
        .filter(String::isNotBlank)
    val nameDescribesEpisode = sourceName != null && episodeIdentity.any { identity ->
        sourceName.contains(identity, ignoreCase = true)
    }
    if (sourceName != null && !nameDescribesEpisode) return sourceName

    val video = source.video
    val technicalLabel = listOfNotNull(
        mediaResolutionLabel(video?.width, video?.height),
        video?.codec?.uppercase(),
        source.container?.uppercase(),
    ).joinToString(" · ")
    // long：Emby 有时把剧集标题填入 MediaSource.Name，改用片源规格区分同集多版本。
    return technicalLabel.ifBlank { source.versionLabel(index) }
}
