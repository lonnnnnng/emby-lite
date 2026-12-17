package com.yellowgm.emby.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.searchQualityLabel
import com.yellowgm.emby.ui.common.EmptyState
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.PosterCard
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

internal class SearchRequestVersion {
    private var current = 0L

    fun next(): Long = ++current
    fun isCurrent(request: Long): Boolean = request == current
}

class SearchViewModel(private val repository: EmbyRepository) : ViewModel() {

    data class UiState(
        val query: String = "",
        val loading: Boolean = false,
        val error: String? = null,
        val results: List<EmbyItem> = emptyList(),
        val searched: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var job: Job? = null
    private val requestVersion = SearchRequestVersion()

    fun onQueryChange(value: String) {
        val query = value.trim()
        val request = requestVersion.next()
        job?.cancel()
        if (query.isBlank()) {
            _state.value = UiState(query = value)
            return
        }
        _state.value = UiState(query = value, loading = true)
        job = viewModelScope.launch {
            delay(320)
            if (!requestVersion.isCurrent(request)) return@launch
            try {
                val results = repository.search(query)
                // long：服务器请求即使在取消边界返回，也只允许当前输入更新结果，旧关键词不能覆盖新结果。
                if (requestVersion.isCurrent(request)) {
                    _state.value = _state.value.copy(loading = false, results = results, searched = true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (requestVersion.isCurrent(request)) {
                    _state.value = _state.value.copy(loading = false, error = error.userMessage(), searched = true)
                }
            }
        }
    }

    fun retry() = onQueryChange(_state.value.query)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    repository: EmbyRepository,
    onBack: () -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
    onPlay: (id: String, title: String) -> Unit,
) {
    val session by repository.session.collectAsStateWithLifecycle()
    val accountId = remember(session) { repository.currentAccountId() }
    val media by repository.mediaPreferences.collectAsStateWithLifecycle()
    val history by key(accountId, media.searchHistoryEnabled) {
        val historyFlow = remember {
            accountId?.takeIf { media.searchHistoryEnabled }?.let(repository::searchHistory) ?: flowOf(emptyList())
        }
        historyFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    }
    val vm: SearchViewModel = viewModel(
        key = "search-$accountId",
        factory = viewModelFactory { initializer { SearchViewModel(repository) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    fun useQuery(query: String) {
        // long：只有提交关键词或打开结果才记历史，输入中途的每段前缀不会堆进列表。
        if (media.searchHistoryEnabled && accountId != null) repository.recordSearch(accountId, query)
        keyboard?.hide()
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onBackground)
                    }
                },
                title = {
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = vm::onQueryChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp)
                            .focusRequester(focusRequester),
                        placeholder = { Text("搜索电影、剧集、单集…") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { useQuery(state.query) }),
                        trailingIcon = {
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { vm.onQueryChange("") }) {
                                    Icon(Icons.Filled.Clear, contentDescription = "清空")
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                    )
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
            when {
                state.query.isBlank() && history.isNotEmpty() && media.searchHistoryEnabled -> SearchHistory(
                    terms = history,
                    onSelect = { query -> vm.onQueryChange(query); useQuery(query) },
                    onClear = { accountId?.let(repository::clearSearchHistory) },
                )
                state.query.isBlank() -> SearchHint()
                state.loading && state.results.isEmpty() -> LoadingState(
                    label = "正在搜索「${state.query.trim()}」…",
                )
                state.error != null -> ErrorState(state.error!!, onRetry = vm::retry)
                state.results.isEmpty() && state.searched -> EmptyState("没有找到「${state.query}」相关的内容")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp * media.posterSizeMultiplier),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.results, key = { it.id }) { item ->
                        PosterCard(
                            item = item,
                            posterUrl = repository.posterUrl(item),
                            modifier = Modifier.fillMaxWidth(),
                            showRating = media.showPosterRating,
                            qualityLabel = if (media.showSearchQuality) item.searchQualityLabel() else null,
                            onClick = {
                                useQuery(state.query)
                                when {
                                    item.type in setOf("Episode", "Series", "Season") -> onOpenDetail(item)
                                    item.isPlayable -> onPlay(item.id, item.name)
                                    else -> onOpenDetail(item)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHistory(terms: List<String>, onSelect: (String) -> Unit, onClear: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        item {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text("搜索历史", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onClear) { Text("清空") }
            }
        }
        items(terms, key = { it }) { term ->
            TextButton(onClick = { onSelect(term) }) { Text(term) }
        }
    }
}

@Composable
private fun SearchHint() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        Text(
            "输入关键词开始搜索",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "支持电影、剧集、单集与音乐，按名称模糊匹配",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
