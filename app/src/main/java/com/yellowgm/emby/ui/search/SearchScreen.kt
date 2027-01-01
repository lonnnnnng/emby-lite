package com.yellowgm.emby.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.data.searchQualityLabel
import com.yellowgm.emby.ui.aggregate.feedName
import com.yellowgm.emby.ui.common.ImageSkeleton
import com.yellowgm.emby.ui.common.PosterCard
import com.yellowgm.emby.ui.common.PagingFooter
import com.yellowgm.emby.ui.theme.AppTextStyles
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal class SearchRequestVersion {
    private var current = 0L

    fun next(): Long = ++current
    fun current(): Long = current
    fun isCurrent(request: Long): Boolean = request == current
}

private enum class SearchType(val label: String, val itemTypes: String) {
    MOVIES("电影", "Movie"),
    SERIES("剧", "Series"),
    EPISODES("集", "Episode"),
    VIDEO("视频", "Video"),
    CHANNELS("频道", "TvChannel"),
    MUSIC("音乐", "Audio,MusicVideo"),
}

internal fun searchSources(accounts: List<StoredAccount>, homeAccountId: String?, aggregate: Boolean): List<StoredAccount> =
    if (aggregate) accounts.filterNot(StoredAccount::hiddenFromAggregate) else accounts.filter { it.id == homeAccountId }

private const val AGGREGATE_HISTORY = "aggregate"

private data class SearchGroup(
    val account: StoredAccount,
    val items: List<EmbyItem> = emptyList(),
    val nextOffset: Int = 0,
    val totalRecordCount: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val loadMoreError: String? = null,
)

private class SearchViewModel(private val repository: EmbyRepository, initialAggregate: Boolean, val homeAccountId: String?) : ViewModel() {
    data class UiState(
        val draft: String = "",
        val submitted: String? = null,
        val types: Set<SearchType> = setOf(SearchType.MOVIES, SearchType.SERIES),
        val aggregate: Boolean,
        val groups: List<SearchGroup> = emptyList(),
    )

    private val _state = MutableStateFlow(UiState(aggregate = initialAggregate))
    val state = _state.asStateFlow()
    private var job: Job? = null
    private val pageJobs = mutableMapOf<String, Job>()
    private val requestVersion = SearchRequestVersion()
    // long：首屏搜索与多服务器翻页共用并发上限，避免同时点开多个服务器的后续页时请求突增。
    private val searchRequests = Semaphore(3)

    private fun cancelPageJobs() {
        pageJobs.values.forEach { it.cancel() }
        pageJobs.clear()
    }

    fun edit(value: String) {
        if (_state.value.draft == value) return
        requestVersion.next()
        job?.cancel()
        cancelPageJobs()
        _state.value = _state.value.copy(draft = value, submitted = null, groups = emptyList())
    }

    fun toggleAggregate() {
        val previous = _state.value
        _state.value = previous.copy(aggregate = !previous.aggregate)
        previous.submitted?.let(::submit)
    }

    fun toggleType(type: SearchType) {
        val previous = _state.value
        if (type in previous.types && previous.types.size == 1) return
        val selected = if (type in previous.types) previous.types - type else previous.types + type
        _state.value = previous.copy(types = selected)
        previous.submitted?.let(::submit)
    }

    fun submit(input: String) {
        val term = input.trim()
        if (term.isEmpty()) return
        val previous = _state.value
        val version = requestVersion.next()
        job?.cancel()
        cancelPageJobs()
        val sources = searchSources(repository.accounts.value, homeAccountId, previous.aggregate)
        _state.value = previous.copy(draft = term, submitted = term, groups = sources.map { SearchGroup(it) })
        val itemTypes = SearchType.entries.filter { it in previous.types }.joinToString(",") { it.itemTypes }
        job = viewModelScope.launch {
            sources.forEach { source ->
                launch {
                    val group = searchRequests.withPermit {
                        try {
                            val result = repository.search(
                                source.id, term, itemTypes, previous.aggregate,
                                startIndex = 0,
                                limit = SEARCH_PAGE_SIZE,
                            )
                            val page = mergeSearchPage(emptyList(), 0, 0, result)
                            SearchGroup(
                                account = source,
                                items = page.items,
                                nextOffset = page.nextOffset,
                                totalRecordCount = page.totalRecordCount,
                                hasMore = page.hasMore,
                                loading = false,
                            )
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            SearchGroup(source, loading = false, error = failure.userMessage())
                        }
                    }
                    // long：旧请求即使在取消时返回，也不能更新新关键词或另一搜索范围的内容。
                    if (requestVersion.isCurrent(version)) {
                        _state.value = _state.value.copy(groups = _state.value.groups.map {
                            if (it.account.id == source.id) group else it
                        })
                    }
                }
            }
        }
    }

    fun loadMore(accountId: String) {
        val snapshot = _state.value
        val query = snapshot.submitted ?: return
        val group = snapshot.groups.firstOrNull { it.account.id == accountId } ?: return
        if (!group.hasMore || group.loadingMore) return
        // long：每台服务器独立分页，迟到的页面只在关键词版本和原游标都未变化时追加。
        val offset = group.nextOffset
        val version = requestVersion.current()
        val itemTypes = SearchType.entries.filter { it in snapshot.types }.joinToString(",") { it.itemTypes }
        val aggregate = snapshot.aggregate
        _state.value = snapshot.copy(groups = snapshot.groups.map {
            if (it.account.id == accountId) it.copy(loadingMore = true, loadMoreError = null) else it
        })
        pageJobs[accountId]?.cancel()

        lateinit var pageJob: Job
        pageJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val response = searchRequests.withPermit {
                    repository.search(
                        accountId, query, itemTypes, aggregate,
                        startIndex = offset,
                        limit = SEARCH_PAGE_SIZE,
                    )
                }
                val current = _state.value.groups.firstOrNull { it.account.id == accountId } ?: return@launch
                if (requestVersion.isCurrent(version) && _state.value.submitted == query && current.nextOffset == offset) {
                    val page = mergeSearchPage(current.items, offset, current.totalRecordCount, response)
                    updatePageGroup(accountId, version, query, offset) {
                        it.copy(
                            items = page.items,
                            nextOffset = page.nextOffset,
                            totalRecordCount = page.totalRecordCount,
                            hasMore = page.hasMore,
                            loadingMore = false,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                updatePageGroup(accountId, version, query, offset) {
                    it.copy(loadingMore = false, loadMoreError = failure.userMessage())
                }
            } finally {
                if (pageJobs[accountId] === pageJob) pageJobs.remove(accountId)
                updatePageGroup(accountId, version, query, offset) {
                    if (it.loadingMore) it.copy(loadingMore = false) else it
                }
            }
        }
        pageJobs[accountId] = pageJob
        pageJob.start()
    }

    fun retry(accountId: String) {
        val snapshot = _state.value
        val query = snapshot.submitted ?: return
        val group = snapshot.groups.firstOrNull { it.account.id == accountId } ?: return
        val version = requestVersion.current()
        val itemTypes = SearchType.entries.filter { it in snapshot.types }.joinToString(",") { it.itemTypes }
        val aggregate = snapshot.aggregate
        pageJobs[accountId]?.cancel()
        _state.value = snapshot.copy(groups = snapshot.groups.map {
            if (it.account.id == accountId) it.copy(
                items = group.items,
                loading = true,
                error = null,
                loadingMore = false,
                loadMoreError = null,
            ) else it
        })
        lateinit var retryJob: Job
        retryJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val response = searchRequests.withPermit {
                    repository.search(
                        accountId, query, itemTypes, aggregate,
                        startIndex = 0,
                        limit = SEARCH_PAGE_SIZE,
                    )
                }
                val page = mergeSearchPage(emptyList(), 0, 0, response)
                if (requestVersion.isCurrent(version) && _state.value.submitted == query) {
                    _state.value = _state.value.copy(groups = _state.value.groups.map {
                        if (it.account.id == accountId) it.copy(
                            items = page.items,
                            nextOffset = page.nextOffset,
                            totalRecordCount = page.totalRecordCount,
                            hasMore = page.hasMore,
                            loading = false,
                            error = null,
                        ) else it
                    })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (requestVersion.isCurrent(version) && _state.value.submitted == query) {
                    _state.value = _state.value.copy(groups = _state.value.groups.map {
                        if (it.account.id == accountId) it.copy(loading = false, error = failure.userMessage()) else it
                    })
                }
            } finally {
                if (pageJobs[accountId] === retryJob) pageJobs.remove(accountId)
            }
        }
        pageJobs[accountId] = retryJob
        retryJob.start()
    }

    private fun updatePageGroup(
        accountId: String,
        version: Long,
        query: String,
        offset: Int,
        update: (SearchGroup) -> SearchGroup,
    ) {
        val current = _state.value
        if (!requestVersion.isCurrent(version) || current.submitted != query) return
        val group = current.groups.firstOrNull { it.account.id == accountId } ?: return
        if (group.nextOffset != offset) return
        _state.value = current.copy(groups = current.groups.map {
            if (it.account.id == accountId) update(it) else it
        })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchScreen(
    repository: EmbyRepository,
    startsInAggregate: Boolean,
    onBack: () -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
) {
    val vm: SearchViewModel = viewModel(factory = viewModelFactory {
        initializer { SearchViewModel(repository, startsInAggregate, repository.currentAccountId()) }
    })
    val state by vm.state.collectAsStateWithLifecycle()
    val media by repository.mediaPreferences.collectAsStateWithLifecycle()
    val accounts by repository.accounts.collectAsStateWithLifecycle()
    val historyId = if (state.aggregate) AGGREGATE_HISTORY else vm.homeAccountId
    val historyFlow = remember(historyId, media.searchHistoryEnabled) {
        historyId?.takeIf { media.searchHistoryEnabled }?.let(repository::searchHistory) ?: flowOf(emptyList())
    }
    val history by key(historyFlow) { historyFlow.collectAsStateWithLifecycle(initialValue = emptyList()) }
    val focusRequester = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val messages = remember { SnackbarHostState() }
    var opening by remember { mutableStateOf(false) }
    var clearHistory by rememberSaveable { mutableStateOf(false) }

    fun submit(query: String) {
        if (query.isBlank()) return
        // long：保存确认搜索的词，避免每次输入和切换分类都污染历史。
        if (media.searchHistoryEnabled) historyId?.let { repository.recordSearch(it, query) }
        focus.clearFocus()
        keyboard?.hide()
        vm.submit(query)
    }

    LaunchedEffect(Unit) {
        if (vm.state.value.submitted == null) focusRequester.requestFocus()
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(messages) },
        topBar = {
            Column(
                Modifier.statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            ) {
                SearchField(state.draft, vm::edit, focusRequester, onBack) { submit(state.draft) }
                Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SearchPill("聚合搜索", active = state.aggregate, toggle = vm::toggleAggregate, showCheck = true)
                    SearchType.entries.forEach { type ->
                        SearchPill(type.label, active = type in state.types, toggle = { vm.toggleType(type) })
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            // long：私密或已移除账号即使仍在上一次结果里，也不再展示海报或允许跳转。
            val visibleIds = searchSources(accounts, vm.homeAccountId, state.aggregate).mapTo(hashSetOf(), StoredAccount::id)
            val groups = state.groups.filter { it.account.id in visibleIds }
            when {
                state.submitted == null && history.isNotEmpty() -> SearchHistory(history, ::submit) { clearHistory = true }
                state.submitted == null -> Unit
                groups.isEmpty() -> SearchStatus(if (state.aggregate) "暂无可搜索的服务器" else "当前服务器不可用")
                groups.all { !it.loading && it.error == null && it.items.isEmpty() && !it.hasMore } -> SearchStatus("没有找到相关内容")
                else -> key(state.submitted, state.types, state.aggregate) {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(98.dp * media.posterSizeMultiplier),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        groups.forEach { group ->
                            if (!group.loading && group.error == null && group.items.isEmpty() && !group.hasMore) return@forEach
                            val sourceName = group.account.feedName(accounts)
                            if (state.aggregate) item(key = "${group.account.id}:title", span = { GridItemSpan(maxLineSpan) }) {
                                Text(sourceName, style = MaterialTheme.typography.titleMedium)
                            }
                            if (group.loading) items(3, key = { "${group.account.id}:loading:$it" }) {
                                SearchResultSkeleton()
                            }
                            group.error?.let { error ->
                                item(key = "${group.account.id}:error", span = { GridItemSpan(maxLineSpan) }) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                                    TextButton(onClick = { vm.retry(group.account.id) }) { Text("重试") }
                                    }
                                }
                            }
                            items(group.items, key = { "${group.account.id}:item:${it.id}" }) { item ->
                                PosterCard(
                                    item = item,
                                    posterUrl = repository.posterUrl(item, accountId = group.account.id),
                                    modifier = Modifier.fillMaxWidth(),
                                    catalog = true,
                                    showRating = media.showPosterRating,
                                    hideUnplayedCount = media.hideUnplayedCount,
                                    qualityLabel = if (media.showSearchQuality) item.searchQualityLabel() else null,
                                    onClick = {
                                        if (!opening) {
                                            opening = true
                                            scope.launch {
                                                try {
                                                    if (repository.activateForOpen(group.account.id)) onOpenDetail(item)
                                                    else messages.showSnackbar("无法连接到 $sourceName")
                                                } finally {
                                                    opening = false
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                            if (group.loadingMore || group.hasMore || group.loadMoreError != null) {
                                item(key = "${group.account.id}:more", span = { GridItemSpan(maxLineSpan) }) {
                                    PagingFooter(
                                        loading = group.loadingMore,
                                        error = group.loadMoreError,
                                        loadedCount = group.items.size,
                                        totalCount = group.totalRecordCount,
                                        onRetry = { vm.loadMore(group.account.id) },
                                        onLoadMore = { vm.loadMore(group.account.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (clearHistory) AlertDialog(
        onDismissRequest = { clearHistory = false },
        title = { Text("清空搜索历史？") },
        dismissButton = { TextButton(onClick = { clearHistory = false }) { Text("取消") } },
        confirmButton = { TextButton(onClick = {
            historyId?.let(repository::clearSearchHistory)
            clearHistory = false
        }) { Text("清空") } },
    )
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, focus: FocusRequester, onBack: () -> Unit, onSearch: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", Modifier.size(22.dp)) }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { focused = it.isFocused },
            textStyle = AppTextStyles.searchInput.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            singleLine = true,
            decorationBox = { input ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(CircleShape).background(colors.surface)
                        .border(1.dp, if (focused) colors.outline.copy(alpha = .75f) else colors.outlineVariant.copy(alpha = .45f), CircleShape)
                        .padding(start = 16.dp, end = if (value.isEmpty()) 14.dp else 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        if (value.isEmpty()) Text("输入搜索内容", color = colors.onSurfaceVariant, style = AppTextStyles.searchInput)
                        input()
                    }
                    if (value.isNotEmpty()) IconButton(onClick = { onChange("") }, Modifier.size(44.dp)) {
                        Icon(Icons.Filled.Clear, "清空输入", Modifier.size(16.dp))
                    }
                }
            },
        )
    }
}

@Composable
private fun SearchPill(label: String, active: Boolean, toggle: () -> Unit, showCheck: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    // long：外层 48dp 承接触摸，内层胶囊保持紧凑视觉，避免搜索筛选项难以点中。
    Box(
        Modifier.heightIn(min = 48.dp).toggleable(active, role = Role.Checkbox) { toggle() },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.heightIn(min = 36.dp).clip(CircleShape)
                .background(if (active) colors.secondaryContainer else colors.surface)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showCheck && active) Icon(Icons.Filled.Check, null, Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelLarge,
                color = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchHistory(terms: List<String>, onSelect: (String) -> Unit, onClear: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("搜索历史", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            IconButton(onClick = onClear) { Icon(Icons.Filled.Delete, "清空搜索历史", Modifier.size(17.dp)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            terms.forEach { term ->
                // long：历史词条同样扩展点击热区，视觉芯片仍保持紧凑，减小密集布局中的误触。
                Box(
                    Modifier.widthIn(max = 260.dp).heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { onSelect(term) },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(
                        Modifier.heightIn(min = 36.dp).clip(CircleShape).background(colors.surface)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.DateRange, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                        Text(term, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ImageSkeleton(Modifier.fillMaxWidth().aspectRatio(.68f).clip(MaterialTheme.shapes.small))
        Spacer(Modifier.fillMaxWidth(.76f).height(9.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape))
    }
}

@Composable
private fun SearchStatus(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(Icons.Filled.Search, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
