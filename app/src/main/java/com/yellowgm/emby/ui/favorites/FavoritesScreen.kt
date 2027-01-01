package com.yellowgm.emby.ui.favorites

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.ITEM_PAGE_SIZE
import com.yellowgm.emby.data.mergeItemPage
import com.yellowgm.emby.ui.common.EmptyState
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.PagingFooter
import com.yellowgm.emby.ui.common.PosterCard
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// long：账号、收藏状态或显式重载变化后，旧分页即使游标相同也不能再提交。
internal data class FavoritesRequestIdentity(
    val accountId: String?,
    val revision: Long,
    val reloadKey: Int,
)

internal fun acceptsFavoritesPage(
    requested: FavoritesRequestIdentity,
    current: FavoritesRequestIdentity,
    requestedOffset: Int,
    currentOffset: Int,
): Boolean = requested == current && requestedOffset == currentOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    repository: EmbyRepository,
    onBack: () -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
    onPlay: (id: String, title: String) -> Unit,
) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var items by remember { mutableStateOf<List<EmbyItem>>(emptyList()) }
    var nextOffset by remember { mutableStateOf(0) }
    var totalRecordCount by remember { mutableStateOf(0) }
    var hasMore by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    val preferences by repository.mediaPreferences.collectAsStateWithLifecycle()
    val session by repository.session.collectAsStateWithLifecycle()
    val favoritesRevision by repository.favoritesRevision.collectAsStateWithLifecycle()
    val identity = FavoritesRequestIdentity(
        accountId = session?.let { repository.currentAccountId() },
        revision = favoritesRevision,
        reloadKey = reloadKey,
    )
    val currentIdentity by rememberUpdatedState(identity)
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(identity) {
        val requestIdentity = identity
        loading = true
        error = null
        items = emptyList()
        nextOffset = 0
        totalRecordCount = 0
        hasMore = false
        loadingMore = false
        loadMoreError = null
        try {
            val response = repository.favoritesPage(startIndex = 0, limit = ITEM_PAGE_SIZE)
            val page = mergeItemPage(emptyList(), 0, 0, response, ITEM_PAGE_SIZE)
            if (currentIdentity == requestIdentity) {
                items = page.items
                nextOffset = page.nextOffset
                totalRecordCount = page.totalRecordCount
                hasMore = page.hasMore
                loading = false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (currentIdentity == requestIdentity) {
                error = failure.userMessage()
                loading = false
            }
        }
    }

    fun loadMore() {
        if (!hasMore || loadingMore) return
        val offset = nextOffset
        val requestIdentity = identity
        loadingMore = true
        loadMoreError = null
        scope.launch {
            try {
                val response = repository.favoritesPage(startIndex = offset, limit = ITEM_PAGE_SIZE)
                // long：账号、收藏版本或刷新轮次变化后丢弃旧分页，避免同游标响应串入新列表。
                if (acceptsFavoritesPage(requestIdentity, currentIdentity, offset, nextOffset)) {
                    val page = mergeItemPage(items, offset, totalRecordCount, response, ITEM_PAGE_SIZE)
                    items = page.items
                    nextOffset = page.nextOffset
                    totalRecordCount = page.totalRecordCount
                    hasMore = page.hasMore
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (currentIdentity == requestIdentity) loadMoreError = failure.userMessage()
            } finally {
                if (currentIdentity == requestIdentity) loadingMore = false
            }
        }
    }

    BackHandler { onBack() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onBackground)
                    }
                },
                title = {
                    Column {
                        Text("我的收藏", style = MaterialTheme.typography.titleLarge)
                        if (items.isNotEmpty()) {
                            Text(
                                if (totalRecordCount > 0) "共 $totalRecordCount 项" else "已加载 ${items.size} 项",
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
            when {
                loading -> LoadingState(Modifier.fillMaxSize())
                error != null -> ErrorState(error!!, onRetry = { reloadKey++ })
                items.isEmpty() && !hasMore -> EmptyState("还没有收藏。在详情页点右上角的心形即可收藏")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(items, key = { it.id }) { item ->
                        PosterCard(
                            item = item,
                            posterUrl = repository.posterUrl(item),
                            showRating = preferences.showPosterRating,
                            onClick = {
                                when {
                                    item.type in setOf("Episode", "Series", "Season") -> onOpenDetail(item)
                                    item.isPlayable -> onPlay(item.id, item.name)
                                    else -> onOpenDetail(item)
                                }
                            },
                        )
                    }
                    if (hasMore || loadingMore || loadMoreError != null) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            PagingFooter(
                                loading = loadingMore,
                                error = loadMoreError,
                                loadedCount = items.size,
                                totalCount = totalRecordCount,
                                onRetry = ::loadMore,
                                onLoadMore = ::loadMore,
                            )
                        }
                    }
                }
            }
        }
    }
}
