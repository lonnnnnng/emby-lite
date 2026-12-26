package com.yellowgm.emby.ui.detail

import android.content.Intent
import android.net.Uri

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.key
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.yellowgm.emby.ui.common.LoadingIndicator
import com.yellowgm.emby.ui.common.LoadingArtwork
import com.yellowgm.emby.ui.common.ImageSkeleton
import com.yellowgm.emby.ui.common.MediaCover
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.EmbyException
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.TrackOption
import com.yellowgm.emby.data.Session
import com.yellowgm.emby.data.UserItemData
import com.yellowgm.emby.data.preferredVersion
import com.yellowgm.emby.data.preferredLanguageTrack
import com.yellowgm.emby.data.mediaResolutionLabel
import com.yellowgm.emby.data.toTrackOption
import com.yellowgm.emby.data.versionLabel
import com.yellowgm.emby.data.isEmbeddedPgs
import com.yellowgm.emby.ui.common.ArtworkTitle
import com.yellowgm.emby.ui.common.ArtworkHero
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.artworkBackdrop
import com.yellowgm.emby.ui.common.ArtworkPageBackground
import com.yellowgm.emby.ui.theme.BackgroundStyle
import com.yellowgm.emby.ui.theme.AppTextStyles
import com.yellowgm.emby.ui.theme.LocalAppearance
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.ui.common.formatRuntime
import com.yellowgm.emby.ui.common.progressFraction
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
    // long：片源大小从 MB 升级到 GB 时继续使用 1024 进位，避免版本列表在单位切换处偏大。
    val megabytes = bytes / (1_024.0 * 1_024)
    return if (megabytes >= 1_024) {
        String.format(Locale.US, "%.1f GB", megabytes / 1_024)
    } else {
        String.format(Locale.US, "%.1f MB", megabytes)
    }
}

internal fun mediaBitrateLabel(bitsPerSecond: Long): String {
    // long：码率按 1024 换算并固定一位小数，与片源菜单的精度保持一致。
    val megabitsPerSecond = bitsPerSecond / (1_024.0 * 1_024)
    return if (megabitsPerSecond >= 1) {
        String.format(Locale.US, "%.1f Mbps", megabitsPerSecond)
    } else {
        String.format(Locale.US, "%.1f Kbps", bitsPerSecond / 1_024.0)
    }
}

private data class DetailPlaybackDisplaySnapshot(
    val target: EmbyItem?,
    val sources: List<MediaSource>,
    val source: MediaSource?,
    val audioTracks: List<TrackOption>,
    val selectedAudioIndex: Int?,
    val subtitleTracks: List<TrackOption>,
    val selectedSubtitleIndex: Int?,
)

internal class DetailViewModel(
    private val repository: EmbyRepository,
    private val itemId: String,
    private val preferredEpisodeId: String?,
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val error: String? = null,
        val item: EmbyItem? = null,
        val children: List<EmbyItem> = emptyList(),
        val seasons: List<DetailSeason> = emptyList(),
        val selectedSeason: DetailSeason? = null,
        val initialEpisodeId: String? = null,
        val episodesLoading: Boolean = false,
        val episodesError: String? = null,
        val similar: List<EmbyItem> = emptyList(),
        val collections: List<EmbyItem> = emptyList(),
        val attachments: List<com.yellowgm.emby.data.MediaAttachment> = emptyList(),
        val pendingActions: Set<DetailAction> = emptySet(),
        val hiddenResumeItemIds: Set<String> = emptySet(),
        val notice: String? = null,
    )

    enum class DetailAction { FAVORITE, PLAYED, HIDE_RESUME }

    private var state = mutableStateOf(UiState())
    private val seasonCache = mutableMapOf<String, List<EmbyItem>>()
    private var detailJob: Job? = null
    private var seasonJob: Job? = null
    private var seasonRequest = 0
    val uiState: androidx.compose.runtime.State<UiState> get() = state
    var artworkTone by mutableStateOf<Pair<String, Color?>?>(null)
        private set

    fun updateArtworkTone(url: String, tone: Color?) {
        // long：详情返回时保留滚动位置，已滑出屏幕的头图也应继续为当前页面提供底色。
        artworkTone = url to tone
    }

    init {
        load()
    }

    fun toggleFavorite() {
        if (DetailAction.FAVORITE in state.value.pendingActions) return
        val item = state.value.item ?: return
        val target = !(item.userData?.isFavorite ?: false)
        val optimistic = item.copy(
            userData = (item.userData ?: UserItemData()).copy(isFavorite = target),
        )
        state.value = state.value.copy(
            item = optimistic,
            notice = null,
            pendingActions = state.value.pendingActions + DetailAction.FAVORITE,
        )
        viewModelScope.launch {
            try {
                repository.setFavorite(item.id, target)
                state.value = state.value.copy(
                    pendingActions = state.value.pendingActions - DetailAction.FAVORITE,
                    notice = if (target) "已收藏" else "已取消收藏",
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val current = state.value.item
                // long：回滚时只还原收藏字段，避免并行完成的已看操作被旧快照覆盖。
                state.value = state.value.copy(
                    item = current?.copy(
                        userData = (current.userData ?: UserItemData()).copy(
                            isFavorite = item.userData?.isFavorite ?: false,
                        ),
                    ),
                    pendingActions = state.value.pendingActions - DetailAction.FAVORITE,
                    notice = "收藏操作失败：${error.userMessage()}",
                )
            }
        }
    }

    fun togglePlayed() {
        if (DetailAction.PLAYED in state.value.pendingActions) return
        val item = state.value.item ?: return
        val target = !(item.userData?.played ?: false)
        val optimistic = item.copy(
            userData = (item.userData ?: UserItemData()).copy(played = target),
        )
        state.value = state.value.copy(
            item = optimistic,
            notice = null,
            pendingActions = state.value.pendingActions + DetailAction.PLAYED,
        )
        viewModelScope.launch {
            try {
                repository.setPlayed(item.id, target)
                state.value = state.value.copy(
                    pendingActions = state.value.pendingActions - DetailAction.PLAYED,
                    notice = if (target) "已标记为看过" else "已标记为未看",
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val current = state.value.item
                // long：已看操作失败只恢复该状态，不覆盖用户同时修改的收藏结果。
                state.value = state.value.copy(
                    item = current?.copy(
                        userData = (current.userData ?: UserItemData()).copy(
                            played = item.userData?.played ?: false,
                        ),
                    ),
                    pendingActions = state.value.pendingActions - DetailAction.PLAYED,
                    notice = "已看状态更新失败：${error.userMessage()}",
                )
            }
        }
    }

    fun hideFromResume(itemId: String) {
        if (DetailAction.HIDE_RESUME in state.value.pendingActions) return
        state.value = state.value.copy(
            notice = null,
            pendingActions = state.value.pendingActions + DetailAction.HIDE_RESUME,
        )
        viewModelScope.launch {
            try {
                repository.hideFromResume(itemId)
                state.value = state.value.copy(
                    pendingActions = state.value.pendingActions - DetailAction.HIDE_RESUME,
                    hiddenResumeItemIds = state.value.hiddenResumeItemIds + itemId,
                    notice = "已从继续观看移除",
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state.value = state.value.copy(
                    pendingActions = state.value.pendingActions - DetailAction.HIDE_RESUME,
                    notice = "移除续播失败：${error.userMessage()}",
                )
            }
        }
    }

    fun clearNotice() {
        state.value = state.value.copy(notice = null)
    }

    fun notify(message: String) {
        state.value = state.value.copy(notice = message)
    }

    fun reloadEditedItem(changedId: String, owner: Session) {
        viewModelScope.launch {
            val updated = optional { repository.item(changedId, owner) } ?: return@launch
            if (repository.session.value != owner) return@launch
            val current = state.value
            if (changedId == itemId) {
                // long：后台补读保留用户刚改动的收藏和观看状态，也保留当前选季及滚动位置。
                state.value = current.copy(item = updated.copy(userData = current.item?.userData ?: updated.userData))
            } else {
                // long：单集资料变化同时更新当前卡片和季缓存，切换季再回来仍显示最新资料及媒体版本。
                seasonCache.replaceAll { _, episodes -> episodes.map { if (it.id == changedId) updated else it } }
                state.value = current.copy(children = current.children.map { if (it.id == changedId) updated else it })
            }
        }
    }

    fun load() {
        detailJob?.cancel()
        seasonJob?.cancel()
        seasonCache.clear()
        state.value = state.value.copy(loading = true, error = null)
        detailJob = viewModelScope.launch {
            try {
                val session = repository.requireSession()
                // long：条目读取不必等待相似内容和附加媒体，三个已知路径先并发请求缩短详情首屏等待。
                launch {
                    val similar = optional { repository.similar(itemId, limit = 20) }
                    state.value = state.value.copy(similar = similar?.items.orEmpty().distinctBy { it.id })
                }
                launch {
                    val extras = optional { repository.attachments(itemId) }
                    state.value = state.value.copy(
                        attachments = extras.orEmpty().filterNot { it.id.isNullOrBlank() }.distinctBy { it.id },
                    )
                }
                val item = repository.item(itemId, session)
                if (item.type == "Movie" || item.type == "Series") launch {
                    val collections = optional { repository.boxSetsContaining(itemId) }
                    // long：合集归属只对电影和整剧显示，避免对每集都重复扫描合集关系。
                    state.value = state.value.copy(collections = collections.orEmpty().distinctBy { it.id })
                }
                val children = when (item.type) {
                    "Season" -> repository.allItems(
                        parentId = item.id,
                        session = session,
                        sortBy = "ParentIndexNumber,IndexNumber",
                    )
                    "BoxSet", "Folder", "CollectionFolder" -> repository.allItems(
                        parentId = item.id,
                        session = session,
                        limit = EmbyRepository.PAGE_SIZE,
                    )
                    else -> emptyList()
                }
                state.value = state.value.copy(
                    loading = false,
                    error = null,
                    item = item,
                    children = children,
                    seasons = emptyList(),
                    selectedSeason = null,
                    initialEpisodeId = null,
                    episodesLoading = item.type == "Series",
                    episodesError = null,
                )
                // long：头图和简介先展示，选集加载失败仍可浏览详情和独立返回的推荐。
                if (item.type == "Series") launch { loadSeasonDirectory(session) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state.value = state.value.copy(loading = false, error = failure.userMessage())
            }
        }
    }

    fun selectSeason(season: DetailSeason) {
        if (season == state.value.selectedSeason && state.value.episodesError == null) return
        seasonJob?.cancel()
        seasonJob = viewModelScope.launch { loadSeason(season, repository.requireSession()) }
    }

    fun retryEpisodes() {
        val selected = state.value.selectedSeason
        if (selected != null) {
            selectSeason(selected)
        } else {
            seasonJob?.cancel()
            seasonJob = viewModelScope.launch { loadSeasonDirectory(repository.requireSession()) }
        }
    }

    private suspend fun loadSeasonDirectory(session: Session) {
        state.value = state.value.copy(episodesLoading = true, episodesError = null)
        try {
            val (seasons, selection, targetCouldNotBeLocated) = coroutineScope {
                val directory = async {
                    try {
                        detailSeasons(repository.seasons(itemId, session))
                    } catch (error: EmbyException) {
                        if (error.code !in setOf(400, 404, 405, 501)) throw error
                        emptyList()
                    }
                }
                val requested = async {
                    preferredEpisodeId?.let { id -> optional { repository.item(id, session) } }
                        ?.takeIf { it.isPlayable && (it.seriesId.isNullOrBlank() || it.seriesId == itemId) }
                }
                val entries = directory.await()
                var selected: Pair<DetailSeason, EmbyItem>? = null
                var targetFound = false
                if (entries.isNotEmpty()) {
                    // long：只有媒体元数据全缺失时才逐季核对分集 ID，避免把续播集静默落到第一季。
                    suspend fun locate(candidate: EmbyItem?) {
                        if (candidate == null || selected != null) return
                        targetFound = true
                        findSeasonForEpisode(entries, candidate, session)?.let { selected = it to candidate }
                    }
                    locate(requested.await())
                    if (selected == null) locate(optional { repository.resumableEpisode(itemId, session) })
                    if (selected == null) locate(optional { repository.nextSeriesEpisode(itemId, session) }
                        ?.takeIf { it.seriesId.isNullOrBlank() || it.seriesId == itemId })
                }
                Triple(entries, selected, targetFound && selected == null)
            }
            if (seasons.isEmpty()) {
                // long：旧服务没有季目录时保留以整剧分集重建选集的入口。
                loadLegacySeasons(session)
                return
            }
            val (matchedSeason, start) = selection ?: (null to null)
            val selectedSeason = initialSeriesSeason(seasons, matchedSeason, targetCouldNotBeLocated)
            if (selectedSeason == null) {
                state.value = state.value.copy(
                    seasons = seasons,
                    selectedSeason = null,
                    initialEpisodeId = null,
                    episodesLoading = false,
                    episodesError = "无法自动定位续播分集所属的季，请手动选择季",
                )
                return
            }
            state.value = state.value.copy(seasons = seasons, initialEpisodeId = start?.id)
            loadSeason(selectedSeason, session)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            state.value = state.value.copy(episodesLoading = false, episodesError = failure.userMessage())
        }
    }

    private suspend fun loadLegacySeasons(session: Session) {
        val groups = groupLegacySeasons(repository.episodes(itemId, session = session))
        val seasons = groups.map { group ->
            seasonCache[group.id] = group.episodes
            DetailSeason(group.id, group.number, seasonName(group.number), group.episodes.size,
                group.episodes.mapTo(linkedSetOf(), EmbyItem::id))
        }
        val target = selectPlayTarget(groups.flatMap(LegacySeasonGroup::episodes), preferredEpisodeId)
        val selected = seasonForEpisode(seasons, target) ?: if (target == null) seasons.firstOrNull() else null
        state.value = state.value.copy(seasons = seasons, selectedSeason = selected, initialEpisodeId = target?.id,
            children = seasonCache[selected?.id].orEmpty(), episodesLoading = false)
    }

    private suspend fun findSeasonForEpisode(
        seasons: List<DetailSeason>,
        episode: EmbyItem,
        session: Session,
    ): DetailSeason? {
        seasonForEpisode(seasons, episode)?.let { return it }
        for (season in seasons) {
            val episodes = seasonCache[season.id] ?: repository.episodes(itemId, season.id, session)
                .also { seasonCache[season.id] = it }
            if (episodes.any { it.id == episode.id }) return season
        }
        return null
    }

    private suspend fun loadSeason(season: DetailSeason, session: Session) {
        val request = ++seasonRequest
        state.value = state.value.copy(selectedSeason = season, children = emptyList(), episodesLoading = true, episodesError = null)
        try {
            val episodes = seasonCache[season.id] ?: repository.episodes(itemId, season.id, session)
                .sortedBy { it.indexNumber ?: Int.MAX_VALUE }.also { seasonCache[season.id] = it }
            // long：初始季仍在取数时允许切季，迟到的分集只进入缓存，不能替换用户当前所选的季。
            if (request == seasonRequest) state.value = state.value.copy(children = episodes, episodesLoading = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (request == seasonRequest) state.value = state.value.copy(episodesLoading = false, episodesError = failure.userMessage())
        }
    }

    private suspend fun <T> optional(request: suspend () -> T): T? = try {
        request()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

@Composable
fun DetailScreen(
    repository: EmbyRepository,
    itemId: String,
    preferredEpisodeId: String?,
    onBack: () -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
    onPlay: (id: String, title: String, sourceId: String?, restart: Boolean, audioIndex: Int?, subtitleIndex: Int?, audioDisabled: Boolean, subtitleDisabled: Boolean) -> Unit,
    onOpenPerson: (id: String, name: String, primaryImageTag: String?) -> Unit = { _, _, _ -> },
    onOpenCrossServer: (suspend (String, EmbyItem) -> Boolean)? = null,
    onDownload: ((EmbyItem, MediaSource?) -> Unit)? = null,
    onDownloadSeason: ((String, String, List<EmbyItem>) -> Unit)? = null,
) {
    val vm: DetailViewModel = viewModel(
        key = "detail-$itemId-$preferredEpisodeId",
        factory = viewModelFactory { initializer { DetailViewModel(repository, itemId, preferredEpisodeId) } },
    )
    val state by vm.uiState
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.notice) {
        val notice = state.notice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(notice)
        vm.clearNotice()
    }

    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        when {
            state.loading -> LoadingState(Modifier.fillMaxSize())
            state.error != null -> ErrorState(state.error!!, onRetry = { vm.load() })

            else -> {
                val item = state.item ?: return@Box
                DetailContent(
                    item = item,
                    preferredEpisodeId = state.initialEpisodeId ?: preferredEpisodeId,
                    children = state.children,
                    seriesSeasons = state.seasons,
                    selectedSeriesSeason = state.selectedSeason,
                    episodesLoading = state.episodesLoading,
                    episodesError = state.episodesError,
                    onSelectSeriesSeason = vm::selectSeason,
                    onRetryEpisodes = vm::retryEpisodes,
                    similar = state.similar,
                    collections = state.collections,
                    attachments = state.attachments,
                    pendingActions = state.pendingActions,
                    hiddenResumeItemIds = state.hiddenResumeItemIds,
                    repository = repository,
                    onBack = onBack,
                    onPlay = onPlay,
                    onOpenDetail = onOpenDetail,
                    onToggleFavorite = { vm.toggleFavorite() },
                    onTogglePlayed = { vm.togglePlayed() },
                    onHideFromResume = vm::hideFromResume,
                    onOpenCrossServer = onOpenCrossServer,
                    onNotice = vm::notify,
                    onEditedItem = vm::reloadEditedItem,
                    onDeletedEpisode = vm::load,
                    onOpenPerson = onOpenPerson,
                    onDownload = onDownload,
                    onDownloadSeason = onDownloadSeason,
                    savedArtworkTone = vm.artworkTone,
                    onArtworkTone = vm::updateArtworkTone,
                )
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }
}

@Composable
private fun DetailContent(
    item: EmbyItem,
    preferredEpisodeId: String?,
    children: List<EmbyItem>,
    seriesSeasons: List<DetailSeason>,
    selectedSeriesSeason: DetailSeason?,
    episodesLoading: Boolean,
    episodesError: String?,
    onSelectSeriesSeason: (DetailSeason) -> Unit,
    onRetryEpisodes: () -> Unit,
    similar: List<EmbyItem>,
    collections: List<EmbyItem>,
    attachments: List<com.yellowgm.emby.data.MediaAttachment>,
    pendingActions: Set<DetailViewModel.DetailAction>,
    hiddenResumeItemIds: Set<String>,
    repository: EmbyRepository,
    onBack: () -> Unit,
    onPlay: (id: String, title: String, sourceId: String?, restart: Boolean, audioIndex: Int?, subtitleIndex: Int?, audioDisabled: Boolean, subtitleDisabled: Boolean) -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlayed: () -> Unit,
    onHideFromResume: (String) -> Unit,
    onOpenCrossServer: (suspend (String, EmbyItem) -> Boolean)?,
    onNotice: (String) -> Unit,
    onEditedItem: (String, Session) -> Unit,
    onDeletedEpisode: () -> Unit,
    onOpenPerson: (String, String, String?) -> Unit,
    onDownload: ((EmbyItem, MediaSource?) -> Unit)?,
    onDownloadSeason: ((String, String, List<EmbyItem>) -> Unit)?,
    savedArtworkTone: Pair<String, Color?>?,
    onArtworkTone: (String, Color?) -> Unit,
) {
    val context = LocalContext.current
    val media by repository.mediaPreferences.collectAsStateWithLifecycle()
    val playback by repository.playbackPrefs.collectAsStateWithLifecycle()
    // long：详情使用同一张头图决定整页底色，滑过选集、相册和媒体信息时仍保持一致。
    val defaultArtwork = if (media.detailUsePoster) {
        repository.posterUrl(item, maxHeight = 1200) ?: repository.previewImageUrl(item, maxHeight = 1200)
    } else repository.previewImageUrl(item, maxHeight = 1200)
    val episodeArtwork = if (item.type == "Episode") rememberEpisodeArtwork(item, repository, media) else null
    val artwork = if (episodeArtwork != null) episodeArtwork.url else defaultArtwork
    val titleLogo = if (media.preferTitleLogo) repository.logoUrl(item) else null
    val backdrop = artworkBackdrop(savedArtworkTone?.takeIf { it.first == artwork }?.second)
    val episodic = item.type == "Series" || item.type == "Season"
    val seasons = if (item.type == "Series") seriesSeasons else if (item.type == "Season") {
        listOf(DetailSeason(item.id, item.indexNumber, item.name, children.size))
    } else emptyList()
    val season = if (item.type == "Series") selectedSeriesSeason else seasons.firstOrNull()
    var selectedEpisodeId by rememberSaveable(item.id, season?.id, preferredEpisodeId) { mutableStateOf<String?>(null) }
    val visibleEpisodes = if (episodic) children else emptyList()
    var episodeDisplayMode by rememberSaveable(item.id) { mutableStateOf(EpisodeDisplayMode.STRIP) }
    val target = when {
        item.isPlayable -> item
        episodic -> visibleEpisodes.firstOrNull { it.id == selectedEpisodeId }
            ?: selectPlayTarget(visibleEpisodes, preferredEpisodeId)
        else -> selectPlayTarget(children)
    }
    var enrichedTarget by remember(item.id, target?.id) { mutableStateOf<EmbyItem?>(null) }
    var sourceDetailsUnavailable by remember(item.id, target?.id) { mutableStateOf(false) }
    LaunchedEffect(item.id, target?.id) {
        // long：剧集目录接口只取选集所需的轻量字段，详情页单独补取当前目标集的片源规格，避免整季传输媒体源清单。
        val selectedTarget = target
        if (episodic && selectedTarget?.type == "Episode" && selectedTarget.mediaSources.isEmpty()) {
            try {
                val fullTarget = repository.item(selectedTarget.id)
                enrichedTarget = fullTarget
                // long：接口成功但未返回媒体源时也结束骨架态，避免规格行永久显示为加载中。
                sourceDetailsUnavailable = fullTarget.mediaSources.isEmpty()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                sourceDetailsUnavailable = true
            }
        }
    }
    val actionTarget = target?.takeIf { it.mediaSources.isNotEmpty() }
        ?: enrichedTarget?.takeIf { it.id == target?.id } ?: target
    val detailGallery = if (media.hideDetailGallery) emptyList() else repository.detailGalleryImages(item)
    val studios = remember(item.studios) {
        item.studios.mapNotNull { it.name?.takeIf(String::isNotBlank) }.distinct()
    }
    val externalLinks = remember(item.externalUrls, item.providerIds, item.type) {
        buildExternalLinks(item.externalUrls, item.providerIds, item.type)
    }
    val sources = actionTarget?.mediaSources.orEmpty()
    var selectedSourceId by rememberSaveable(actionTarget?.id) { mutableStateOf<String?>(null) }
    val mediaSource = sources.firstOrNull { selectedSourceId != null && it.id == selectedSourceId }
        ?: sources.preferredVersion(playback.options.versionPreference)
    val audioTracks = remember(mediaSource?.id, mediaSource?.mediaStreams) {
        mediaSource?.mediaStreams.orEmpty().filter { it.type.equals("Audio", true) }
            .mapIndexed { index, stream -> stream.toTrackOption(index + 1) }
    }
    val forceTranscode = repository.shouldForceTranscode()
    val subtitleTracks = remember(mediaSource?.id, mediaSource?.mediaStreams, forceTranscode) {
        mediaSource?.mediaStreams.orEmpty().filter { it.type.equals("Subtitle", true) }
            .mapIndexed { index, stream -> stream.toTrackOption(index + 1) }
            .filter { it.isText || it.isEmbeddedPgs(mediaSource?.container, forceTranscode, false) }
    }
    // long：音轨和字幕随片源各自索引，切换版本时重新按语言偏好选轨，避免把旧索引套到新文件。
    var selectedAudioIndex by rememberSaveable(actionTarget?.id, mediaSource?.id) {
        mutableStateOf(preferredLanguageTrack(audioTracks, playback.audioLanguage, TrackOption::language)?.index
            ?: audioTracks.firstOrNull { it.isDefault }?.index ?: audioTracks.firstOrNull()?.index)
    }
    var selectedSubtitleIndex by rememberSaveable(actionTarget?.id, mediaSource?.id) {
        mutableStateOf(detailDefaultSubtitleIndex(subtitleTracks, playback.subtitleLanguage,
            mediaSource?.defaultSubtitleStreamIndex))
    }
    var selectedAudioDisabled by rememberSaveable(actionTarget?.id, mediaSource?.id) { mutableStateOf(false) }
    var selectedSubtitleDisabled by rememberSaveable(actionTarget?.id, mediaSource?.id) { mutableStateOf(false) }
    val sourceSpecificationsLoading = episodic && (
        episodesLoading || target?.type == "Episode" && target.mediaSources.isEmpty() &&
            enrichedTarget?.id != target.id && !sourceDetailsUnavailable
        )
    val currentPlaybackDisplay = DetailPlaybackDisplaySnapshot(
        target = actionTarget,
        sources = sources,
        source = mediaSource,
        audioTracks = audioTracks,
        selectedAudioIndex = selectedAudioIndex,
        subtitleTracks = subtitleTracks,
        selectedSubtitleIndex = selectedSubtitleIndex,
    )
    var lastReadyPlaybackDisplay by remember(item.id) {
        mutableStateOf<DetailPlaybackDisplaySnapshot?>(null)
    }
    val playbackDisplay = if (sourceSpecificationsLoading) {
        lastReadyPlaybackDisplay ?: currentPlaybackDisplay
    } else currentPlaybackDisplay
    // long：新集补取片源期间保留上一集已完整显示的规格和轨道文案，避免控件整块消失再重新排版。
    SideEffect {
        if (!sourceSpecificationsLoading && lastReadyPlaybackDisplay != currentPlaybackDisplay) {
            lastReadyPlaybackDisplay = currentPlaybackDisplay
        }
    }
    val playTarget: (String, String) -> Unit = { id, title ->
        onPlay(
            // long：轨道索引属于当前片源，即使未手动切换版本也要固定源 ID，避免播放协商改选另一个文件。
            id, title, mediaSource?.id?.takeIf { id == actionTarget?.id }, false,
            selectedAudioIndex.takeIf { id == actionTarget?.id },
            selectedSubtitleIndex.takeIf { id == actionTarget?.id },
            selectedAudioDisabled && id == actionTarget?.id,
            selectedSubtitleDisabled && id == actionTarget?.id,
        )
    }
    var menu by remember(item.id) { mutableStateOf<DetailMenuTarget?>(null) }
    var cast by remember(item.id) { mutableStateOf<DetailCastSession?>(null) }
    menu?.let { selection ->
        DetailMenuFlow(
            repository = repository,
            selection = selection,
            onDismiss = { menu = null },
            onRestart = { media, source ->
                val sameSelection = media.id == actionTarget?.id && source?.id == mediaSource?.id
                // long：从头播放仅改变起播位置，当前片源的音轨、字幕和关闭选择仍需保留。
                onPlay(media.id, media.name, source?.id, true,
                    selectedAudioIndex.takeIf { sameSelection }, selectedSubtitleIndex.takeIf { sameSelection },
                    selectedAudioDisabled && sameSelection, selectedSubtitleDisabled && sameSelection)
            },
            onDownload = onDownload,
            onOpenCrossServer = onOpenCrossServer,
            onHideFromResume = onHideFromResume,
            onNotice = onNotice,
            onEdited = { changed -> onEditedItem(changed.id, selection.owner) },
            onDeleted = { deleted -> if (deleted.id == item.id) onBack() else onDeletedEpisode() },
            cast = cast,
            onCastChanged = { cast = it },
            onPlayLocally = { media, source ->
                val sameSelection = media.id == actionTarget?.id && source?.id == mediaSource?.id
                // long：投屏失败回本机时沿用当前版本和轨道选择，避免用户回到详情页后再次配置。
                onPlay(
                    media.id,
                    media.name,
                    source?.id,
                    false,
                    selectedAudioIndex.takeIf { sameSelection },
                    selectedSubtitleIndex.takeIf { sameSelection },
                    selectedAudioDisabled && sameSelection,
                    selectedSubtitleDisabled && sameSelection,
                )
            },
        )
    }
    var selectedGalleryIndex by rememberSaveable(item.id) { mutableStateOf<Int?>(null) }
    var selectedEpisodeOverview by remember(item.id) { mutableStateOf<EmbyItem?>(null) }

    val detailListState = rememberLazyListState()
    val artworkBackground = LocalAppearance.current.background == BackgroundStyle.ARTWORK
    ArtworkPageBackground(artwork)
    LazyColumn(
        modifier = Modifier.fillMaxSize()
            .then(if (artworkBackground) Modifier else Modifier.background(backdrop.brush))
            .navigationBarsPadding(),
        state = detailListState,
    ) {
        item {
            DetailHeader(item, artwork, titleLogo,
                onTone = { tone -> if (artwork != null) onArtworkTone(artwork, tone) },
                onUnavailable = { episodeArtwork?.unavailable(it) })
            DetailActions(
                item, actionTarget, playbackDisplay.source, seasons.size, playTarget, onTogglePlayed, onToggleFavorite,
                // long：合集本身只负责浏览子项，避免从合集页直接启动某个子项播放。
                showPlayButton = item.type != "BoxSet",
                choiceSources = playbackDisplay.sources,
                choiceSelectionEnabled = !sourceSpecificationsLoading,
                displayTarget = playbackDisplay.target ?: actionTarget,
                episodeTitleTarget = actionTarget ?: playbackDisplay.target,
                showCurrentVersionAndTracks = media.showCurrentVersionAndTracks,
                audioTracks = playbackDisplay.audioTracks,
                selectedAudioIndex = playbackDisplay.selectedAudioIndex,
                onSelectAudio = {
                    selectedAudioIndex = it
                    selectedAudioDisabled = it == null
                },
                subtitleTracks = playbackDisplay.subtitleTracks,
                selectedSubtitleIndex = playbackDisplay.selectedSubtitleIndex,
                onSelectSubtitle = {
                    selectedSubtitleIndex = it
                    selectedSubtitleDisabled = it == null
                },
                onSelectSource = { selectedSourceId = it.id },
                pendingActions = pendingActions,
                episodesLoading = episodesLoading,
                episodesFailed = episodesError != null,
                sourceSpecificationsLoading = sourceSpecificationsLoading,
                sourceSpecificationsUnavailable = sourceDetailsUnavailable,
                onMore = {
                    // long：菜单打开后固定当前账号、单集及版本，之后的网络回读不会更换操作目标。
                    repository.session.value?.let { owner ->
                        val managementTarget = if (episodic) actionTarget else item
                        val canHideResume = actionTarget != null &&
                            (actionTarget.userData?.playbackPositionTicks ?: 0L) > 0 &&
                            actionTarget.id !in hiddenResumeItemIds &&
                            DetailViewModel.DetailAction.HIDE_RESUME !in pendingActions
                        menu = DetailMenuTarget(owner, item, actionTarget, managementTarget, mediaSource, canHideResume)
                    }
                },
            )
        }
        if (episodic) {
            item {
                if (seasons.isNotEmpty()) {
                    SeasonSelector(
                        seasons = seasons,
                        selected = season,
                        count = if (episodesLoading || episodesError != null) season?.count else visibleEpisodes.size,
                        displayMode = episodeDisplayMode,
                        episodesAvailable = !episodesLoading && episodesError == null && visibleEpisodes.isNotEmpty(),
                        onSelect = onSelectSeriesSeason,
                        onDownload = onDownloadSeason?.let { callback ->
                            if (!episodesLoading && episodesError == null && visibleEpisodes.isNotEmpty()) {
                                { callback(item.name, season?.number?.let(::seasonName) ?: season?.name.orEmpty(), visibleEpisodes) }
                            } else null
                        },
                        onCycleDisplayMode = { episodeDisplayMode = nextEpisodeDisplayMode(episodeDisplayMode) },
                    )
                }
                when {
                    episodesLoading -> Text("正在读取分集…", Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                    episodesError != null -> Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(episodesError, Modifier.weight(1f))
                        TextButton(onClick = onRetryEpisodes) { Text("重试") }
                    }
                    visibleEpisodes.isEmpty() -> Text("暂无分集", Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                    else -> key(season?.id) {
                        EpisodeSelectorContent(
                            episodes = visibleEpisodes,
                            selectedEpisodeId = target?.id,
                            displayMode = episodeDisplayMode,
                            repository = repository,
                            onSelectEpisode = { selectedEpisodeId = it.id },
                            onShowEpisodeOverview = { selectedEpisodeOverview = it },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        } else if (children.isNotEmpty()) {
            item { DetailHeading("内容") }
            items(children, key = { "child-${it.id}" }) { child ->
                // long：合集子项先进入作品详情；合集里混有电影和剧集，因此用简介替代含义不一致的时长。
                ChildRow(
                    item = child,
                    imageUrl = repository.posterUrl(child, maxHeight = 360),
                    showSynopsis = item.type == "BoxSet",
                    onClick = { onOpenDetail(child) },
                )
            }
        }

        if (item.people.isNotEmpty()) {
            item { DetailHeading("演职人员") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(item.people.distinctBy { it.id to it.name }.take(20)) { person ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .width(88.dp)
                                .clickable(enabled = person.id != null) {
                                    person.id?.let { onOpenPerson(it, person.name ?: "", person.primaryImageTag) }
                                },
                        ) {
                            val avatar = person.id?.let { repository.personImageUrl(it, person.primaryImageTag) }
                            LoadingArtwork(avatar, person.name, Modifier.size(76.dp).clip(CircleShape)) {
                                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
                                    contentAlignment = Alignment.Center) {
                                    Text((person.name ?: "?").take(1), style = MaterialTheme.typography.titleMedium)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = person.name.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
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

        if (collections.isNotEmpty()) {
            item(key = "collections") { DetailCollectionsSection(collections, repository, onOpenDetail) }
        }

        if (detailGallery.isNotEmpty()) {
            item(key = "gallery") {
                DetailGallerySection(detailGallery) { selectedGalleryIndex = it }
            }
        }

        if (similar.isNotEmpty()) {
            item(key = "similar") { DetailSimilarSection(similar, repository, onOpenDetail) }
        }

        if (studios.isNotEmpty()) {
            item(key = "studios") { DetailStudiosSection(studios) }
        }

        if (externalLinks.isNotEmpty()) {
            item(key = "external-links") {
                DetailLinksSection(externalLinks) { link ->
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url))) }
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
                    showPlayOverlay = true,
                    onClick = { attachment.id?.let { onPlay(it, attachment.name ?: "附加内容", null, false, null, null, false, false) } },
                )
            }
        }

        val mediaInfoTarget = playbackDisplay.target ?: actionTarget
        if (mediaInfoTarget != null && playbackDisplay.sources.isNotEmpty()) {
            item(key = "media-info") { DetailMediaSection(item, mediaInfoTarget, playbackDisplay.sources) }
        }

        item { Spacer(Modifier.height(28.dp)) }
    }
    val navColors = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                // long：头图滑出后用当前海报底色托住系统状态栏与返回入口，避免文字滚到图标下方。
                val alpha = if (detailListState.firstVisibleItemIndex > 0) 1f
                else (detailListState.firstVisibleItemScrollOffset / 160.dp.toPx()).coerceIn(0f, 1f)
                drawRect(backdrop.top.copy(alpha = alpha))
            }
            .statusBarsPadding(),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.padding(start = 12.dp, top = 5.dp, bottom = 3.dp),
        ) {
            Box(
                Modifier.size(38.dp).background(navColors.surface.copy(alpha = 0.86f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", Modifier.size(20.dp), tint = navColors.onSurface)
            }
        }
    }
    selectedGalleryIndex?.let(detailGallery::getOrNull)?.let { image ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { selectedGalleryIndex = null }) {
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Color.Black),
                contentAlignment = Alignment.TopEnd,
            ) {
                LoadingArtwork(
                    model = image.url,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().height(420.dp),
                    fallback = { Text("图片加载失败", color = Color.White) },
                )
                TextButton(onClick = { selectedGalleryIndex = null }) {
                    Text("关闭", color = Color.White)
                }
            }
        }
    }
    selectedEpisodeOverview?.let { episode ->
        EpisodeOverviewSheet(episode, repository) { selectedEpisodeOverview = null }
    }
}

@Composable
private fun DetailHeading(title: String) {
    Text(
        title, Modifier.padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 8.dp),
        style = AppTextStyles.sectionTitle,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

@Composable
private fun DetailHeader(
    item: EmbyItem,
    artwork: String?,
    titleLogo: String?,
    onTone: (Color?) -> Unit,
    onUnavailable: (String) -> Unit,
) {
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp > config.screenHeightDp
    val height = (config.screenHeightDp.dp * .42f).coerceIn(200.dp, 480.dp)
    Box(Modifier.fillMaxWidth().height(height)) {
        ArtworkHero(item, artwork, Modifier.matchParentSize(), onTone, onUnavailable)
        ArtworkTitle(
            item.name, titleLogo, if (wide) 62.dp else 82.dp,
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun DetailActions(
    item: EmbyItem,
    target: EmbyItem?,
    source: MediaSource?,
    seasonCount: Int,
    onPlay: (String, String) -> Unit,
    onTogglePlayed: () -> Unit,
    onToggleFavorite: () -> Unit,
    showPlayButton: Boolean,
    choiceSources: List<MediaSource>,
    choiceSelectionEnabled: Boolean,
    displayTarget: EmbyItem?,
    episodeTitleTarget: EmbyItem?,
    showCurrentVersionAndTracks: Boolean,
    audioTracks: List<TrackOption>,
    selectedAudioIndex: Int?,
    onSelectAudio: (Int?) -> Unit,
    subtitleTracks: List<TrackOption>,
    selectedSubtitleIndex: Int?,
    onSelectSubtitle: (Int?) -> Unit,
    onSelectSource: (MediaSource) -> Unit,
    pendingActions: Set<DetailViewModel.DetailAction>,
    episodesLoading: Boolean,
    episodesFailed: Boolean,
    sourceSpecificationsLoading: Boolean,
    sourceSpecificationsUnavailable: Boolean,
    onMore: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val episodePlaybackTitle = episodeTitleTarget?.takeIf { it.type.equals("Episode", ignoreCase = true) }?.let { episode ->
        val seriesTitle = episode.seriesName?.takeIf(String::isNotBlank)
            ?: item.name.takeIf(String::isNotBlank)
        val episodeNumber = if (episode.parentIndexNumber != null && episode.indexNumber != null) {
            String.format(Locale.ROOT, "S%02dE%02d", episode.parentIndexNumber, episode.indexNumber)
        } else episode.episodeLabel
        listOfNotNull(seriesTitle, episodeNumber).joinToString(" ").ifBlank { null }
    }
    val metadata = buildList {
        item.communityRating?.takeIf { it > 0 }?.let { add("★ %.1f".format(it)) }
        item.officialRating?.takeIf { it.isNotBlank() }?.let { add(it) }
        item.productionYear?.let { add(if (item.status == "Continuing") "$it 至今" else "$it") }
        if (seasonCount > 0) add("共 $seasonCount 季")
        if (item.type != "BoxSet") {
            // long：电影合集会选中首个电影作为播放信息来源，其片长不能代表整个合集。
            val runtimeTicks = listOfNotNull(
                source?.runTimeTicks,
                displayTarget?.runTimeTicks,
                target?.runTimeTicks,
                item.runTimeTicks,
            ).firstOrNull { it > 0 }
            runtimeTicks?.let(::detailRuntimeLabel)?.takeIf(String::isNotBlank)?.let { add(it) }
        }
    }.filter { it.isNotBlank() }
    val video = source?.mediaStreams?.firstOrNull { it.type == "Video" }
    val specs = listOfNotNull(
        listOfNotNull(mediaResolutionLabel(video?.width, video?.height), video?.codec?.uppercase(Locale.ROOT))
            .joinToString(" ").ifBlank { null },
        source?.size?.takeIf { it > 0 }?.let(::mediaFileSizeLabel),
        source?.bitrate?.takeIf { it > 0 }?.let(::mediaBitrateLabel),
        source?.container?.uppercase(),
    )
    val resumeProgress = resumeProgressFraction(
        target?.userData?.playbackPositionTicks,
        listOfNotNull(
            target?.runTimeTicks,
            source?.runTimeTicks?.takeIf { displayTarget?.id == target?.id },
            displayTarget?.runTimeTicks?.takeIf { displayTarget.id == target?.id },
            item.runTimeTicks.takeIf { target?.id == item.id },
        ).firstOrNull { it > 0 },
    )
    Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        listOf(metadata, item.genres).filter { it.isNotEmpty() }.forEach { parts ->
            Text(
                parts.joinToString(" · "), Modifier.padding(vertical = 1.dp),
                // long：首页与详情的作品资料使用同一紧凑字级，切换页面时保持信息层级一致。
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurface.copy(alpha = 0.88f),
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (specs.isNotEmpty()) {
            Text(
                specs.joinToString(" · "),
                Modifier.padding(vertical = 1.dp).heightIn(min = 24.dp),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurface.copy(alpha = 0.88f),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            sourceSpecificationsLoading && specs.isEmpty() -> SpecificationSkeleton()
            sourceSpecificationsUnavailable && source == null -> Text(
                "暂时无法读取片源规格", Modifier.padding(vertical = 1.dp).heightIn(min = 24.dp),
                style = AppTextStyles.supporting, color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (showPlayButton) {
            val playButtonShape = CircleShape
            Button(
                onClick = { target?.let { onPlay(it.id, it.name) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                shape = playButtonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.Transparent,
                    contentColor = colors.onPrimary,
                    disabledContainerColor = Color.Transparent,
                    disabledContentColor = colors.onSurfaceVariant,
                ),
                contentPadding = PaddingValues(0.dp),
                enabled = target != null,
            ) {
                Box(
                    Modifier.weight(1f).heightIn(min = 44.dp).clip(playButtonShape)
                        // long：续播进度以左侧亮色表示已播放比例，右侧半透明底色表示剩余时长，阅读方向与时间轴一致。
                        .background(
                            when {
                                target == null -> colors.surfaceVariant
                                resumeProgress != null -> colors.primary.copy(alpha = 0.72f)
                                else -> colors.primary
                            },
                        ),
                ) {
                    resumeProgress?.let { fraction ->
                        Box(
                            Modifier.fillMaxWidth(fraction).height(44.dp)
                                .background(colors.primary),
                        )
                    }
                    Row(
                        Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        val label = when {
                            episodesLoading -> "正在读取分集…"
                            episodesFailed -> "分集读取失败"
                            target == null -> "暂无可播放内容"
                            (target.userData?.playbackPositionTicks ?: 0) > 0 -> "继续播放"
                            else -> "播放"
                        }
                        val position = target?.userData?.playbackPositionTicks ?: 0L
                        Text(buildString {
                            append(label)
                            target?.episodeLabel?.let { append(' '); append(it) }
                            position.takeIf { it > 0 }?.let { append(" · "); append(playbackPositionLabel(it)) }
                        }, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        if (!showCurrentVersionAndTracks) episodePlaybackTitle?.let { PlaybackChoiceLabel(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
            val played = item.userData?.played == true
            val favorite = item.userData?.isFavorite == true
            IconButton(
                enabled = DetailViewModel.DetailAction.PLAYED !in pendingActions,
                onClick = onTogglePlayed,
            ) {
                if (DetailViewModel.DetailAction.PLAYED in pendingActions) {
                    LoadingIndicator(size = 18.dp)
                } else {
                    Icon(
                        if (played) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                        if (played) "标记未看" else "标记已看",
                        Modifier.size(21.dp), tint = colors.onSurface,
                    )
                }
            }
            IconButton(
                enabled = DetailViewModel.DetailAction.FAVORITE !in pendingActions,
                onClick = onToggleFavorite,
            ) {
                if (DetailViewModel.DetailAction.FAVORITE in pendingActions) {
                    LoadingIndicator(size = 18.dp)
                } else {
                    Icon(
                        if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        if (favorite) "取消收藏" else "收藏", Modifier.size(21.dp), tint = colors.onSurface,
                    )
                }
            }
            if (!showCurrentVersionAndTracks) {
                source?.takeIf { it.id != null }?.let { selectedSource ->
                    VersionChoiceButton(choiceSources, selectedSource, onSelectSource, enabled = choiceSelectionEnabled)
                }
                AudioChoiceButton(audioTracks, selectedAudioIndex, onSelectAudio, enabled = choiceSelectionEnabled)
                SubtitleChoiceButton(subtitleTracks, selectedSubtitleIndex, onSelectSubtitle, enabled = choiceSelectionEnabled)
            }
            IconButton(onClick = onMore) {
                Icon(Icons.Filled.MoreVert, "更多操作", Modifier.size(21.dp).rotate(90f), tint = colors.onSurface)
            }
        }
        if (showCurrentVersionAndTracks) {
            DetailPlaybackChoiceGroup(
                selectionKey = target?.id.orEmpty(),
                episodeTitle = episodePlaybackTitle,
                mediaTitle = item.name,
                sources = choiceSources,
                selectedSource = source,
                selectionEnabled = choiceSelectionEnabled,
                onSelectSource = onSelectSource,
                audioTracks = audioTracks,
                selectedAudioIndex = selectedAudioIndex,
                onSelectAudio = onSelectAudio,
                subtitleTracks = subtitleTracks,
                selectedSubtitleIndex = selectedSubtitleIndex,
                onSelectSubtitle = onSelectSubtitle,
            )
        }
        item.overview?.takeIf { it.isNotBlank() }?.let { overview ->
            var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
            var expandable by remember(overview) { mutableStateOf(false) }
            // long：版本与轨道面板结束后给简介留出独立起始间距，避免长文案紧贴操作控件。
            Text(
                overview,
                modifier = Modifier.fillMaxWidth().clickable(
                    enabled = expandable, onClickLabel = if (expanded) "收起简介" else "展开简介",
                ) { expanded = !expanded }.padding(top = 12.dp, bottom = 6.dp),
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis, color = colors.onSurface.copy(alpha = 0.88f),
                style = AppTextStyles.supporting,
                onTextLayout = { if (!expanded) expandable = it.hasVisualOverflow },
            )
        }
    }
}

@Composable
private fun SpecificationSkeleton() {
    Box(Modifier.fillMaxWidth().heightIn(min = 24.dp).padding(vertical = 1.dp), contentAlignment = Alignment.Center) {
        // long：规格行按单行文字留出稳定高度，切集补取片源时不撑开播放按钮与选集区域。
        ImageSkeleton(Modifier.widthIn(max = 340.dp).fillMaxWidth(.86f).height(16.dp).clip(CircleShape))
    }
}

@Composable
private fun SeasonSelector(
    seasons: List<DetailSeason>,
    selected: DetailSeason?,
    count: Int?,
    displayMode: EpisodeDisplayMode,
    episodesAvailable: Boolean,
    onSelect: (DetailSeason) -> Unit,
    onDownload: (() -> Unit)?,
    onCycleDisplayMode: () -> Unit,
) {
    var seasonMenuExpanded by remember(seasons, selected) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            TextButton(
                onClick = { if (seasons.size > 1) seasonMenuExpanded = true },
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                enabled = seasons.size > 1,
            ) {
                Text(
                    selected?.number?.let(::seasonName)
                        ?: selected?.name?.takeIf(String::isNotBlank)
                        ?: "选择季",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onBackground,
                )
                if (seasons.size > 1) {
                    Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
            }
            DropdownMenu(
                expanded = seasonMenuExpanded,
                onDismissRequest = { seasonMenuExpanded = false },
            ) {
                seasons.forEach { season ->
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(season.number?.let(::seasonName) ?: season.name.ifBlank { seasonName(null) }, Modifier.weight(1f))
                                season.count?.let { Text("$it 集", style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant) }
                            }
                        },
                        onClick = {
                            seasonMenuExpanded = false
                            onSelect(season)
                        },
                    )
                }
            }
        }
        if (count != null) Text(
            "(共${count}集)",
            style = AppTextStyles.metadata,
            color = colors.onSurfaceVariant,
        )
        if (episodesAvailable) {
            if (onDownload != null) {
                IconButton(
                    onClick = onDownload,
                    modifier = Modifier.semantics { contentDescription = "下载本季" },
                ) {
                    Icon(Icons.Outlined.Download, null, tint = colors.onSurfaceVariant)
                }
            }
            IconButton(
                onClick = onCycleDisplayMode,
                modifier = Modifier.semantics {
                    contentDescription = when (displayMode) {
                        EpisodeDisplayMode.STRIP -> "展开集数选择器"
                        EpisodeDisplayMode.NUMBER_GRID -> "显示分集简介列表"
                        EpisodeDisplayMode.DETAIL_LIST -> "收起分集列表"
                    }
                },
            ) {
                EpisodePickerIcon(displayMode)
            }
        }
    }
}

private fun seasonName(number: Int?): String = when (number) {
    null -> "剧集"
    0 -> "特别篇"
    else -> "第 $number 季"
}

@Composable
private fun EpisodePickerIcon(displayMode: EpisodeDisplayMode) {
    val color = MaterialTheme.colorScheme.onSurface
    androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
        when (displayMode) {
            EpisodeDisplayMode.STRIP -> {
                val cell = 5.dp.toPx()
                val gap = 3.dp.toPx()
                val start = (size.width - cell * 2 - gap) / 2f
                repeat(2) { row ->
                    repeat(2) { column ->
                        drawRect(
                            color = color,
                            topLeft = androidx.compose.ui.geometry.Offset(
                                start + column * (cell + gap), start + row * (cell + gap),
                            ),
                            size = androidx.compose.ui.geometry.Size(cell, cell),
                        )
                    }
                }
            }
            EpisodeDisplayMode.NUMBER_GRID -> {
                val lineHeight = 2.dp.toPx()
                val lineGap = 4.dp.toPx()
                repeat(3) { row ->
                    drawRect(
                        color, androidx.compose.ui.geometry.Offset(1.dp.toPx(), row * lineGap + 2.dp.toPx()),
                        androidx.compose.ui.geometry.Size(size.width - 2.dp.toPx(), lineHeight),
                    )
                }
            }
            EpisodeDisplayMode.DETAIL_LIST -> {
                val left = 1.dp.toPx()
                val gap = 2.dp.toPx()
                val width = (size.width - left * 2 - gap * 2) / 3
                repeat(3) { column ->
                    drawRoundRect(
                        color,
                        androidx.compose.ui.geometry.Offset(left + column * (width + gap), 2.dp.toPx()),
                        androidx.compose.ui.geometry.Size(width, size.height - 4.dp.toPx()),
                        androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()),
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeSelectorContent(
    episodes: List<EmbyItem>,
    selectedEpisodeId: String?,
    displayMode: EpisodeDisplayMode,
    repository: EmbyRepository,
    onSelectEpisode: (EmbyItem) -> Unit,
    onShowEpisodeOverview: (EmbyItem) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(episodes, selectedEpisodeId, displayMode) {
        // long：从网格选集后折叠回横滑列表时，将已选分集带回视口供用户核对。
        if (displayMode == EpisodeDisplayMode.STRIP) {
            val selectedIndex = episodes.indexOfFirst { it.id == selectedEpisodeId }
            if (selectedIndex >= 0) listState.animateScrollToItem(selectedIndex)
        }
    }
    when (displayMode) {
        EpisodeDisplayMode.STRIP -> LazyRow(
            modifier = Modifier.fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(episodes, key = { it.id }) { episode ->
                EpisodeCard(
                    item = episode,
                    repository = repository,
                    modifier = Modifier.width(166.dp),
                    isPlayTarget = episode.id == selectedEpisodeId,
                    onClick = { onSelectEpisode(episode) },
                    onOverviewClick = { onShowEpisodeOverview(episode) },
                )
            }
        }
        EpisodeDisplayMode.NUMBER_GRID -> EpisodeNumberGrid(episodes, selectedEpisodeId, onSelectEpisode)
        EpisodeDisplayMode.DETAIL_LIST -> EpisodeDetailGrid(
            episodes, selectedEpisodeId, repository, onSelectEpisode, onShowEpisodeOverview,
        )
    }
}

@Composable
private fun EpisodeDetailGrid(
    episodes: List<EmbyItem>,
    selectedEpisodeId: String?,
    repository: EmbyRepository,
    onSelectEpisode: (EmbyItem) -> Unit,
    onShowEpisodeOverview: (EmbyItem) -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gridState = rememberLazyGridState()
        val spacing = 8.dp
        val minimumCardWidth = 104.dp
        val availableWidth = maxWidth - 32.dp
        val columns = ((availableWidth + spacing) / (minimumCardWidth + spacing)).toInt().coerceAtLeast(1)
        val rows = (episodes.size + columns - 1) / columns
        val cardWidth = (availableWidth - spacing * (columns - 1).coerceAtLeast(0)) / columns
        val posterHeight = cardWidth * 3f / 4f
        val textHeight = with(LocalDensity.current) {
            AppTextStyles.cardTitle.lineHeight.toDp() + AppTextStyles.metadata.lineHeight.toDp() * 3
        }
        // long：梗概固定最多三行，按系统字体缩放计算网格行高，既保留默认紧凑度也避免大字被固定卡片裁切。
        val rowHeight = maxOf(184.dp, posterHeight + textHeight + 18.dp)
        val gridHeight = rowHeight * rows + spacing * (rows - 1).coerceAtLeast(0)
        val viewportHeight = gridHeight.coerceAtMost(480.dp)
        LaunchedEffect(episodes, selectedEpisodeId) {
            // long：选集后将对应卡片带入列表视口，同时保留季标题和详情页头部供用户确认上下文。
            val selectedIndex = episodes.indexOfFirst { it.id == selectedEpisodeId }
            if (selectedIndex >= 0) gridState.animateScrollToItem(selectedIndex)
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minimumCardWidth),
            state = gridState,
            modifier = Modifier.fillMaxWidth().height(viewportHeight).padding(horizontal = 16.dp),
            userScrollEnabled = gridHeight > viewportHeight,
            contentPadding = PaddingValues(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            items(episodes, key = { it.id }) { episode ->
                EpisodeDetailCard(
                    item = episode,
                    repository = repository,
                    selected = episode.id == selectedEpisodeId,
                    rowHeight = rowHeight,
                    onClick = { onSelectEpisode(episode) },
                    onOverviewClick = { onShowEpisodeOverview(episode) },
                )
            }
        }
    }
}

@Composable
private fun EpisodeDetailCard(
    item: EmbyItem,
    repository: EmbyRepository,
    selected: Boolean,
    rowHeight: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onOverviewClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().heightIn(min = rowHeight).clickable(
            role = androidx.compose.ui.semantics.Role.Button,
            onClickLabel = "选择 ${item.indexNumber?.let { "第 ${it} 集 " }.orEmpty()}${item.name}",
            onClick = onClick,
        ),
    ) {
        val shape = RoundedCornerShape(8.dp)
        Box(
            Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(shape)
                .then(if (selected) Modifier.border(2.dp, colors.onSurface, shape) else Modifier),
        ) {
            MediaCover(item, repository.previewImageUrl(item, 300), Modifier.fillMaxSize())
            when {
                item.userData?.played == true -> Text(
                    "✓",
                    Modifier.align(Alignment.TopEnd).padding(4.dp)
                        .background(Color.Black.copy(alpha = 0.72f), CircleShape)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
                (item.userData?.playbackPositionTicks ?: 0L) > 0L -> Box(
                    Modifier.align(Alignment.TopEnd).padding(7.dp).size(7.dp)
                        .clip(CircleShape).background(colors.tertiary),
                )
            }
        }
        Text(
            listOfNotNull(item.indexNumber?.toString(), item.name).joinToString(". "),
            Modifier.padding(top = 4.dp),
            style = AppTextStyles.cardTitle,
            color = if (selected) colors.primary else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        item.overview?.takeIf(String::isNotBlank)?.let { overview ->
            Text(
                overview,
                Modifier.padding(top = 2.dp).clickable(
                    role = androidx.compose.ui.semantics.Role.Button,
                    onClickLabel = "查看第 ${item.indexNumber?.let { "$it 集" } ?: ""}剧情",
                    onClick = onOverviewClick,
                ),
                style = AppTextStyles.metadata,
                color = colors.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EpisodeNumberGrid(
    episodes: List<EmbyItem>,
    selectedEpisodeId: String?,
    onSelectEpisode: (EmbyItem) -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val horizontalPadding = 32.dp
        val cellWidth = 48.dp
        val cellSpacing = 6.dp
        val columnCount = ((maxWidth - horizontalPadding + cellSpacing) / (cellWidth + cellSpacing))
            .toInt().coerceAtLeast(1)
        val rowCount = (episodes.size + columnCount - 1) / columnCount
        val rowHeight = 46.dp
        val rowSpacing = 8.dp
        val contentHeight = (rowHeight * rowCount + rowSpacing * (rowCount - 1)).coerceAtLeast(0.dp)
        val colors = MaterialTheme.colorScheme

        LazyVerticalGrid(
            columns = GridCells.Fixed(columnCount),
            modifier = Modifier
                .fillMaxWidth()
                .height(contentHeight.coerceAtMost(248.dp))
                .padding(horizontal = 16.dp),
            userScrollEnabled = rowCount > 4,
            contentPadding = PaddingValues(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(cellSpacing),
            verticalArrangement = Arrangement.spacedBy(rowSpacing),
        ) {
            items(episodes, key = { it.id }) { episode ->
                val selected = episode.id == selectedEpisodeId
                val background = if (selected) colors.primary else colors.surfaceVariant
                val foreground = if (selected) colors.onPrimary else colors.onSurface
                val seasonLabel = seasonName(episode.parentIndexNumber)
                val numberLabel = episode.indexNumber?.toString() ?: "—"
                val accessibilityLabel = buildString {
                    append(seasonLabel)
                    append(" 第 ")
                    append(episode.indexNumber ?: "未知")
                    append(" 集 ")
                    append(episode.name)
                    when {
                        episode.userData?.played == true -> append("，已看")
                        (episode.userData?.playbackPositionTicks ?: 0L) > 0L -> append("，有播放进度")
                    }
                    if (selected) append("，当前待播")
                }
                val tileShape = RoundedCornerShape(10.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .clip(tileShape)
                        .background(background)
                        .then(
                            if (selected) Modifier.border(
                                1.dp,
                                colors.onPrimary.copy(alpha = 0.5f),
                                tileShape,
                            ) else Modifier,
                        )
                        .clickable(
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClickLabel = accessibilityLabel,
                            onClick = { onSelectEpisode(episode) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(numberLabel, style = MaterialTheme.typography.labelLarge, color = foreground)
                    when {
                        episode.userData?.played == true -> Text(
                            "✓",
                            Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = foreground.copy(alpha = 0.72f),
                        )
                        (episode.userData?.playbackPositionTicks ?: 0L) > 0L -> Box(
                            Modifier.align(Alignment.TopEnd).padding(6.dp).size(5.dp)
                                .clip(CircleShape).background(colors.tertiary),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeCard(
    item: EmbyItem,
    repository: EmbyRepository,
    modifier: Modifier,
    isPlayTarget: Boolean = false,
    onClick: () -> Unit,
    onOverviewClick: () -> Unit,
) {
    Column(
        modifier.clickable(
            role = androidx.compose.ui.semantics.Role.Button,
            onClickLabel = "选择分集",
            onClick = onClick,
        ),
    ) {
        val cardShape = RoundedCornerShape(8.dp)
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .clip(cardShape)
                .then(
                    if (isPlayTarget) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, cardShape)
                    else Modifier,
                ),
        ) {
            MediaCover(item, repository.previewImageUrl(item, 300), Modifier.fillMaxSize())
            val tag = item.runTimeTicks?.let { formatRuntime(it / 10_000) }.orEmpty()
            if (tag.isNotBlank() && item.userData?.played != true) {
                Text(
                    tag, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.62f), CircleShape)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall, color = Color.White,
                )
            }
            // long：Hills 用右上角圆形勾标识已看状态，选中待播集则以海报描边突出，避免角标叠文字。
            if (item.userData?.played == true) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp)
                        .background(Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Check, "已看", Modifier.size(13.dp), tint = Color(0xFF25282E))
                }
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
            listOfNotNull(item.indexNumber?.let { "$it." }, item.name).joinToString(""),
            modifier = Modifier.padding(top = 5.dp), style = AppTextStyles.cardTitle,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        item.overview?.takeIf(String::isNotBlank)?.let { overview ->
            Text(
                overview,
                modifier = Modifier.padding(top = 3.dp).clickable(
                    role = androidx.compose.ui.semantics.Role.Button,
                    onClickLabel = "查看第 ${item.indexNumber?.let { "$it 集" } ?: ""}剧情",
                    onClick = onOverviewClick,
                ),
                style = AppTextStyles.metadata,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpisodeOverviewSheet(item: EmbyItem, repository: EmbyRepository, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerHigh,
        dragHandle = null,
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(bottom = 20.dp),
        ) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp)
                    .size(28.dp, 3.dp).background(colors.onSurfaceVariant, CircleShape),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(100.dp, 56.dp).clip(RoundedCornerShape(8.dp))) {
                    MediaCover(item, repository.previewImageUrl(item, 300), Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    buildString {
                        item.indexNumber?.let { append(it); append('.') }
                        append(item.name)
                    },
                    Modifier.weight(1f),
                    style = AppTextStyles.sectionTitle,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            item.overview?.takeIf(String::isNotBlank)?.let { overview ->
                Text(
                    overview,
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    style = AppTextStyles.longBody,
                    color = colors.onSurface,
                )
            }
        }
    }
}

@Composable
private fun ChildRow(
    item: EmbyItem,
    imageUrl: String? = null,
    showPlayOverlay: Boolean = false,
    showSynopsis: Boolean = false,
    onClick: () -> Unit,
) {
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
                .width(58.dp)
                .aspectRatio(0.68f)
                .clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            MediaCover(item, imageUrl, Modifier.fillMaxSize())
            if (showPlayOverlay) {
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
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = AppTextStyles.cardTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (showSynopsis) {
                item.overview?.takeIf(String::isNotBlank)?.let { overview ->
                    Text(
                        text = overview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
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
