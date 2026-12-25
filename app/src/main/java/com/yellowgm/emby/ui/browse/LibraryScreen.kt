package com.yellowgm.emby.ui.browse

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.yellowgm.emby.ui.common.LoadingIndicator
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.libraryItemTypes
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.LibraryFacet
import com.yellowgm.emby.data.LibraryFacets
import com.yellowgm.emby.data.LibraryViewPreference
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.PosterCard
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class LibraryLevel(
    val id: String,
    val title: String,
    val includeItemTypes: String? = null,
    val sortBy: String? = "SortName",
    val sortOrder: String = "Ascending",
    val recursive: Boolean = false,
    val filters: String? = null,
    val favoriteOnly: Boolean = false,
    val facets: LibraryFacets = LibraryFacets(),
) {
    val hasFilters: Boolean get() = filters != null || favoriteOnly || facets.count > 0
    val requestFilters: String? get() = listOfNotNull(filters, "IsFavorite".takeIf { favoriteOnly })
        .joinToString(",").takeIf { it.isNotEmpty() }
}

class LibraryViewModel(
    private val repository: EmbyRepository,
    private val root: LibraryLevel,
) : ViewModel() {
    private val accountId = repository.currentAccountId()
    private var restoring = true

    data class UiState(
        val level: LibraryLevel,
        val loading: Boolean = true,
        val refreshing: Boolean = false,
        val loadingMore: Boolean = false,
        val error: String? = null,
        val refreshError: String? = null,
        val loadMoreError: String? = null,
        val items: List<EmbyItem> = emptyList(),
        val total: Int = 0,
        val canLoadMore: Boolean = false,
        val pageCursor: Int = 0,
        val canGoUp: Boolean = false,
    )

    private val stack = ArrayDeque<LibraryLevel>().apply { addLast(root) }
    private var startIndex = 0

    private val _state = androidx.compose.runtime.mutableStateOf(UiState(level = root))
    val state: androidx.compose.runtime.State<UiState> get() = _state

    private var job: Job? = null
    private var requestId = 0L

    // long：每层目录按排序和筛选独立缓存，返回上一级时恢复原列表。
    private class CachedLevel(
        val items: List<EmbyItem>,
        val total: Int,
        val startIndex: Int,
        val canLoadMore: Boolean,
        val at: Long = System.currentTimeMillis(),
    )

    private val levelCache = mutableMapOf<LibraryLevel, CachedLevel>()

    private companion object {
        /** How long a level's payload is considered fresh. */
        const val CACHE_TTL_MS = 60_000L
    }

    init {
        viewModelScope.launch {
            // long：先恢复筛选和排序再请求，避免进库时先闪现默认结果，随后又拉取记忆中的列表。
            val saved = try {
                accountId?.let { repository.libraryView(it, root.id) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: java.io.IOException) {
                null
            }
            if (saved != null) {
                stack.removeLast()
                // long：旧版把收藏存成单选状态，读取时迁移为独立条件。
                val restored = root.copy(
                    sortBy = saved.sortBy,
                    sortOrder = saved.sortOrder,
                    favoriteOnly = saved.favoriteOnly || saved.filter == "IsFavorite",
                    facets = saved.facets,
                )
                stack.addLast(rootWithFilter(restored, saved.filter?.takeUnless { it == "IsFavorite" }, saved.folders))
            }
            restoring = false
            load(reset = true)
        }
    }

    fun load(reset: Boolean, forceRefresh: Boolean = false) {
        if (restoring) return
        val level = stack.last()
        if (!reset && (_state.value.refreshing || _state.value.loadingMore || !_state.value.canLoadMore)) return
        val currentRequestId = ++requestId
        job?.cancel()
        // long：同一目录下拉刷新时保留已显示页面，筛选/排序换层则不让旧条件内容闪现。
        val keepVisibleItems = reset && forceRefresh &&
            _state.value.level == level && _state.value.items.isNotEmpty()
        if (reset) {
            val cached = levelCache[level]?.takeIf {
                !forceRefresh && repository.mediaPreferences.value.dataCacheEnabled
            }
            if (cached != null) {
                startIndex = cached.startIndex
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    loadingMore = false,
                    error = null,
                    refreshError = null,
                    loadMoreError = null,
                    level = level,
                    canGoUp = stack.size > 1,
                    items = cached.items,
                    total = cached.total,
                    canLoadMore = cached.canLoadMore,
                    pageCursor = cached.startIndex,
                )
                // Navigating back and forth within this window uses the cache as-is, so
                // browsing does not keep re-hitting the server.
                if (System.currentTimeMillis() - cached.at > CACHE_TTL_MS) {
                    refreshSilently(level)
                }
                return
            }
            if (!keepVisibleItems) startIndex = 0
            _state.value = _state.value.copy(
                loading = !keepVisibleItems,
                refreshing = keepVisibleItems,
                loadingMore = false,
                error = null,
                refreshError = null,
                loadMoreError = null,
                level = level,
                canGoUp = stack.size > 1,
                items = if (keepVisibleItems) _state.value.items else emptyList(),
                total = if (keepVisibleItems) _state.value.total else 0,
                canLoadMore = if (keepVisibleItems) _state.value.canLoadMore else false,
                pageCursor = if (keepVisibleItems) _state.value.pageCursor else 0,
            )
        } else {
            _state.value = _state.value.copy(
                loadingMore = true,
                loadMoreError = null,
                refreshError = null,
            )
        }
        job = viewModelScope.launch {
            var cachedWasShown = false
            try {
                val result = repository.items(
                    parentId = level.id,
                    includeItemTypes = level.includeItemTypes,
                    startIndex = if (reset) 0 else startIndex,
                    limit = EmbyRepository.PAGE_SIZE,
                    sortBy = level.sortBy,
                    sortOrder = level.sortOrder,
                    recursive = level.recursive,
                    forceRefresh = forceRefresh,
                    filters = level.requestFilters,
                    facets = level.facets,
                    onCachedResult = { cachedResult ->
                        if (currentRequestId == requestId && reset && !keepVisibleItems) {
                            // long：磁盘缓存先恢复可见网格，服务端刷新继续进行，网络慢时也不让页面空白。
                            cachedWasShown = true
                            startIndex = cachedResult.items.size
                            val cachedCanLoadMore = libraryPageHasMore(
                                0, cachedResult.items.size, cachedResult.totalRecordCount, EmbyRepository.PAGE_SIZE,
                            )
                            _state.value = _state.value.copy(
                                loading = false,
                                refreshing = true,
                                loadingMore = false,
                                error = null,
                                refreshError = null,
                                items = cachedResult.items,
                                total = cachedResult.totalRecordCount,
                                canLoadMore = cachedCanLoadMore,
                                pageCursor = startIndex,
                            )
                            levelCache[level] = CachedLevel(
                                items = cachedResult.items,
                                total = cachedResult.totalRecordCount,
                                startIndex = startIndex,
                                canLoadMore = cachedCanLoadMore,
                            )
                        }
                    },
                )
                if (currentRequestId != requestId) return@launch
                // long：同层刷新保留未变化的已加载尾页，避免刷新中断用户停留位置。
                val currentItems = _state.value.items
                val refreshedItems = if (reset && keepVisibleItems) {
                    mergeLibraryRefresh(
                        currentItems = currentItems,
                        currentTotal = _state.value.total,
                        refreshedItems = result.items,
                        refreshedTotal = result.totalRecordCount,
                        preserveLoadedPages = true,
                    )
                } else {
                    null
                }
                val merged = if (reset) {
                    refreshedItems?.items ?: result.items
                } else {
                    currentItems + result.items
                }.distinctBy { it.id }
                val responseOffset = if (reset) 0 else startIndex
                startIndex = nextLibraryPageOffset(
                    reset = reset,
                    currentOffset = startIndex,
                    responseSize = result.items.size,
                    keptExistingTail = refreshedItems?.keptExistingTail == true,
                )
                val effectiveTotal = libraryPageTotalAfterResponse(
                    previousTotal = _state.value.total,
                    responseOffset = responseOffset,
                    responseSize = result.items.size,
                    responseTotal = result.totalRecordCount,
                )
                val hasMore = if (reset) {
                    libraryRefreshHasMore(
                        refreshedPageSize = result.items.size,
                        refreshedTotal = effectiveTotal,
                        keptExistingTail = refreshedItems?.keptExistingTail == true,
                        retainedPageCursor = startIndex,
                        previousCanLoadMore = _state.value.canLoadMore,
                        pageSize = EmbyRepository.PAGE_SIZE,
                    )
                } else {
                    libraryPageHasMore(
                        responseOffset, result.items.size, effectiveTotal, EmbyRepository.PAGE_SIZE,
                    )
                }
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    loadingMore = false,
                    error = null,
                    refreshError = null,
                    loadMoreError = null,
                    items = merged,
                    total = effectiveTotal,
                    canLoadMore = hasMore,
                    pageCursor = startIndex,
                )
                levelCache[level] = CachedLevel(
                    items = merged,
                    total = effectiveTotal,
                    startIndex = startIndex,
                    canLoadMore = hasMore,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (currentRequestId != requestId) return@launch
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    loadingMore = false,
                    error = if (reset && !keepVisibleItems && !cachedWasShown) error.userMessage() else null,
                    refreshError = if (keepVisibleItems || cachedWasShown) error.userMessage() else null,
                    loadMoreError = if (reset) null else error.userMessage(),
                )
            }
        }
    }

    /** Re-fetches the first page without showing a spinner; keeps already-loaded pages. */
    private fun refreshSilently(level: LibraryLevel) {
        val currentRequestId = ++requestId
        job?.cancel()
        job = viewModelScope.launch {
            val result = runCatching {
                repository.items(
                    parentId = level.id,
                    includeItemTypes = level.includeItemTypes,
                    startIndex = 0,
                    limit = EmbyRepository.PAGE_SIZE,
                    sortBy = level.sortBy,
                    sortOrder = level.sortOrder,
                    recursive = level.recursive,
                    filters = level.requestFilters,
                    facets = level.facets,
                )
            }.getOrNull() ?: return@launch
            if (currentRequestId != requestId || stack.last() != level) return@launch
            val current = _state.value
            // long：第一页边界有变化时重取后续页，防止被移除的作品重新拼回筛选结果。
            val samePage = current.items.take(result.items.size).map { it.id } == result.items.map { it.id }
            val keepTail = samePage && current.total == result.totalRecordCount
            val merged = if (keepTail) result.items + current.items.drop(result.items.size) else result.items
            if (!keepTail) startIndex = result.items.size
            val hasMore = libraryRefreshHasMore(
                refreshedPageSize = result.items.size,
                refreshedTotal = result.totalRecordCount,
                keptExistingTail = keepTail,
                retainedPageCursor = startIndex,
                previousCanLoadMore = current.canLoadMore,
                pageSize = EmbyRepository.PAGE_SIZE,
            )
            _state.value = current.copy(
                items = merged,
                total = result.totalRecordCount,
                canLoadMore = hasMore,
                pageCursor = startIndex,
                loading = false,
                refreshing = false,
            )
            levelCache[level] = CachedLevel(merged, result.totalRecordCount, startIndex, hasMore)
        }
    }

    fun setSort(sortBy: String, sortOrder: String) {
        if (restoring) return
        val level = stack.last()
        if (level.sortBy == sortBy && level.sortOrder == sortOrder) return
        val current = stack.removeLast()
        stack.addLast(current.copy(sortBy = sortBy, sortOrder = sortOrder))
        saveRootView()
        load(reset = true, forceRefresh = true)
    }

    // long：混合库的整剧没有续播点，切到「继续观看」时需查同一库下的可播放单集。
    fun selectFilter(filter: String?, folders: Boolean = false) {
        if (restoring) return
        val level = stack.last()
        val isFavorite = filter == "IsFavorite"
        val updated = level.copy(
            favoriteOnly = if (isFavorite) !level.favoriteOnly else if (filter == null) false else level.favoriteOnly,
            facets = if (filter == null) LibraryFacets() else level.facets,
        )
        val watchFilter = if (isFavorite) level.filters else filter
        val next = if (stack.size > 1) updated.copy(filters = watchFilter) else rootWithFilter(updated, watchFilter, folders)
        replaceLevel(next)
    }

    fun setFavoriteOnly(checked: Boolean) {
        if (!restoring) replaceLevel(stack.last().copy(favoriteOnly = checked))
    }

    fun setWatchFilter(filter: String?) {
        if (!restoring) replaceLevel(rootWithFilter(stack.last(), filter, folders = false))
    }

    fun setFacet(facet: LibraryFacet, values: Set<String>) {
        if (restoring) return
        val level = stack.last()
        if (stack.size == 1 && level.recursive) replaceLevel(level.copy(facets = level.facets.with(facet, values)))
    }

    suspend fun facetOptions(facet: LibraryFacet): List<EmbyItem> =
        repository.libraryFacet(root.id, root.includeItemTypes, facet)

    fun clearFilters() {
        if (restoring) return
        val cleared = stack.last().copy(filters = null, favoriteOnly = false, facets = LibraryFacets())
        replaceLevel(if (stack.size == 1) rootWithFilter(cleared, null, !cleared.recursive) else cleared)
    }

    private fun replaceLevel(next: LibraryLevel) {
        if (stack.last() == next) return
        stack.removeLast()
        stack.addLast(next)
        saveRootView()
        load(reset = true, forceRefresh = true)
    }

    private fun rootWithFilter(level: LibraryLevel, filter: String?, folders: Boolean): LibraryLevel =
        when {
            folders -> level.copy(includeItemTypes = null, recursive = false, filters = null,
                favoriteOnly = false, facets = LibraryFacets())
            else -> level.copy(
                includeItemTypes = if (filter == "IsResumable") "Movie,Episode,Video,MusicVideo,Audio" else root.includeItemTypes,
                recursive = true,
                filters = filter,
            )
        }

    private fun saveRootView() {
        if (stack.size != 1 || accountId == null) return
        val level = stack.last()
        repository.saveLibraryView(accountId, root.id, LibraryViewPreference(
            level.sortBy, level.sortOrder, level.filters, folders = !level.recursive,
            favoriteOnly = level.favoriteOnly, facets = level.facets,
        ))
    }

    fun loadMore() = load(reset = false)

    fun open(item: EmbyItem) {
        val childTypes = when (item.type) {
            "Series" -> "Season"
            "Season" -> "Episode"
            else -> null
        }
        stack.addLast(
            LibraryLevel(
                id = item.id,
                title = item.name,
                includeItemTypes = childTypes,
                sortBy = if (childTypes == "Episode") "ParentIndexNumber,IndexNumber" else "SortName",
                sortOrder = "Ascending",
            ),
        )
        load(reset = true)
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeLast()
        load(reset = true)
        return true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    repository: EmbyRepository,
    libraryId: String,
    title: String,
    collectionType: String,
    onBack: () -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
    onPlay: (id: String, title: String) -> Unit,
) {
    val session by repository.session.collectAsStateWithLifecycle()
    val media by repository.mediaPreferences.collectAsStateWithLifecycle()
    val root = LibraryLevel(
        id = libraryId,
        title = title.ifBlank { "媒体库" },
        includeItemTypes = libraryItemTypes(collectionType),
        sortBy = "DateCreated",
        sortOrder = "Descending",
        recursive = true,
    )
    val vm: LibraryViewModel = viewModel(
        // long：服务器/用户会话变化时重建浏览状态，避免同 ID 媒体库复用上个账号的内存页。
        key = "library-${session?.serverId}-${session?.userId}-${session?.serverUrl}-$libraryId-$collectionType",
        factory = viewModelFactory {
            initializer { LibraryViewModel(repository, root) }
        },
    )
    val state by vm.state
    var sortExpanded by remember { mutableStateOf(false) }
    var filtersExpanded by remember(vm) { mutableStateOf(false) }
    val canOpenFilters = !state.canGoUp && state.level.recursive &&
        collectionType.lowercase() in setOf("", "movies", "tvshows", "mixed")
    if (filtersExpanded && canOpenFilters) LibraryFacetSheet(vm, state.level) { filtersExpanded = false }

    BackHandler {
        if (!vm.back()) onBack()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { if (!vm.back()) onBack() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onBackground)
                    }
                },
                title = {
                    Column {
                        Text(
                            text = state.level.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },

                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                val folderView = !state.canGoUp && !state.level.recursive
                val filters = listOf(
                    null to "全部",
                    "IsResumable" to "继续观看",
                    "IsFavorite" to "收藏",
                    "IsUnplayed" to "未看",
                    "IsPlayed" to "已看",
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filters) { (value, label) ->
                        FilterChip(
                            selected = !folderView && when (value) {
                                "IsFavorite" -> state.level.favoriteOnly
                                null -> !state.level.hasFilters
                                else -> state.level.filters == value
                            },
                            onClick = { vm.selectFilter(value) },
                            label = { Text(label) },
                            shape = androidx.compose.foundation.shape.CircleShape,
                        )
                    }
                    if (!state.canGoUp) {
                        item {
                            FilterChip(
                                selected = folderView,
                                onClick = { vm.selectFilter(null, folders = true) },
                                label = { Text("文件夹") },
                                shape = androidx.compose.foundation.shape.CircleShape,
                            )
                        }
                    }
                }
                val sorts = listOf(
                    Triple("SortName", "Ascending", "名称升序"),
                    Triple("SortName", "Descending", "名称降序"),
                    Triple("DateCreated", "Descending", "最近添加"),
                    Triple("DateLastContentAdded,SortName", "Descending", "更新日期"),
                    Triple("CommunityRating,SortName", "Descending", "公众评分"),
                    Triple("PremiereDate", "Descending", "发行日期"),
                )
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Box {
                        val sortLabel = sorts.firstOrNull {
                            it.first == state.level.sortBy && it.second == state.level.sortOrder
                        }?.third ?: "集数顺序"
                        TextButton(
                            onClick = { sortExpanded = true },
                            enabled = state.level.includeItemTypes != "Episode",
                        ) { Text("排序 · $sortLabel") }
                        DropdownMenu(expanded = sortExpanded, onDismissRequest = { sortExpanded = false }) {
                            sorts.forEach { (sortBy, sortOrder, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    trailingIcon = {
                                        if (state.level.sortBy == sortBy && state.level.sortOrder == sortOrder) Text("✓")
                                    },
                                    onClick = { sortExpanded = false; vm.setSort(sortBy, sortOrder) },
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        if (canOpenFilters) {
                            IconButton(onClick = { filtersExpanded = true }) {
                                val count = state.level.facets.count
                                val description = if (count > 0) "筛选，已选 $count 项" else "筛选"
                                val tint = if (state.level.hasFilters) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                                Canvas(Modifier.size(20.dp).semantics { contentDescription = description }) {
                                    drawPath(Path().apply {
                                        moveTo(size.width * .12f, size.height * .18f)
                                        lineTo(size.width * .88f, size.height * .18f)
                                        lineTo(size.width * .59f, size.height * .54f)
                                        lineTo(size.width * .59f, size.height * .84f)
                                        lineTo(size.width * .41f, size.height * .74f)
                                        lineTo(size.width * .41f, size.height * .54f)
                                        close()
                                    }, tint)
                                }
                            }
                        }
                        if (!state.loading) {
                            Text("${state.total} 项", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (canOpenFilters && state.level.facets.count > 0) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(LibraryFacet.entries.filter { state.level.facets[it].isNotEmpty() }.joinToString(" · ") {
                            "${it.title} ${state.level.facets[it].size} 项"
                        }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = vm::clearFilters) { Text("清空筛选") }
                    }
                }
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = { vm.load(reset = true, forceRefresh = true) },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    when {
                        state.loading -> LoadingState(Modifier.fillMaxSize())
                        state.error != null -> ErrorState(state.error!!, onRetry = { vm.load(reset = true, forceRefresh = true) })
                        state.items.isEmpty() -> Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        ) {
                            when {
                                state.level.hasFilters -> {
                                    com.yellowgm.emby.ui.common.EmptyState("没有符合当前筛选的内容")
                                    TextButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = vm::clearFilters,
                                    ) { Text("清除筛选 · 查看全部") }
                                }
                                folderView -> com.yellowgm.emby.ui.common.EmptyState("这个文件夹里还没有内容")
                                else -> com.yellowgm.emby.ui.common.EmptyState("这个媒体库还没有内容")
                            }
                        }
                        else -> androidx.compose.runtime.key(state.level) {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 112.dp * media.posterSizeMultiplier),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(20.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                if (state.refreshError != null) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "刷新失败，仍在显示上次内容 · ${state.refreshError}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.weight(1f),
                                            )
                                            TextButton(
                                                onClick = { vm.load(reset = true, forceRefresh = true) },
                                            ) { Text("重试") }
                                        }
                                    }
                                }
                                items(state.items, key = { it.id }) { item ->
                                    PosterCard(
                                        item = item,
                                        posterUrl = repository.posterUrl(item),
                                        modifier = Modifier.fillMaxWidth(),
                                        catalog = true,
                                        showRating = media.showPosterRating,
                                        hideUnplayedCount = media.hideUnplayedCount,
                                        onClick = {
                                            when {
                                                state.level.filters == "IsResumable" -> onOpenDetail(item)
                                                item.type in setOf("Series", "Season", "Movie", "Episode") -> onOpenDetail(item)
                                                item.isPlayable -> onPlay(item.id, item.name)
                                                item.isFolder || item.type in setOf("CollectionFolder", "BoxSet", "Playlist", "MusicAlbum") -> vm.open(item)
                                                else -> onOpenDetail(item)
                                            }
                                        },
                                    )
                                }
                                if (state.canLoadMore) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        LaunchedMore(state.loadingMore, state.loadMoreError, state.items.size, state.pageCursor) { vm.loadMore() }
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

@Composable
private fun LaunchedMore(loading: Boolean, error: String?, count: Int, cursor: Int, onTrigger: () -> Unit) {
    // long：游标可能前进但本页全是重复项，单看可见条数会令自动翻页永久停住。
    androidx.compose.runtime.LaunchedEffect(count, cursor) {
        if (!loading && error == null) onTrigger()
    }
    com.yellowgm.emby.ui.common.PagingFooter(
        loading = loading,
        error = error,
        loadedCount = count,
        totalCount = 0,
        onRetry = onTrigger,
        onLoadMore = onTrigger,
    )
}
