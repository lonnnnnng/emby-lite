package com.yellowgm.emby.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.yellowgm.emby.data.EmbyItem
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.ui.common.ArtPlaceholder
import com.yellowgm.emby.ui.common.EmptyState
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.SectionHeader
import com.yellowgm.emby.ui.common.WideCard
import com.yellowgm.emby.ui.common.userMessage

private data class Four(
    val views: List<EmbyItem>,
    val resume: List<EmbyItem>,
    val nextUp: List<EmbyItem>,
    val layout: EmbyRepository.HomeLayout,
)

private data class BrowseUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val resume: List<EmbyItem> = emptyList(),
    val nextUp: List<EmbyItem> = emptyList(),
    val layout: EmbyRepository.HomeLayout = EmbyRepository.HomeLayout(),
    val libraries: List<EmbyItem> = emptyList(),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    repository: EmbyRepository,
    onOpenLibrary: (id: String, title: String, type: String) -> Unit,
    onPlay: (id: String, title: String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenAggregate: () -> Unit,
) {
    val session by repository.session.collectAsStateWithLifecycle()
    var state by remember { mutableStateOf(BrowseUiState()) }
    var reloadKey by remember { mutableStateOf(0) }

    LaunchedEffect(reloadKey, session?.serverUrl, session?.userId) {
        if (session == null) return@LaunchedEffect
        state = state.copy(loading = true, error = null)
        // Libraries, continue-watching and next-up load in parallel; a failing row only
        // blanks that row instead of the whole screen.
        runCatching {
            coroutineScope {
                val viewsDeferred = async { repository.views() }
                val resumeDeferred = async {
                    runCatching { repository.resume(limit = 16) }.getOrNull()
                }
                val nextUpDeferred = async {
                    runCatching { repository.nextUp(limit = 12) }.getOrNull()
                }
                val layout = runCatching { repository.homeLayout() }.getOrDefault(EmbyRepository.HomeLayout())
                Four(viewsDeferred.await(), resumeDeferred.await()?.items.orEmpty(), nextUpDeferred.await()?.items.orEmpty(), layout)
            }
        }.onSuccess { loaded ->
            val views = loaded.views
            val resume = loaded.resume
            val nextUp = loaded.nextUp
            // Next-up duplicates the series already shown in continue watching.
            val resumeSeries = resume.mapNotNull { it.seriesId }.toSet()
            val filteredNextUp = nextUp.filter { it.seriesId !in resumeSeries || it.seriesId == null }
            state = BrowseUiState(
                loading = false,
                resume = resume,
                nextUp = filteredNextUp,
                layout = loaded.layout,
                libraries = views,
            )
        }.onFailure {
            state = state.copy(loading = false, error = it.userMessage())
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "媒体库",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = session?.serverName ?: "Emby Server",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Filled.Search, contentDescription = "搜索", tint = MaterialTheme.colorScheme.onBackground)
                    }
                    IconButton(onClick = onOpenAggregate) {
                        Text("⧉", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.titleMedium)
                    }
                    IconButton(onClick = onOpenFavorites) {
                        Icon(Icons.Filled.FavoriteBorder, contentDescription = "收藏", tint = MaterialTheme.colorScheme.onBackground)
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "设置", tint = MaterialTheme.colorScheme.onBackground)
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
            PullToRefreshBox(
                isRefreshing = state.loading,
                onRefresh = { reloadKey++ },
                modifier = Modifier.fillMaxSize(),
            ) {
            when {
                state.loading -> LoadingState(label = "正在读取媒体库…")
                state.error != null -> ErrorState(state.error!!, onRetry = { reloadKey++ })
                else -> BrowseContent(state, repository, onOpenLibrary, onPlay)
            }
            }
        }
    }
}

@Composable
private fun BrowseContent(
    state: BrowseUiState,
    repository: EmbyRepository,
    onOpenLibrary: (id: String, title: String, type: String) -> Unit,
    onPlay: (id: String, title: String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
    ) {
        if (state.layout.showResume && state.resume.isNotEmpty()) {
            HeroBanner(state.resume.first(), repository) { item ->
                onPlay(item.id, item.name)
            }
            SectionHeader(title = "继续观看")
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.resume, key = { it.id }) { item ->
                    WideCard(
                        item = item,
                        imageUrl = repository.posterUrl(item, maxHeight = 360),
                        onClick = { onPlay(item.id, item.name) },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        if (state.layout.showNextUp && state.nextUp.isNotEmpty()) {
            SectionHeader(title = "接下来看")
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.nextUp, key = { it.id }) { item ->
                    WideCard(
                        item = item,
                        imageUrl = repository.posterUrl(item, maxHeight = 360),
                        onClick = { onPlay(item.id, item.name) },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        if (state.layout.showLibraries) SectionHeader(title = "我的媒体库")
        if (state.libraries.isEmpty()) {
            EmptyState("这个账号下还没有媒体库")
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.libraries.forEach { lib ->
                    LibraryTile(lib, repository) {
                        onOpenLibrary(lib.id, lib.name, lib.collectionType.orEmpty())
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBanner(item: EmbyItem, repository: EmbyRepository, onClick: (EmbyItem) -> Unit) {
    val imageUrl = repository.posterUrl(item, maxHeight = 720)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(22.dp)),
    ) {
        ArtPlaceholder(item, Modifier.fillMaxSize(), fontSize = 48.sp)
        if (imageUrl != null) {
            AsyncImage(
                model = imageUrl,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.3f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.85f),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(18.dp),
        ) {
            Text(
                text = "继续观看",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
            )
            Text(
                text = item.name,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { onClick(item) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                ),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("播放")
            }
        }
    }
}

@Composable
private fun LibraryTile(lib: EmbyItem, repository: EmbyRepository, onClick: () -> Unit) {
    val imageUrl = repository.posterUrl(lib, maxHeight = 320)
    val typeLabel = when (lib.collectionType) {
        "movies" -> "电影"
        "tvshows" -> "电视剧"
        "music" -> "音乐"
        "musicvideos" -> "MV"
        "boxsets" -> "合集"
        "homevideos" -> "家庭视频"
        else -> "媒体库"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(width = 130.dp, height = 96.dp)) {
            ArtPlaceholder(lib, Modifier.fillMaxSize(), fontSize = 34.sp)
            if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = lib.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(
                text = lib.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = typeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
