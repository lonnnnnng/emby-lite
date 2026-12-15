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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.key
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

internal fun playbackPositionLabel(positionTicks: Long): String {
    // long：Emby 以 100ns tick 保存播放进度，主按钮用用户熟悉的时钟格式定位续播点。
    val totalSeconds = positionTicks.coerceAtLeast(0L) / 10_000_000L
    val hours = totalSeconds / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(minutes, seconds)
}

internal fun mediaFileSizeLabel(bytes: Long): String {
    // long：Hills 的片源信息以 1024 进位并沿用 MB/GB 标签，保持 Emby 两端读数一致。
    val megabytes = bytes / (1_024.0 * 1_024)
    return if (megabytes >= 1_000) {
        String.format(Locale.US, "%.1f GB", megabytes / 1_000)
    } else {
        String.format(Locale.US, "%.1f MB", megabytes)
    }
}

internal fun mediaBitrateLabel(bitsPerSecond: Long): String {
    // long：码率按 1024² 换算，避免同一服务端片源在两个客户端显示不同数字。
    val megabitsPerSecond = bitsPerSecond / (1_024.0 * 1_024)
    return if (megabitsPerSecond >= 1) {
        String.format(Locale.US, "%.1f Mbps", megabitsPerSecond)
    } else {
        String.format(Locale.US, "%.0f Kbps", bitsPerSecond / 1_024.0)
    }
}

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

    fun hideFromResume(itemId: String) {
        viewModelScope.launch { runCatching { repository.hideFromResume(itemId) } }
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
                UiState(loading = false, item = item, children = children)
            }.onSuccess { loaded ->
                // long：先展示可播放的正片，附加内容和相似推荐独立返回，慢请求不阻塞选集。
                state.value = loaded
                launch {
                    val similar = runCatching { repository.similar(itemId, limit = 12) }.getOrNull()
                    state.value = state.value.copy(similar = similar?.items.orEmpty().distinctBy { it.id })
                }
                launch {
                    val extras = repository.attachments(itemId).filterNot { it.id.isNullOrBlank() }.distinctBy { it.id }
                    state.value = state.value.copy(attachments = extras)
                }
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
    preferredEpisodeId: String?,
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
                    preferredEpisodeId = preferredEpisodeId,
                    children = state.children,
                    similar = state.similar,
                    attachments = state.attachments,
                    repository = repository,
                    onBack = onBack,
                    onPlay = onPlay,
                    onOpenDetail = onOpenDetail,
                    onToggleFavorite = { vm.toggleFavorite() },
                    onTogglePlayed = { vm.togglePlayed() },
                    onHideFromResume = { id -> vm.hideFromResume(id) },
                    onOpenPerson = onOpenPerson,
                )
            }
        }
    }
}

@Composable
private fun DetailContent(
    item: EmbyItem,
    preferredEpisodeId: String?,
    children: List<EmbyItem>,
    similar: List<EmbyItem>,
    attachments: List<com.yellowgm.emby.data.MediaAttachment>,
    repository: EmbyRepository,
    onBack: () -> Unit,
    onPlay: (id: String, title: String) -> Unit,
    onOpenDetail: (id: String) -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit,
    onHideFromResume: (String) -> Unit,
    onOpenPerson: (String, String) -> Unit,
) {
    val episodic = item.type == "Series" || item.type == "Season"
    val seasons = remember(children, episodic) { if (episodic) groupSeasons(children) else emptyMap() }
    val initialTarget = remember(seasons, preferredEpisodeId) {
        selectPlayTarget(seasons.values.flatten(), preferredEpisodeId)
    }
    var season by rememberSaveable(item.id, preferredEpisodeId) {
        mutableStateOf(if (initialTarget != null) initialTarget.parentIndexNumber else seasons.keys.firstOrNull())
    }
    val visibleEpisodes = seasons[season].orEmpty()
    val target = when {
        item.isPlayable -> item
        episodic -> selectPlayTarget(visibleEpisodes, preferredEpisodeId)
        else -> selectPlayTarget(children)
    }
    var enrichedTarget by remember(item.id) { mutableStateOf<EmbyItem?>(null) }
    LaunchedEffect(target?.id) {
        enrichedTarget = null
        // long：剧集目录接口只取选集所需的轻量字段，详情页单独补取当前目标集的片源规格，避免整季传输媒体源清单。
        if (episodic && target?.type == "Episode" && target.mediaSources.isEmpty()) {
            enrichedTarget = try {
                repository.item(target.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                target
            }
        }
    }
    val actionTarget = enrichedTarget?.takeIf { it.id == target?.id } ?: target
    var showAll by rememberSaveable(item.id) { mutableStateOf(false) }
    val playChild: (EmbyItem) -> Unit = { child ->
        if (child.isPlayable) onPlay(child.id, child.name) else onOpenDetail(child.id)
    }

    LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
        item {
            DetailHeader(item, repository, onBack)
            DetailActions(
                item, actionTarget, seasons.size, onPlay, onTogglePlayed, onToggleFavorite, onHideFromResume,
            )
        }
        if (episodic && seasons.isNotEmpty()) {
            item {
                SeasonSelector(seasons.keys.toList(), season, visibleEpisodes.size, { season = it }, { showAll = true })
                key(season) {
                    if (visibleEpisodes.size == 1) {
                        // long：单集季仍沿用横滑选集的标准卡宽，避免它和多集季形成两套视觉密度。
                        EpisodeCard(visibleEpisodes.single(), repository, Modifier.padding(start = 16.dp).width(166.dp)) {
                            playChild(visibleEpisodes.single())
                        }
                    } else {
                        val first = visibleEpisodes.indexOfFirst { it.id == target?.id }.coerceAtLeast(0)
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            state = rememberLazyListState(initialFirstVisibleItemIndex = first),
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(visibleEpisodes, key = { it.id }) { child ->
                                EpisodeCard(child, repository, Modifier.width(166.dp)) { playChild(child) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        } else if (children.isNotEmpty()) {
            item { DetailHeading("内容") }
            items(children, key = { "child-${it.id}" }) { child ->
                ChildRow(item = child, onClick = { playChild(child) })
            }
        }

        if (item.people.isNotEmpty()) {
            item { DetailHeading("演员") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(item.people.distinctBy { it.id to it.name }.take(20)) { person ->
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
            item { DetailHeading("附加内容") }
            items(attachments, key = { "extra-${it.id}" }) { attachment ->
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
            item { DetailHeading("相似内容") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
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
    if (showAll && visibleEpisodes.isNotEmpty()) {
        EpisodeSheet(visibleEpisodes, season, repository, onDismiss = { showAll = false }) { child ->
            showAll = false
            playChild(child)
        }
    }
}

@Composable
private fun DetailHeading(title: String) {
    Text(
        title, Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun DetailHeader(item: EmbyItem, repository: EmbyRepository, onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val height = (LocalConfiguration.current.screenHeightDp.dp * 0.42f).coerceIn(200.dp, 480.dp)
    Box(Modifier.fillMaxWidth().height(height)) {
        ArtPlaceholder(item, Modifier.fillMaxSize(), fontSize = 48.sp)
        // long：详情页优先使用横向背景图铺满头图，与 Hills 的沉浸式详情构图一致；无背景图时仓库会回退主海报。
        val artwork = repository.previewImageUrl(item, maxHeight = 1200)
        if (artwork != null) {
            AsyncImage(
                model = artwork,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to colors.background.copy(alpha = 0.64f),
                    0.2f to Color.Transparent,
                    0.54f to Color.Transparent,
                    0.88f to colors.background.copy(alpha = 0.96f),
                    1f to colors.background,
                ),
            ),
        )
        IconButton(
            onClick = onBack,
            modifier = Modifier.statusBarsPadding().padding(start = 12.dp, top = 6.dp)
                .background(colors.surface.copy(alpha = 0.9f), CircleShape),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = colors.onSurface)
        }
        Text(
            item.name, modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 18.dp, vertical = 6.dp),
            style = MaterialTheme.typography.headlineSmall, color = colors.onBackground,
            textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailActions(
    item: EmbyItem,
    target: EmbyItem?,
    seasonCount: Int,
    onPlay: (String, String) -> Unit,
    onTogglePlayed: () -> Unit,
    onToggleFavorite: () -> Unit,
    onHideFromResume: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val metadata = buildList {
        item.communityRating?.takeIf { it > 0 }?.let { add("★ %.1f".format(it)) }
        item.officialRating?.takeIf { it.isNotBlank() }?.let { add(it) }
        item.productionYear?.let { add(if (item.status == "Continuing") "$it 至今" else "$it") }
        if (seasonCount > 0) add("共 $seasonCount 季")
        item.runTimeTicks?.let { add(formatRuntime(it / 10_000)) }
    }.filter { it.isNotBlank() }
    val source = target?.mediaSources?.firstOrNull()
    val video = source?.mediaStreams?.firstOrNull { it.type == "Video" }
    val specs = listOfNotNull(
        video?.height?.let { "${it}p" },
        video?.codec?.uppercase(),
        source?.size?.takeIf { it > 0 }?.let(::mediaFileSizeLabel),
        source?.bitrate?.takeIf { it > 0 }?.let(::mediaBitrateLabel),
        source?.container?.uppercase(),
    )
    Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        listOf(metadata, item.genres, specs).filter { it.isNotEmpty() }.forEach { parts ->
            Text(
                parts.joinToString("  ·  "), Modifier.padding(vertical = 2.dp),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { target?.let { onPlay(it.id, it.name) } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = target != null,
        ) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(22.dp))
            Spacer(Modifier.width(6.dp))
            val label = when {
                target == null -> "暂无可播放内容"
                (target.userData?.playbackPositionTicks ?: 0) > 0 -> "继续播放"
                else -> "播放"
            }
            val position = target?.userData?.playbackPositionTicks ?: 0L
            Text(buildString {
                append(label)
                target?.episodeLabel?.let { append(' '); append(it) }
                position.takeIf { it > 0 }?.let { append(" · "); append(playbackPositionLabel(it)) }
            })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val played = item.userData?.played == true
            val favorite = item.userData?.isFavorite == true
            IconButton(onClick = onTogglePlayed) {
                Icon(
                    if (played) Icons.Filled.CheckCircle else Icons.Filled.Check,
                    if (played) "标记未看" else "标记已看", tint = colors.onSurface,
                )
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    if (favorite) "取消收藏" else "收藏", tint = colors.onSurface,
                )
            }
            var moreExpanded by remember(item.id, target?.id) { mutableStateOf(false) }
            Box {
                IconButton(onClick = { moreExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, "更多操作", tint = colors.onSurface)
                }
                DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                    val hasResume = (target?.userData?.playbackPositionTicks ?: 0L) > 0L
                    DropdownMenuItem(
                        text = { Text("从继续观看移除") },
                        enabled = target != null && hasResume,
                        onClick = {
                            moreExpanded = false
                            target?.let { onHideFromResume(it.id) }
                        },
                    )
                }
            }
        }
        item.overview?.takeIf { it.isNotBlank() }?.let { overview ->
            var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
            var expandable by remember(overview) { mutableStateOf(false) }
            Text(
                overview,
                modifier = Modifier.fillMaxWidth().clickable(
                    enabled = expandable, onClickLabel = if (expanded) "收起简介" else "展开简介",
                ) { expanded = !expanded }.padding(vertical = 6.dp),
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                onTextLayout = { if (!expanded) expandable = it.hasVisualOverflow },
            )
        }
    }
}

@Composable
private fun SeasonSelector(
    seasons: List<Int?>,
    selected: Int?,
    count: Int,
    onSelect: (Int?) -> Unit,
    onShowAll: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (seasons.size == 1) {
            Text(
                seasonName(selected), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground,
            )
        } else {
            LazyRow(
                state = rememberLazyListState(initialFirstVisibleItemIndex = seasons.indexOf(selected).coerceAtLeast(0)),
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(seasons) { number ->
                    FilterChip(
                        selected = selected == number,
                        onClick = { onSelect(number) },
                        label = { Text(seasonName(number)) },
                        shape = CircleShape,
                    )
                }
            }
        }
        TextButton(onClick = onShowAll) { Text("全部 $count 集 ›") }
    }
}

private fun seasonName(number: Int?): String = when (number) {
    null -> "剧集"
    0 -> "特别篇"
    else -> "第 $number 季"
}

@Composable
private fun EpisodeCard(
    item: EmbyItem,
    repository: EmbyRepository,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(modifier.clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
            ArtPlaceholder(item, Modifier.fillMaxSize())
            repository.previewImageUrl(item, 300)?.let { url ->
                AsyncImage(
                    model = url, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
            }
            val tag = when {
                item.userData?.played == true -> "已看"
                item.runTimeTicks != null -> formatRuntime(item.runTimeTicks / 10_000)
                else -> ""
            }
            if (tag.isNotBlank()) {
                Text(
                    tag, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.62f), CircleShape)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall, color = Color.White,
                )
            }
            progressFraction(item)?.let { progress ->
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                    color = Color.White, trackColor = Color.Black.copy(alpha = 0.36f),
                )
            }
        }
        Text(
            listOfNotNull(item.indexNumber?.toString(), item.name).joinToString(" · "),
            modifier = Modifier.padding(top = 5.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpisodeSheet(
    episodes: List<EmbyItem>,
    season: Int?,
    repository: EmbyRepository,
    onDismiss: () -> Unit,
    onPlay: (EmbyItem) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        DetailHeading("${seasonName(season)} · 共 ${episodes.size} 集")
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 146.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(episodes, key = { it.id }) { child ->
                EpisodeCard(child, repository, Modifier.fillMaxWidth()) { onPlay(child) }
            }
        }
    }
}

@Composable
private fun ChildRow(item: EmbyItem, onClick: () -> Unit) {
    val fraction = progressFraction(item)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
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
