package com.yellowgm.emby.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.yellowgm.emby.data.EmbyRepository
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
    /** Emby `Filters` value: IsUnplayed / IsPlayed / IsFavorite. */
    val filters: String? = null,
)

class LibraryViewModel(
    private val repository: EmbyRepository,
    root: LibraryLevel,
) : ViewModel() {

    data class UiState(
        val level: LibraryLevel,
        val loading: Boolean = true,
        val loadingMore: Boolean = false,
        val error: String? = null,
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

    /** Last successful payload per level id so going back does not re-hit the server. */
    private class CachedLevel(
        val items: List<EmbyItem>,
        val total: Int,
        val startIndex: Int,
        val canLoadMore: Boolean,
        val at: Long = System.currentTimeMillis(),
    )

    private val levelCache = mutableMapOf<String, CachedLevel>()

    private companion object {
        /** How long a level's payload is considered fresh. */
        const val CACHE_TTL_MS = 60_000L
    }

    init {
        load(reset = true)
    }

    fun load(reset: Boolean, forceRefresh: Boolean = false) {
        val level = stack.last()
        if (!reset && (_state.value.loadingMore || !_state.value.canLoadMore)) return
        val currentRequestId = ++requestId
        job?.cancel()
        if (reset) {
            val cached = levelCache[level.id]?.takeIf { !forceRefresh }
            if (cached != null) {
                startIndex = cached.startIndex
                _state.value = _state.value.copy(
                    loading = false,
                    loadingMore = false,
                    error = null,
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
                loading = true,
                loadingMore = false,
                error = null,
                loadMoreError = null,
                level = level,
                canGoUp = stack.size > 1,
            )
        } else {
            _state.value = _state.value.copy(loadingMore = true, loadMoreError = null)
        }
        job = viewModelScope.launch {
            try {
                val result = repository.items(
                    parentId = level.id,
                    includeItemTypes = level.includeItemTypes,
                    startIndex = startIndex,
                    limit = EmbyRepository.PAGE_SIZE,
                    sortBy = level.sortBy,
                    recursive = false,
                    forceRefresh = forceRefresh,
                    filters = level.filters,
                )
                if (currentRequestId != requestId) return@launch
                val merged = if (reset) result.items else _state.value.items + result.items
                startIndex = merged.size
                _state.value = _state.value.copy(
                    loading = false,
                    loadingMore = false,
                    error = null,
                    loadMoreError = null,
                    items = merged,
                    total = result.totalRecordCount,
                    canLoadMore = merged.size < result.totalRecordCount && result.items.isNotEmpty(),
                )
                levelCache[level.id] = CachedLevel(
                    items = merged,
                    total = result.totalRecordCount,
                    startIndex = startIndex,
                    canLoadMore = merged.size < result.totalRecordCount && result.items.isNotEmpty(),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (currentRequestId != requestId) return@launch
                _state.value = _state.value.copy(
                    loading = false,
                    loadingMore = false,
                    error = if (reset) error.userMessage() else null,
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
                    recursive = false,
                    filters = level.filters,
                )
            }.getOrNull() ?: return@launch
            if (currentRequestId != requestId || stack.last().id != level.id) return@launch
            val current = _state.value
            val freshIds = result.items.map { it.id }.toSet()
            val kept = current.items.filterNot { it.id in freshIds }
            val merged = result.items + kept
            startIndex = merged.size
            _state.value = current.copy(
                items = merged,
                total = result.totalRecordCount,
                canLoadMore = merged.size < result.totalRecordCount,
                loading = false,
            )
            levelCache[level.id] = CachedLevel(merged, result.totalRecordCount, startIndex, merged.size < result.totalRecordCount)
        }
    }

    /** Applies a quick filter and reloads the current level from scratch. */
    fun setFilter(filters: String?) {
        val current = stack.removeLast()
        stack.addLast(current.copy(filters = filters))
        load(reset = true, forceRefresh = true)
    }

    val activeFilter: String? get() = stack.last().filters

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
    onOpenDetail: (id: String) -> Unit,
    onPlay: (id: String, title: String) -> Unit = { id, _ -> onOpenDetail(id) },
) {
    val root = LibraryLevel(
        id = libraryId,
        title = title.ifBlank { "媒体库" },
        includeItemTypes = when (collectionType) {
            "tvshows" -> "Series"
            "movies" -> "Movie,Video"
            "music" -> "Audio"
            "boxsets" -> "BoxSet"
            "homevideos" -> "Video"
            else -> null
        },
        sortBy = "SortName",
    )
    val vm: LibraryViewModel = viewModel(
        key = "library-$libraryId-$collectionType",
        factory = viewModelFactory {
            initializer { LibraryViewModel(repository, root) }
        },
    )
    val state by vm.state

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
                        if (state.total > 0) {
                            Text(
                                text = "共 ${state.total} 项",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    null to "全部",
                    "IsUnplayed" to "未看",
                    "IsPlayed" to "已看",
                ).forEach { (value, label) ->
                    val selected = state.level.filters == value
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
                                else Color.White.copy(alpha = 0.10f),
                            )
                            .clickable { vm.setFilter(value) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            PullToRefreshBox(
                isRefreshing = state.loading,
                onRefresh = { vm.load(reset = true, forceRefresh = true) },
                modifier = Modifier.fillMaxSize(),
            ) {
            when {
                state.loading -> LoadingState(label = "正在加载内容…")
                state.error != null -> ErrorState(state.error!!, onRetry = { vm.load(reset = true, forceRefresh = true) })
                state.items.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                ) {
                    com.yellowgm.emby.ui.common.EmptyState("这里是空的")
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.items, key = { it.id }) { item ->
                        PosterCard(
                            item = item,
                            posterUrl = repository.posterUrl(item),
                            onClick = {
                                when {
                                    item.type == "Series" || item.type == "Season" -> onOpenDetail(item.id)
                                    item.isPlayable -> onPlay(item.id, item.name)
                                    item.isFolder || item.type in setOf(
                                        "CollectionFolder", "BoxSet", "Playlist", "MusicAlbum",
                                    ) -> vm.open(item)
                                    else -> onOpenDetail(item.id)
                                }
                            },
                        )
                    }
                    if (state.canLoadMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            LaunchedMore(state.loadingMore, state.loadMoreError) { vm.loadMore() }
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
private fun LaunchedMore(loading: Boolean, error: String?, onTrigger: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { onTrigger() }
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
