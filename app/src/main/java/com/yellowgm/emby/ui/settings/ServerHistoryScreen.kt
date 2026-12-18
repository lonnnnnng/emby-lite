package com.yellowgm.emby.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.ui.common.EmptyState
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.HillsTopBar
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.MediaCover
import com.yellowgm.emby.ui.common.userMessage
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServerHistoryScreen(
    repository: EmbyRepository,
    accountId: String,
    onBack: () -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
) {
    var entries by remember(accountId) { mutableStateOf<List<EmbyItem>>(emptyList()) }
    var pageOffset by remember(accountId) { mutableIntStateOf(0) }
    var nextOffset by remember(accountId) { mutableIntStateOf(0) }
    var reload by remember(accountId) { mutableIntStateOf(0) }
    var hasMore by remember(accountId) { mutableStateOf(false) }
    var loading by remember(accountId) { mutableStateOf(true) }
    var refreshing by remember(accountId) { mutableStateOf(false) }
    var loadingMore by remember(accountId) { mutableStateOf(false) }
    var openingItemId by remember(accountId) { mutableStateOf<String?>(null) }
    var error by remember(accountId) { mutableStateOf<String?>(null) }
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val formatter = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm") }

    LaunchedEffect(accountId, pageOffset, reload) {
        val firstPage = pageOffset == 0
        loading = firstPage && entries.isEmpty()
        refreshing = firstPage && entries.isNotEmpty()
        loadingMore = !firstPage
        error = null
        try {
            val result = repository.serverWatchHistory(accountId, pageOffset)
            val validItems = result.items.filter { it.id.isNotBlank() }.distinctBy(EmbyItem::id)
            val added = validItems.filter { item -> entries.none { it.id == item.id } }
            // long：刷新首屏时替换旧快照，翻页时按条目 ID 合并，避免重复记录造成分页卡住。
            entries = if (firstPage) validItems else entries + added
            nextOffset = pageOffset + result.items.size
            hasMore = added.isNotEmpty() && nextOffset < result.totalRecordCount
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.userMessage()
        } finally {
            loading = false
            refreshing = false
            loadingMore = false
        }
    }

    fun refresh() {
        pageOffset = 0
        reload++
    }

    Scaffold(
        topBar = {
            HillsTopBar("观看记录", onBack) {
                IconButton(onClick = ::refresh, enabled = !refreshing) {
                    Icon(Icons.Filled.Refresh, "刷新观看记录")
                }
            }
        },
        snackbarHost = { SnackbarHost(messages) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = ::refresh,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            when {
                loading && entries.isEmpty() -> LoadingState(Modifier.fillMaxSize(), "正在读取观看记录…")
                error != null && entries.isEmpty() -> ErrorState(
                    error.orEmpty(), onRetry = ::refresh, modifier = Modifier.fillMaxSize(),
                )
                entries.isEmpty() -> EmptyState("还没有观看记录", Modifier.fillMaxSize())
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (error != null) {
                        item(key = "history-error") {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(error.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { reload++ }) { Text("重试") }
                            }
                        }
                    }
                    items(entries, key = EmbyItem::id) { entry ->
                        val playedAt = entry.userData?.lastPlayedDate?.let { stored ->
                            runCatching {
                                OffsetDateTime.parse(stored).atZoneSameInstant(ZoneId.systemDefault()).format(formatter)
                            }.getOrNull()
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .clickable(
                                    enabled = openingItemId == null,
                                    role = Role.Button,
                                    onClickLabel = "打开媒体详情",
                                ) {
                                    scope.launch {
                                        openingItemId = entry.id
                                        try {
                                            if (repository.activateForOpen(accountId)) onOpenDetail(entry)
                                            else messages.showSnackbar("无法打开此账号的媒体，请检查连接或重新登录")
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (failure: Exception) {
                                            messages.showSnackbar(failure.userMessage())
                                        } finally {
                                            openingItemId = null
                                        }
                                    }
                                }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MediaCover(
                                entry,
                                repository.posterUrl(entry, maxHeight = 240, accountId = accountId),
                                Modifier.size(width = 72.dp, height = 104.dp).clip(RoundedCornerShape(8.dp)),
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                                Text(
                                    entry.seriesName ?: entry.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (entry.seriesName != null) {
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        listOfNotNull(entry.episodeLabel, entry.name).joinToString(" · "),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (playedAt != null) {
                                    Spacer(Modifier.height(10.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Filled.DateRange,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            playedAt,
                                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item(key = "history-page") {
                        when {
                            loadingMore -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            hasMore -> TextButton(
                                onClick = { pageOffset = nextOffset },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("加载更多") }
                        }
                    }
                }
            }
        }
    }
}
