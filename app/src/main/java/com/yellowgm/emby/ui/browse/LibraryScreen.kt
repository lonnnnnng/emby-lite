package com.yellowgm.emby.ui.browse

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.libraryItemTypes
import com.yellowgm.emby.data.EmbyRepository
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
    /** Emby `Filters` value: IsUnplayed / IsPlayed / IsFavorite. */
    val filters: String? = null,
)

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
                stack.addLast(rootWithFilter(root.copy(sortBy = saved.sortBy, sortOrder = saved.sortOrder), saved.filter, saved.folders))
            }
            restoring = false
            load(reset = true)
        }
    }

    fun load(reset: Boolean, forceRefresh: Boolean = false) {
        if (restoring) return
        val level = stack.last()
        if (!reset && (_state.value.loadingMore || !_state.value.canLoadMore)) return
        val currentRequestId = ++requestId
        job?.cancel()
        // long：同一目录下拉刷新时保留已显示页面，筛选/排序换层则不让旧条件内容闪现。
        val keepVisibleItems = reset && forceRefresh &&
            _state.value.level == level && _state.value.items.isNotEmpty()
        if (reset) {
            val cached = levelCache[level]?.takeIf { !forceRefresh }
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
                )
                // Navigating back and forth within this window uses the cache as-is, so
                // browsing does not keep re-hitting the server.
                if (System.currentTimeMillis() - cached.at > CACHE_TTL_MS) {
                    refreshSilently(level)
                }
                return
            }
            startIndex = 0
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
            )
        } else {
            _state.value = _state.value.copy(
                loadingMore = true,
                loadMoreError = null,
                refreshError = null,
            )
        }
        job = viewModelScope.launch {
            try {
                val result = repository.items(
                    parentId = level.id,
                    includeItemTypes = level.includeItemTypes,
                    startIndex = startIndex,
                    limit = EmbyRepository.PAGE_SIZE,
                    sortBy = level.sortBy,
                    sortOrder = level.sortOrder,
                    recursive = level.recursive,
                    forceRefresh = forceRefresh,
                    filters = level.filters,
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
                    ).items
                } else {
                    emptyList()
                }
                val merged = if (reset) {
                    if (keepVisibleItems) refreshedItems else result.items
                } else {
                    currentItems + result.items
                }.distinctBy { it.id }
                startIndex = if (reset) merged.size else startIndex + result.items.size
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    loadingMore = false,
                    error = null,
                    refreshError = null,
                    loadMoreError = null,
                    items = merged,
                    total = result.totalRecordCount,
                    canLoadMore = startIndex < result.totalRecordCount && result.items.isNotEmpty(),
                )
                levelCache[level] = CachedLevel(
                    items = merged,
                    total = result.totalRecordCount,
                    startIndex = startIndex,
                    canLoadMore = startIndex < result.totalRecordCount && result.items.isNotEmpty(),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (currentRequestId != requestId) return@launch
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    loadingMore = false,
                    error = if (reset && !keepVisibleItems) error.userMessage() else null,
                    refreshError = if (keepVisibleItems) error.userMessage() else null,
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
                    filters = level.filters,
                )
            }.getOrNull() ?: return@launch
            if (currentRequestId != requestId || stack.last() != level) return@launch
            val current = _state.value
            // long：第一页边界有变化时重取后续页，防止被移除的作品重新拼回筛选结果。
            val samePage = current.items.take(result.items.size).map { it.id } == result.items.map { it.id }
            val keepTail = samePage && current.total == result.totalRecordCount
            val merged = if (keepTail) result.items + current.items.drop(result.items.size) else result.items
            if (!keepTail) startIndex = result.items.size
            _state.value = current.copy(
                items = merged,
                total = result.totalRecordCount,
                canLoadMore = startIndex < result.totalRecordCount && result.items.isNotEmpty(),
                loading = false,
                refreshing = false,
            )
            levelCache[level] = CachedLevel(merged, result.totalRecordCount, startIndex, _state.value.canLoadMore)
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
        val next = if (stack.size > 1) level.copy(filters = filter) else rootWithFilter(level, filter, folders)
        if (level == next) return
        stack.removeLast()
        stack.addLast(next)
        saveRootView()
        load(reset = true, forceRefresh = true)
    }

    private fun rootWithFilter(level: LibraryLevel, filter: String?, folders: Boolean): LibraryLevel =
        when {
            folders -> level.copy(includeItemTypes = null, recursive = false, filters = null)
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
                            selected = !folderView && state.level.filters == value,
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
                    if (!state.loading) {
                        Text("${state.total} 项", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = { vm.load(reset = true, forceRefresh = true) },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    when {
                        state.loading -> LoadingState(label = "正在加载内容…")
                        state.error != null -> ErrorState(state.error!!, onRetry = { vm.load(reset = true, forceRefresh = true) })
                        state.items.isEmpty() -> Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        ) {
                            when {
                                state.level.filters != null -> {
                                    val filterName = filters.firstOrNull { it.first == state.level.filters }?.second
                                        ?: "当前筛选"
                                    com.yellowgm.emby.ui.common.EmptyState("没有符合“$filterName”的内容")
                                    TextButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = { vm.selectFilter(null) },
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
                                        LaunchedMore(state.loadingMore, state.loadMoreError, state.items.size) { vm.loadMore() }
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
private fun LaunchedMore(loading: Boolean, error: String?, count: Int, onTrigger: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(count) {
        if (!loading && error == null) onTrigger()
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        if (loading) {
            androidx.compose.material3.CircularProgressIndicator(
                modifier = Modifier.height(22.dp),
                color = MaterialTheme.colorScheme.primary,
            )
        } else if (error != null) {
            TextButton(onClick = onTrigger) { Text("加载失败，点击重试") }
        } else {
            Spacer(Modifier.height(22.dp))
        }
    }
}
