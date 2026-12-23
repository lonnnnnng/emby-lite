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
import com.yellowgm.emby.data.ITEM_PAGE_SIZE
import com.yellowgm.emby.data.mergeItemPage
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.data.iconImageUrl
import com.yellowgm.emby.ui.browse.LibraryShortcut
import com.yellowgm.emby.ui.common.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

private val tabs = linkedMapOf(Feed.RESUME to "继续观看", Feed.FAVORITES to "收藏", Feed.LIBRARIES to "媒体库")
internal data class SectionKey(val accountId: String, val feed: Feed)
private data class Section(
    val items: List<EmbyItem> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val nextOffset: Int = 0,
    val totalRecordCount: Int = 0,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    val loadMoreError: String? = null,
)

// long：同一分段可能同时被首载、重试和下拉刷新触发，只允许最后发起的请求提交结果。
internal class SectionRequestVersions {
    private var nextId = 0L
    private val owners = mutableMapOf<SectionKey, Long>()

    fun begin(key: SectionKey): Long = (++nextId).also { owners[key] = it }
    fun isCurrent(key: SectionKey, requestId: Long): Boolean = owners[key] == requestId
}
internal data class AggregateServerGroup(
    val key: String,
    val name: String,
    val accounts: List<StoredAccount>,
)
private data class LibraryEntry(val account: StoredAccount, val item: EmbyItem)
private data class ServerFilterOption(val key: String, val name: String, val subtitle: String?, val iconUrl: String?)

// long：已有分段只在用户显式重试时重新请求，取消中的加载态则由请求自身清理后再次加载。
internal fun shouldFetchAggregateSection(hasSection: Boolean, retryVersion: Int): Boolean =
    !hasSection || retryVersion > 0

// long：接口尚未返回时不显示加载或空态，避免聚合页首次打开时出现额外 loading 或误报无内容。
internal fun isAggregateSectionSettled(hasSection: Boolean, loading: Boolean): Boolean = hasSection && !loading

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun AggregateScreen(
    repository: EmbyRepository,
    onOpenSearch: () -> Unit,
    onOpenItem: (EmbyItem) -> Unit,
    onOpenLibrary: (EmbyItem) -> Unit,
) {
    val savedAccounts by repository.accounts.collectAsStateWithLifecycle()
    val aggregateCacheRevision by repository.aggregateFeedRevision.collectAsStateWithLifecycle()
    val mediaPreferences by repository.mediaPreferences.collectAsStateWithLifecycle()
    // long：隐藏只影响聚合内容，账号仍可从服务器页单独打开。
    val accounts = savedAccounts.filterNot(StoredAccount::hiddenFromAggregate)
    val serverGroups = remember(accounts) { aggregateServerGroups(accounts) }
    var selected by rememberSaveable { mutableStateOf(Feed.RESUME) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    val visible = if (selected == Feed.LIBRARIES) {
        accounts.filter { filter == null || it.aggregateServerKey() == filter }
    } else {
        accounts.filter { filter == null || it.id == filter }
    }
    LaunchedEffect(accounts, selected) {
        val validFilters = if (selected == Feed.LIBRARIES) {
            aggregateServerGroups(accounts).map(AggregateServerGroup::key).toSet()
        } else {
            accounts.map(StoredAccount::id).toSet()
        }
        if (filter != null && filter !in validFilters) filter = null
    }
    // long：仓库缓存清理后同步丢弃 Compose 持有的旧分段，避免返回页面仍复用过期卡片。
    val sections = remember(accounts, aggregateCacheRevision) {
        mutableStateMapOf<SectionKey, Section>().apply {
            accounts.forEach { account ->
                listOf(Feed.RESUME, Feed.FAVORITES, Feed.LIBRARIES, Feed.RECENT).forEach { feed ->
                    repository.cachedFeedItems(account.id, feed)?.let { cached ->
                        // long：旧收藏快照只保存首屏，满页时仍允许用户向服务器请求下一段。
                        put(
                            SectionKey(account.id, feed),
                            Section(
                                items = cached,
                                nextOffset = cached.size,
                                hasMore = feed == Feed.FAVORITES && cached.size >= ITEM_PAGE_SIZE,
                            ),
                        )
                    }
                }
            }
        }
    }
    // long：重试必须改变 LaunchedEffect 的键，移除失败占位本身不会触发同一 effect 再次执行。
    val retryVersions = remember(accounts) { mutableStateMapOf<SectionKey, Int>() }
    val requestVersions = remember(accounts) { SectionRequestVersions() }
    val scope = rememberCoroutineScope()
    fun retrySection(section: SectionKey) {
        retryVersions[section] = (retryVersions[section] ?: 0) + 1
        sections.remove(section)
    }
    fun loadMoreFavorites(section: SectionKey) {
        val current = sections[section] ?: return
        if (section.feed != Feed.FAVORITES || !current.hasMore || current.loadingMore) return
        val offset = current.nextOffset
        val requestId = requestVersions.begin(section)
        sections[section] = current.copy(loadingMore = true, loadMoreError = null)
        scope.launch {
            try {
                val response = repository.aggregateFavoritesPage(section.accountId, offset, ITEM_PAGE_SIZE)
                val latest = sections[section] ?: return@launch
                if (requestVersions.isCurrent(section, requestId) && latest.nextOffset == offset) {
                    val page = mergeItemPage(
                        latest.items, offset, latest.totalRecordCount, response, ITEM_PAGE_SIZE,
                    )
                    sections[section] = latest.copy(
                        items = page.items,
                        nextOffset = page.nextOffset,
                        totalRecordCount = page.totalRecordCount,
                        hasMore = page.hasMore,
                        loadingMore = false,
                        loadMoreError = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val latest = sections[section]
                if (requestVersions.isCurrent(section, requestId) && latest?.nextOffset == offset) {
                    sections[section] = latest.copy(
                        loadingMore = false,
                        loadMoreError = failure.userMessage(),
                    )
                }
            } finally {
                val latest = sections[section]
                if (requestVersions.isCurrent(section, requestId) && latest?.nextOffset == offset && latest.loadingMore) {
                    sections[section] = latest.copy(loadingMore = false)
                }
            }
        }
    }
    var refreshing by remember { mutableStateOf(false) }
    val busy by repository.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resumeState = rememberLazyGridState()
    val favoriteState = rememberLazyGridState()
    val libraryState = rememberLazyGridState()
    val scroll = when (selected) {
        Feed.RESUME -> resumeState
        Feed.FAVORITES -> favoriteState
        else -> libraryState
    }

    // long：进入聚合视界时并发预热三个可见标签，切换标签直接复用快照，不再重新等待服务器。
    val feeds = listOf(selected)
    val preloadFeeds = listOf(Feed.RESUME, Feed.FAVORITES, Feed.LIBRARIES)
    visible.forEach { account ->
        preloadFeeds.forEach { feed ->
            val request = SectionKey(account.id, feed)
            key(request) {
                val retryVersion = retryVersions[request] ?: 0
                LaunchedEffect(account.id, request, retryVersion, aggregateCacheRevision) {
                    // 已有成功或失败结果时保持页面状态，手动重试通过 retryVersion 明确触发新请求。
                    if (!shouldFetchAggregateSection(request in sections, retryVersion)) return@LaunchedEffect
                    val requestId = requestVersions.begin(request)
                    sections[request] = Section(loading = true)
                    try {
                        val updated = try {
                            val response = repository.feedPage(
                                    account.id,
                                    feed,
                                    forceRefresh = retryVersion > 0,
                                    onCachedResult = { cached ->
                                        // long：磁盘快照先填充当前分段，服务器响应回来后再替换为最新结果。
                                        if (requestVersions.isCurrent(request, requestId)) {
                                            val cachedPage = mergeItemPage(
                                                emptyList(), 0, 0, cached, ITEM_PAGE_SIZE,
                                            )
                                            sections[request] = Section(
                                                items = cachedPage.items,
                                                loading = true,
                                                nextOffset = cachedPage.nextOffset,
                                                totalRecordCount = cachedPage.totalRecordCount,
                                                hasMore = feed == Feed.FAVORITES && cachedPage.hasMore,
                                            )
                                        }
                                    },
                                )
                            val page = mergeItemPage(emptyList(), 0, 0, response, ITEM_PAGE_SIZE)
                            Section(
                                items = page.items,
                                nextOffset = page.nextOffset,
                                totalRecordCount = page.totalRecordCount,
                                hasMore = feed == Feed.FAVORITES && page.hasMore,
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // long：缓存已经展示时，后台接口失败只标记错误，不能把可用的旧卡片一起清掉。
                            sections[request]?.copy(loading = false, failed = true, loadingMore = false)
                                ?: Section(failed = true)
                        }
                        if (requestVersions.isCurrent(request, requestId)) sections[request] = updated
                    } catch (cancelled: CancellationException) {
                        // long：切换分区导致请求取消时，只清理仍由该请求持有的加载占位。
                        if (requestVersions.isCurrent(request, requestId) && sections[request]?.loading == true) {
                            sections.remove(request)
                        }
                        throw cancelled
                    } finally {
                        // 清掉一次性重试版本。新结果已写入，后续重组不会再次请求。
                        if ((retryVersions[request] ?: 0) == retryVersion && retryVersion != 0) {
                            retryVersions.remove(request)
                        }
                    }
                }
            }
        }
    }

    fun refreshVisibleFeeds() {
        if (refreshing || visible.isEmpty()) return
        val feedRequests = visible.flatMap { account -> feeds.map { account to it } }
        val requestIds = feedRequests.associate { (account, feed) ->
            SectionKey(account.id, feed) to requestVersions.begin(SectionKey(account.id, feed))
        }
        refreshing = true
        scope.launch {
            feedRequests.forEach { (account, feed) ->
                val key = SectionKey(account.id, feed)
                sections[key] = sections[key]?.copy(loading = true, failed = false) ?: Section(loading = true)
            }
            try {
                val results = coroutineScope {
                    feedRequests.map { (account, feed) ->
                        async {
                            val key = SectionKey(account.id, feed)
                            val updated = try {
                                val response = repository.feedPage(account.id, feed, forceRefresh = true)
                                val page = mergeItemPage(emptyList(), 0, 0, response, ITEM_PAGE_SIZE)
                                Section(
                                    items = page.items,
                                    nextOffset = page.nextOffset,
                                    totalRecordCount = page.totalRecordCount,
                                    hasMore = feed == Feed.FAVORITES && page.hasMore,
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                sections[key]?.copy(loading = false, failed = true, loadingMore = false)
                                    ?: Section(failed = true)
                            }
                            Triple(key, requestIds.getValue(key), updated)
                        }
                    }.awaitAll()
                }
                results.forEach { (key, requestId, section) ->
                    if (requestVersions.isCurrent(key, requestId)) sections[key] = section
                }
                if (results.any { it.third.failed }) {
                    snackbar.showSnackbar("部分内容刷新失败，已保留已加载内容")
                }
            } catch (cancelled: CancellationException) {
                requestIds.forEach { (key, requestId) ->
                    if (requestVersions.isCurrent(key, requestId) && sections[key]?.loading == true) sections.remove(key)
                }
                throw cancelled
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
                    val options = if (selected == Feed.LIBRARIES) {
                        serverGroups.map { group ->
                            ServerFilterOption(
                                key = group.key,
                                name = group.name,
                                subtitle = group.accounts.size.takeIf { it > 1 }?.let { "$it 个账号" },
                                iconUrl = group.accounts.firstOrNull()?.iconImageUrl(),
                            )
                        }
                    } else {
                        accounts.map { account ->
                            ServerFilterOption(account.id, account.feedName(accounts), null, account.iconImageUrl())
                        }
                    }
                    ServerFilter(options, filter, onFilter = {
                        filter = it
                        scope.launch { scroll.scrollToItem(0) }
                    }, onRefresh = ::refreshVisibleFeeds)
                }
                FeedTabs(selected) {
                    selected = it
                    filter = null
                    scope.launch { scroll.scrollToItem(0) }
                }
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
                if (selected == Feed.LIBRARIES) {
                    serverGroups.filter { group -> group.accounts.any { it in visible } }.forEach { group ->
                        val entries = group.accounts.flatMap { account ->
                            sections[SectionKey(account.id, Feed.LIBRARIES)]?.items.orEmpty()
                                .map { item -> LibraryEntry(account, item) }
                        }.distinctBy { it.item.id }
                        val states = group.accounts.map { sections[SectionKey(it.id, Feed.LIBRARIES)] }
                        val loading = states.any { it == null || it.loading }
                        val failed = states.any { it?.failed == true }
                        item(key = "heading:libraries:${group.key}", span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 38.dp)
                                    .clickable(enabled = serverGroups.size > 1) {
                                        filter = if (filter == group.key) null else group.key
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(group.name, style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (serverGroups.size > 1) {
                                    if (filter == group.key) Icon(Icons.Filled.Close, "显示全部服务器", Modifier.size(16.dp))
                                    else HillsChevron()
                                }
                            }
                        }
                        if (entries.isEmpty() && !loading) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                when {
                                    failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("加载失败", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        TextButton(onClick = {
                                            group.accounts.forEach { retrySection(SectionKey(it.id, Feed.LIBRARIES)) }
                                        }) { Text("重试") }
                                    }
                                    else -> Text(
                                        "暂无媒体库", style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else {
                            items(entries, key = { "libraries:${group.key}:${it.item.id}" }) { entry ->
                                val account = entry.account
                                val item = entry.item
                                val open: () -> Unit = {
                                    if (!busy) scope.launch {
                                        if (repository.activateForOpen(account.id)) onOpenLibrary(item)
                                        else snackbar.showSnackbar("无法连接到 ${group.name}")
                                    }
                                }
                                LibraryShortcut(item, repository, accountId = account.id, onClick = open)
                            }
                        }
                    }
                } else {
                    visible.forEach { account ->
                        val name = account.feedName(accounts)
                        val feed = selected
                        val id = SectionKey(account.id, feed)
                        val section = sections[id]
                        val entries = section?.items.orEmpty()
                        item(key = "heading:${feed.name}:${account.id}", span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 38.dp)
                                    .clickable(enabled = accounts.size > 1) {
                                        filter = if (filter == account.id) null else account.id
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(name, style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (accounts.size > 1) {
                                    if (filter == account.id) Icon(Icons.Filled.Close, "显示全部服务器", Modifier.size(16.dp))
                                    else HillsChevron()
                                }
                            }
                        }
                        if (entries.isEmpty() && isAggregateSectionSettled(
                                hasSection = section != null,
                                loading = section?.loading == true,
                            )
                        ) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                when {
                                    section?.failed == true -> Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("加载失败", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        TextButton(onClick = { retrySection(id) }) { Text("重试") }
                                    }
                                    else -> Text(
                                        if (feed == Feed.RESUME) "还没有看到一半的影片" else "还没有收藏的影片",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        items(entries, key = { "${feed.name}:${account.id}:${it.id}" }) { item ->
                            // long：每条续播和收藏都保留来源账号，切换失败时不能误开其他账号下的相同 ID。
                            val open: () -> Unit = {
                                if (!busy) scope.launch {
                                    if (repository.activateForOpen(account.id)) onOpenItem(item)
                                    else snackbar.showSnackbar("无法连接到 $name")
                                }
                            }
                            when (feed) {
                                Feed.RESUME -> WatchCard(item, repository.previewImageUrl(item, accountId = account.id), open)
                                else -> PosterCard(
                                    item,
                                    repository.posterUrl(item, accountId = account.id),
                                    open,
                                    catalog = true,
                                    showRating = mediaPreferences.showPosterRating,
                                )
                            }
                        }
                        if (feed == Feed.FAVORITES && section != null &&
                            (section.hasMore || section.loadingMore || section.loadMoreError != null)
                        ) {
                            item(key = "${feed.name}:${account.id}:more", span = { GridItemSpan(maxLineSpan) }) {
                                when {
                                    section.loadingMore -> Box(
                                        Modifier.fillMaxWidth().height(48.dp),
                                        contentAlignment = Alignment.Center,
                                    ) { LoadingIndicator() }
                                    section.loadMoreError != null -> Row(
                                        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            section.loadMoreError,
                                            Modifier.weight(1f),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        TextButton(onClick = { loadMoreFavorites(id) }) { Text("重试") }
                                    }
                                    else -> TextButton(
                                        onClick = { loadMoreFavorites(id) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            if (section.totalRecordCount > 0) {
                                                "加载更多 · ${section.items.size}/${section.totalRecordCount}"
                                            } else {
                                                "加载更多"
                                            },
                                        )
                                    }
                                }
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

// long：Emby Server ID 跨局域网和公网线路保持一致，优先用于归并同一服务器的多个账号。
internal fun StoredAccount.aggregateServerKey(): String =
    serverId?.takeIf(String::isNotBlank)?.let { "id:$it" }
        ?: "url:${serverUrl.trim().trimEnd('/').lowercase(Locale.ROOT)}"

internal fun aggregateServerGroups(accounts: List<StoredAccount>): List<AggregateServerGroup> {
    val groups = accounts.groupBy(StoredAccount::aggregateServerKey).map { (key, members) ->
        val first = members.first()
        AggregateServerGroup(
            key = key,
            name = first.serverName?.takeIf(String::isNotBlank) ?: first.serverUrl,
            accounts = members,
        )
    }
    val nameCounts = groups.groupingBy { it.name }.eachCount()
    return groups.map { group ->
        if ((nameCounts[group.name] ?: 0) <= 1) group
        else group.copy(name = "${group.name} · ${group.accounts.first().serverUrl}")
    }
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
    options: List<ServerFilterOption>, filter: String?, onFilter: (String?) -> Unit, onRefresh: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            val color = LocalContentColor.current
            Canvas(
                Modifier.size(20.dp).semantics {
                    contentDescription = filter?.let { id ->
                        val selected = options.firstOrNull { it.key == id }?.name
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
            if (options.size > 1) {
                DropdownMenuItem(
                    text = { Text("全部服务器") },
                    trailingIcon = { if (filter == null) Icon(Icons.Filled.Check, "已选") },
                    onClick = { expanded = false; onFilter(null) },
                )
                options.forEach { option ->
                    DropdownMenuItem(
                        leadingIcon = { ServerFilterIcon(option.iconUrl) },
                        text = {
                            Column {
                                Text(option.name)
                                option.subtitle?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        },
                        trailingIcon = { if (option.key == filter) Icon(Icons.Filled.Check, "已选") },
                        onClick = { expanded = false; onFilter(option.key) },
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

@Composable
private fun ServerFilterIcon(iconUrl: String?) {
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (iconUrl.isNullOrBlank()) Icon(Icons.Filled.PlayArrow, null, Modifier.size(17.dp))
        else LoadingArtwork(iconUrl, null, Modifier.fillMaxSize(), fallback = {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(17.dp))
        })
    }
}
