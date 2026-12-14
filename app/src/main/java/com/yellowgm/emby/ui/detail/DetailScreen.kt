package com.yellowgm.emby.ui.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.CircleShape
import com.yellowgm.emby.ui.common.PosterCard
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil3.compose.AsyncImage
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.UserItemData
import com.yellowgm.emby.ui.common.ArtPlaceholder
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.formatRuntime
import com.yellowgm.emby.ui.common.progressFraction
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.launch

class DetailViewModel(
    private val repository: EmbyRepository,
    private val itemId: String,
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val error: String? = null,
        val item: EmbyItem? = null,
        val children: List<EmbyItem> = emptyList(),
        val similar: List<EmbyItem> = emptyList(),
        val attachments: List<com.yellowgm.emby.data.MediaAttachment> = emptyList(),
        val playTarget: EmbyItem? = null,
    )

    private data class Fourth(
        val item: EmbyItem,
        val children: List<EmbyItem>,
        val similar: List<EmbyItem>,
        val attachments: List<com.yellowgm.emby.data.MediaAttachment>,
        val target: EmbyItem?,
    )

    private var state = mutableStateOf(UiState())
    val uiState: androidx.compose.runtime.State<UiState> get() = state

    init {
        load()
    }

    fun toggleFavorite() {
        val item = state.value.item ?: return
        val target = !(item.userData?.isFavorite ?: false)
        val optimistic = item.copy(
            userData = (item.userData ?: UserItemData()).copy(isFavorite = target),
        )
        state.value = state.value.copy(item = optimistic)
        viewModelScope.launch {
            runCatching { repository.setFavorite(item.id, target) }
                .onFailure {
                    state.value = state.value.copy(item = item)
                }
        }
    }

    fun togglePlayed() {
        val item = state.value.item ?: return
        val target = !(item.userData?.played ?: false)
        val optimistic = item.copy(
            userData = (item.userData ?: UserItemData()).copy(played = target),
        )
        state.value = state.value.copy(item = optimistic)
        viewModelScope.launch {
            runCatching { repository.setPlayed(item.id, target) }
                .onFailure { state.value = state.value.copy(item = item) }
        }
    }

    fun hideFromResume() {
        val item = state.value.item ?: return
        viewModelScope.launch { runCatching { repository.hideFromResume(item.id) } }
    }

    fun load() {
        state.value = state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching {
                val item = repository.item(itemId)
                val children = when (item.type) {
                    "Series" -> repository.episodes(item.id)
                    "Season" -> repository.items(
                        parentId = item.id,
                        limit = 300,
                        sortBy = "ParentIndexNumber,IndexNumber",
                    ).items
                    "BoxSet", "Folder", "CollectionFolder" -> repository.items(
                        parentId = item.id,
                        limit = 300,
                    ).items
                    else -> emptyList()
                }
                val similar = runCatching { repository.similar(item.id, limit = 12) }.getOrNull()?.items.orEmpty()
                val attachments = repository.attachments(item.id)
                val target = when {
                    item.isPlayable -> item
                    else -> {
                        val resume = children.firstOrNull { (it.userData?.playbackPositionTicks ?: 0) > 0 }
                        resume ?: children.firstOrNull { it.isPlayable }
                    }
                }
                Fourth(item, children, similar, attachments, target)
            }.onSuccess { loaded ->
                state.value = UiState(
                    loading = false,
                    item = loaded.item,
                    children = loaded.children,
                    similar = loaded.similar,
                    playTarget = loaded.target,
                )
            }.onFailure {
                state.value = state.value.copy(loading = false, error = it.userMessage())
            }
        }
    }
}

@Composable
fun DetailScreen(
    repository: EmbyRepository,
    itemId: String,
    onBack: () -> Unit,
    onOpenDetail: (id: String) -> Unit,
    onPlay: (id: String, title: String) -> Unit,
    onOpenPerson: (id: String, name: String) -> Unit = { _, _ -> },
) {
    val vm: DetailViewModel = viewModel(
        key = "detail-$itemId",
        factory = viewModelFactory { initializer { DetailViewModel(repository, itemId) } },
    )
    val state by vm.uiState

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        when {
            state.loading -> LoadingState(label = "正在读取详情…")
            state.error != null -> ErrorState(state.error!!, onRetry = { vm.load() })

            else -> {
                val item = state.item ?: return@Box
                DetailContent(
                    item = item,
                    children = state.children,
                    similar = state.similar,
                    attachments = state.attachments,
                    playTarget = state.playTarget,
                    repository = repository,
                    onBack = onBack,
                    onPlay = onPlay,
                    onOpenDetail = onOpenDetail,
                    onToggleFavorite = { vm.toggleFavorite() },
                    onTogglePlayed = { vm.togglePlayed() },
                    onOpenPerson = onOpenPerson,
                )
            }
        }
    }
}

@Composable
private fun DetailContent(
    item: EmbyItem,
    children: List<EmbyItem>,
    similar: List<EmbyItem>,
    attachments: List<com.yellowgm.emby.data.MediaAttachment>,
    playTarget: EmbyItem?,
    repository: EmbyRepository,
    onBack: () -> Unit,
    onPlay: (id: String, title: String) -> Unit,
    onOpenDetail: (id: String) -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit,
    onOpenPerson: (String, String) -> Unit,
) {
    val imageUrl = repository.posterUrl(item, maxHeight = 900)
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp),
            ) {
                ArtPlaceholder(item, Modifier.fillMaxSize(), fontSize = 56.sp)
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
                                0.45f to Color.Transparent,
                                1f to Color(0xFF08090C),
                            ),
                        ),
                )
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .padding(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.4f)),
                ) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                val favorite = item.userData?.isFavorite == true
                val played = item.userData?.played == true
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                ) {
                    IconButton(
                        onClick = onTogglePlayed,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.4f)),
                    ) {
                        Icon(
                            imageVector = if (played) Icons.Filled.CheckCircle else Icons.Filled.Check,
                            contentDescription = if (played) "标记未看" else "标记已看",
                            tint = if (played) MaterialTheme.colorScheme.secondary else Color.White,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.4f)),
                    ) {
                        Icon(
                            imageVector = if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = if (favorite) "取消收藏" else "收藏",
                            tint = if (favorite) Color(0xFFFF6B8A) else Color.White,
                        )
                    }
                }
            }
        }

        item {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(6.dp))
                val meta = buildList {
                    item.productionYear?.let { add(it.toString()) }
                    item.runTimeTicks?.let { add(formatRuntime(it / 10_000)) }
                    if (children.isNotEmpty()) add("${children.size} 集")
                }.filter { it.isNotBlank() }
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (!item.overview.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = item.overview.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(18.dp))
                val label = if ((playTarget?.userData?.playbackPositionTicks ?: 0) > 0) "继续播放" else "播放"
                Button(
                    onClick = { playTarget?.let { onPlay(it.id, it.name) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    enabled = playTarget != null,
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(label, fontSize = 16.sp)
                }
                Spacer(Modifier.height(20.dp))
            }
        }

        if (children.isNotEmpty()) {
            item {
                Text(
                    text = if (item.type == "BoxSet" || item.type == "Folder") "内容" else "剧集",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            items(children, key = { it.id }) { child ->
                ChildRow(
                    item = child,
                    onClick = {
                        if (child.isPlayable) {
                            onPlay(child.id, child.name)
                        } else {
                            onOpenDetail(child.id)
                        }
                    },
                )
            }
        }

        if (item.people.isNotEmpty()) {
            item {
                Text(
                    text = "演员",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            item {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(item.people.take(20), key = { "${it.id}-${it.name}" }) { person ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(84.dp)
                                .clickable(enabled = person.id != null) {
                                    person.id?.let { onOpenPerson(it, person.name ?: "") }
                                },
                        ) {
                            val avatar = person.id?.let { repository.personImageUrl(it, person.primaryImageTag) }
                            if (avatar != null) {
                                AsyncImage(
                                    model = avatar,
                                    contentDescription = person.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = (person.name ?: "?").take(1),
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = person.name.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                            person.role?.takeIf { it.isNotBlank() }?.let { role ->
                                Text(
                                    text = role,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (attachments.isNotEmpty()) {
            item {
                Text(
                    text = "附加内容",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            items(attachments, key = { it.id ?: it.name.orEmpty() }) { attachment ->
                ChildRow(
                    item = EmbyItem(
                        id = attachment.id.orEmpty(),
                        name = attachment.name ?: "附加内容",
                        type = attachment.type ?: "Video",
                    ),
                    onClick = { attachment.id?.let { onPlay(it, attachment.name ?: "附加内容") } },
                )
            }
        }

        if (similar.isNotEmpty()) {
            item {
                Text(
                    text = "相似内容",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            item {
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(similar, key = { it.id }) { entry ->
                        PosterCard(
                            item = entry,
                            posterUrl = repository.posterUrl(entry, maxHeight = 360),
                            onClick = { onOpenDetail(entry.id) },
                            modifier = Modifier.width(120.dp),
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(28.dp)) }
    }
}

@Composable
private fun ChildRow(item: EmbyItem, onClick: () -> Unit) {
    val fraction = progressFraction(item)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            ArtPlaceholder(item, Modifier.fillMaxSize(), fontSize = 20.sp)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item.episodeLabel?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                item.runTimeTicks?.let {
                    Text(
                        text = formatRuntime(it / 10_000),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (fraction != null) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier
                        .fillMaxWidth(0.7f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
        if (item.type == "Season" || item.type == "BoxSet") {
            Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 22.sp)
        }
    }
}

@Composable
private fun LoadingBox() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
    }
}
