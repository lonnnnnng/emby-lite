package com.yellowgm.emby.ui.aggregate

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.EmbyRepository.Feed
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.ui.browse.LibraryShortcut
import com.yellowgm.emby.ui.common.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private val tabs = linkedMapOf(Feed.RESUME to "继续观看", Feed.FAVORITES to "收藏", Feed.LIBRARIES to "媒体库")
private data class SectionKey(val accountId: String, val feed: Feed)
private data class Section(
    val items: List<EmbyItem> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun AggregateScreen(
    repository: EmbyRepository,
    onOpenSearch: () -> Unit,
    onOpenItem: (EmbyItem) -> Unit,
    onOpenLibrary: (EmbyItem) -> Unit,
) {
    val savedAccounts by repository.accounts.collectAsStateWithLifecycle()
    // long：隐藏只影响聚合内容，账号仍可从服务器页单独打开。
    val accounts = savedAccounts.filterNot(StoredAccount::hiddenFromAggregate)
    var selected by rememberSaveable { mutableStateOf(Feed.RESUME) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val visible = accounts.filter { it.id == filter }.ifEmpty { accounts }
    val sections = remember(accounts) {
        mutableStateMapOf<SectionKey, Section>().apply {
            accounts.forEach { account ->
                listOf(Feed.RESUME, Feed.FAVORITES, Feed.LIBRARIES, Feed.RECENT).forEach { feed ->
                    repository.cachedFeedItems(account.id, feed)?.let { cached ->
                        put(SectionKey(account.id, feed), Section(items = cached))
                    }
                }
            }
        }
    }
    var refreshing by remember { mutableStateOf(false) }
    val busy by repository.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resumeState = rememberLazyGridState()
    val favoriteState = rememberLazyGridState()
    val libraryState = rememberLazyGridState()
    val scroll = when (selected) {
        Feed.RESUME -> resumeState
        Feed.FAVORITES -> favoriteState
        else -> libraryState
    }

    // long：只加载已经打开过的分段。最近添加跟在各自媒体库后面，单个服务不可用时仍能浏览其他来源。
    val feeds = if (selected == Feed.LIBRARIES) listOf(selected, Feed.RECENT) else listOf(selected)
    visible.forEach { account ->
        feeds.forEach { feed ->
            val request = SectionKey(account.id, feed)
            key(request) {
                LaunchedEffect(account, request) {
                    if (request in sections) return@LaunchedEffect
                    sections[request] = Section(loading = true)
                    sections[request] = try {
                        Section(items = repository.feedItems(account.id, feed))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        Section(failed = true)
                    }
                }
            }
        }
    }

    fun refreshVisibleFeeds() {
        if (refreshing || visible.isEmpty()) return
        val requests = visible.flatMap { account -> feeds.map { account to it } }
        refreshing = true
        scope.launch {
            requests.forEach { (account, feed) ->
                val key = SectionKey(account.id, feed)
                sections[key] = sections[key]?.copy(loading = true, failed = false) ?: Section(loading = true)
            }
            try {
                val results = coroutineScope {
                    requests.map { (account, feed) ->
                        async {
                            val key = SectionKey(account.id, feed)
                            val updated = try {
                                Section(items = repository.feedItems(account.id, feed, forceRefresh = true))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                Section(items = sections[key]?.items.orEmpty(), failed = true)
                            }
                            key to updated
                        }
                    }.awaitAll()
                }
                results.forEach { (key, section) -> sections[key] = section }
                if (results.any { it.second.failed }) {
                    snackbar.showSnackbar("部分内容刷新失败，已保留已加载内容")
                }
            } finally {
                refreshing = false
            }
        }
    }
    BackHandler(enabled = filter != null) { filter = null }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = 80.dp)) },
        topBar = {
            Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
                HillsTopBar("聚合视界") {
                    IconButton(onClick = onOpenSearch) { Icon(Icons.Filled.Search, "搜索") }
                    ServerFilter(accounts, filter, onFilter = {
                        filter = it
                        scope.launch { scroll.scrollToItem(0) }
                    }, onRefresh = ::refreshVisibleFeeds)
                }
                FeedTabs(selected) { selected = it }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = ::refreshVisibleFeeds,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(if (selected == Feed.FAVORITES) 112.dp else 148.dp),
                // long：外层 safeDrawing 已包含输入法高度，网格若再留一次边距会截断搜索结果。
                state = scroll, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (visible.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { EmptyState("暂时没有已连接的服务器") }
                }
                visible.forEach { account ->
                    val name = account.feedName(accounts)
                    feeds.forEach { feed ->
                        val id = SectionKey(account.id, feed)
                        val section = sections[id]
                        val entries = section?.items.orEmpty()
                        val recent = feed == Feed.RECENT
                        item(key = "heading:${feed.name}:${account.id}", span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 38.dp)
                                    .clickable(enabled = !recent && accounts.size > 1) {
                                        filter = if (filter == account.id) null else account.id
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(if (recent) "最近添加" else name, style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (!recent && accounts.size > 1) {
                                    if (filter == account.id) Icon(Icons.Filled.Close, "显示全部服务器", Modifier.size(16.dp))
                                    else HillsChevron()
                                }
                            }
                        }
                        if (entries.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                when {
                                    section == null || section.loading -> LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                                    section.failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("加载失败", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        TextButton(onClick = { sections.remove(id) }) { Text("重试") }
                                    }
                                    else -> Text(
                                        when {
                                            feed == Feed.RESUME -> "还没有看到一半的影片"
                                            feed == Feed.FAVORITES -> "还没有收藏的影片"
                                            recent -> "暂无最近添加的影片"
                                            else -> "暂无媒体库"
                                        },
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        items(entries, key = { "${feed.name}:${account.id}:${it.id}" }) { item ->
                            // long：媒体库和分集 ID 只在来源账号内有效。切换失败时保留当前网格，不能误开同 ID 的作品。
                            val open: () -> Unit = {
                                if (!busy) scope.launch {
                                    if (repository.activateForOpen(account.id)) {
                                        if (feed == Feed.LIBRARIES) onOpenLibrary(item) else onOpenItem(item)
                                    } else snackbar.showSnackbar("无法连接到 $name")
                                }
                            }
                            when (feed) {
                                Feed.RESUME -> WatchCard(item, repository.previewImageUrl(item, accountId = account.id), open)
                                Feed.LIBRARIES -> LibraryShortcut(item, repository, accountId = account.id, onClick = open)
                                else -> PosterCard(item, repository.posterUrl(item, accountId = account.id), open, catalog = true)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun StoredAccount.feedName(accounts: List<StoredAccount>): String {
    val name = serverName?.takeIf { it.isNotBlank() } ?: serverUrl
    // long：同一服务器的多个账号必须能在聚合列表和筛选菜单中区分。
    return if (accounts.count { (it.serverName?.takeIf(String::isNotBlank) ?: it.serverUrl) == name } > 1)
        "$name · $displayName" else name
}

@Composable
private fun FeedTabs(selected: Feed, onSelect: (Feed) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(CircleShape).background(colors.surface).padding(3.dp).selectableGroup(),
    ) {
        tabs.forEach { (feed, title) ->
            val active = selected == feed
            Box(
                Modifier.clip(CircleShape).background(if (active) colors.secondaryContainer else Color.Transparent)
                    .selectable(active, role = Role.Tab) { onSelect(feed) }
                    .widthIn(min = 78.dp).heightIn(min = 32.dp).padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(title, color = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ServerFilter(
    accounts: List<StoredAccount>, filter: String?, onFilter: (String?) -> Unit, onRefresh: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            val color = LocalContentColor.current
            Canvas(
                Modifier.size(20.dp).semantics {
                    contentDescription = filter?.let { id ->
                        val selected = accounts.firstOrNull { it.id == id }?.feedName(accounts)
                        "筛选服务器：${selected ?: "全部服务器"}"
                    } ?: "筛选服务器与刷新"
                },
            ) {
                repeat(3) { row ->
                    val y = size.height * (.18f + .32f * row)
                    drawLine(color, Offset(1.dp.toPx(), y), Offset(size.width - 1.dp.toPx(), y), 1.4.dp.toPx(), StrokeCap.Round)
                    drawCircle(color, 2.3.dp.toPx(), Offset(size.width * (if (row == 1) .30f else .7f), y))
                }
            }
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            if (accounts.size > 1) {
                (listOf<StoredAccount?>(null) + accounts).forEach { account ->
                    DropdownMenuItem(
                        text = { Text(account?.feedName(accounts) ?: "全部服务器") },
                        trailingIcon = { if (account?.id == filter) Icon(Icons.Filled.Check, "已选") },
                        onClick = { expanded = false; onFilter(account?.id) },
                    )
                }
                HillsDivider()
            }
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Filled.Refresh, null) },
                text = { Text("刷新") }, onClick = { expanded = false; onRefresh() },
            )
        }
    }
}
