@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Rational
import android.view.PixelCopy
import android.view.SurfaceView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.ChapterMarker
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.PlaybackPrefs
import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.data.TrackOption
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.formatClock
import com.yellowgm.emby.ui.common.userMessage
import com.yellowgm.emby.ui.player.ChapterList
import com.yellowgm.emby.ui.player.PlayerMorePanel
import com.yellowgm.emby.ui.player.SkipChip
import com.yellowgm.emby.ui.player.StatsOverlay
import com.yellowgm.emby.ui.player.buildStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

class PlayerViewModel(
    private val repository: EmbyRepository,
    private val itemId: String,
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val error: String? = null,
        val plan: PlaybackPlan? = null,
        val handle: PlaybackHandle? = null,
        val notice: String? = null,
        val selectedAudioIndex: Int? = null,
        val selectedSubtitleIndex: Int? = null,
        val speed: Float = 1f,
        val resumePositionMs: Long? = null,
        val episodeQueue: List<EmbyItem> = emptyList(),
        val episodeQueueLoading: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var item: com.yellowgm.emby.data.EmbyItem? = null
    private var startedHandleId: Long? = null
    private var forceTranscodeNext = repository.autoTranscode.value
    private var resolveJob: Job? = null
    private var resolveRequestId = 0L
    private var episodeQueueJob: Job? = null
    private var loadingEpisodeQueueSeriesId: String? = null
    private var loadedEpisodeQueueSeriesId: String? = null
    private var episodeQueueRequestId = 0L

    init {
        reload(forceTranscode = repository.shouldForceTranscode())
    }

    fun reload(forceTranscode: Boolean) {
        forceTranscodeNext = forceTranscode
        _state.value = _state.value.copy(loading = true, error = null, notice = null)
        resolvePlayback(
            forceTranscode = forceTranscode,
            audioIndex = _state.value.selectedAudioIndex,
            subtitleIndex = _state.value.selectedSubtitleIndex,
        )
    }

    private fun resolvePlayback(
        forceTranscode: Boolean,
        audioIndex: Int?,
        subtitleIndex: Int?,
        resumePositionMs: Long? = null,
    ) {
        val requestId = ++resolveRequestId
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            try {
                val session = repository.requireSession()
                val detail = item ?: repository.item(itemId).also { item = it }
                loadEpisodeQueue(detail.seriesId.takeIf { detail.type == "Episode" })
                val plan = repository.resolvePlayback(
                    item = detail,
                    forceTranscode = forceTranscode,
                    audioStreamIndex = audioIndex,
                    subtitleStreamIndex = subtitleIndex,
                    session = session,
                )
                val readyPlan = if (resumePositionMs != null) {
                    plan.copy(startPositionMs = resumePositionMs.coerceAtLeast(0))
                } else {
                    plan
                }
                val handle = PlaybackHandle(requestId, session, readyPlan) { owner, ownedPlan, position, reportStop ->
                    repository.finishPlayback(owner, ownedPlan, position, reportStop)
                }
                if (requestId != resolveRequestId || !kotlinx.coroutines.currentCoroutineContext().isActive) {
                    // long：过期解析结果没有播放器接管，必须清理它自己的服务端会话。
                    handle.discard()
                    return@launch
                }
                // long：新计划交给播放器后才清除起播标记，避免旧播放器 READY 被记到新会话。
                startedHandleId = null
                _state.value = _state.value.copy(
                    loading = false,
                    error = null,
                    plan = readyPlan,
                    handle = handle,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (requestId == resolveRequestId) {
                    _state.value = _state.value.copy(loading = false, error = error.userMessage())
                }
            }
        }
    }

    private fun loadEpisodeQueue(seriesId: String?) {
        if (seriesId.isNullOrBlank()) {
            episodeQueueRequestId += 1
            episodeQueueJob?.cancel()
            loadingEpisodeQueueSeriesId = null
            loadedEpisodeQueueSeriesId = null
            _state.value = _state.value.copy(episodeQueue = emptyList(), episodeQueueLoading = false)
            return
        }
        if (loadedEpisodeQueueSeriesId == seriesId ||
            (loadingEpisodeQueueSeriesId == seriesId && episodeQueueJob?.isActive == true)
        ) return

        episodeQueueJob?.cancel()
        loadingEpisodeQueueSeriesId = seriesId
        val requestId = ++episodeQueueRequestId
        _state.value = _state.value.copy(episodeQueue = emptyList(), episodeQueueLoading = true)
        episodeQueueJob = viewModelScope.launch {
            try {
                val episodes = repository.episodes(seriesId)
                    .filter { it.type == "Episode" && it.isPlayable }
                    .sortedWith(
                        compareBy<EmbyItem> { it.parentIndexNumber ?: Int.MAX_VALUE }
                            .thenBy { it.indexNumber ?: Int.MAX_VALUE },
                    )
                if (requestId == episodeQueueRequestId) {
                    loadingEpisodeQueueSeriesId = null
                    loadedEpisodeQueueSeriesId = seriesId
                    _state.value = _state.value.copy(episodeQueue = episodes, episodeQueueLoading = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                if (requestId == episodeQueueRequestId) {
                    loadingEpisodeQueueSeriesId = null
                    _state.value = _state.value.copy(episodeQueueLoading = false)
                }
            }
        }
    }

    /** Re-resolve the stream with a different audio or subtitle track, preserving the playhead. */
    fun selectTrack(audioIndex: Int?, subtitleIndex: Int?, currentPositionMs: Long) {
        val plan = _state.value.plan ?: return
        // Server-side track change only matters when transcoding; direct play carries the container's own streams.
        _state.value = _state.value.copy(
            selectedAudioIndex = audioIndex,
            selectedSubtitleIndex = subtitleIndex,
            loading = true,
            notice = null,
            resumePositionMs = currentPositionMs,
        )
        resolvePlayback(
            forceTranscode = forceTranscodeNext || plan.transcode,
            audioIndex = audioIndex,
            subtitleIndex = subtitleIndex,
            resumePositionMs = currentPositionMs,
        )
    }

    fun clearResume() {
        if (_state.value.resumePositionMs != null) {
            _state.value = _state.value.copy(resumePositionMs = null)
        }
    }

    fun setSpeed(speed: Float) {
        _state.value = _state.value.copy(speed = speed)
    }

    fun streamClient(): okhttp3.OkHttpClient = repository.streamClient()

    fun updatePrefs(transform: (com.yellowgm.emby.data.PlaybackPrefs) -> com.yellowgm.emby.data.PlaybackPrefs) {
        viewModelScope.launch { repository.updatePlaybackPrefs(transform) }
    }

    fun onPlayerError(handle: PlaybackHandle, error: Throwable? = null) {
        if (_state.value.handle?.id != handle.id || handle.isFinished) return
        // long：异常信息可能包含媒体 URL 或 api_key，只记固定错误码和异常类型。
        android.util.Log.e("EmbyDebug", "player error type=${error?.javaClass?.simpleName ?: "unknown"}")
        val plan = handle.plan
        if (plan.transcode) {
            _state.value = _state.value.copy(error = "播放失败：服务器转码也未能返回可播放的视频流")
            return
        }
        _state.value = _state.value.copy(
            notice = "直连播放失败，已切换服务器转码",
            loading = true,
        )
        reload(forceTranscode = true)
    }

    suspend fun trickplayInfo(): com.yellowgm.emby.data.TrickplayInfo? {
        val plan = _state.value.plan ?: return null
        return repository.trickplayInfo(plan.itemId, width = 320)
    }

    fun trickplayTileUrl(width: Int, tileIndex: Int): String? {
        val plan = _state.value.plan ?: return null
        return repository.trickplayTileUrl(plan.itemId, width, tileIndex)
    }

    fun prefetchNextEpisode() {
        val plan = _state.value.plan ?: return
        repository.prefetchNextEpisode(plan.itemId, plan.seriesId)
    }

    fun onReady(handle: PlaybackHandle, positionMs: Long) {
        if (_state.value.handle?.id != handle.id || handle.isFinished || startedHandleId == handle.id) return
        startedHandleId = handle.id
        viewModelScope.launch { repository.reportStart(handle.session, handle.plan, positionMs) }
    }

    fun onProgress(handle: PlaybackHandle, positionMs: Long, paused: Boolean) {
        if (_state.value.handle?.id != handle.id || handle.isFinished) return
        viewModelScope.launch {
            repository.reportProgress(handle.session, handle.plan, positionMs, paused)
        }
    }

    fun retry() {
        val force = _state.value.plan?.transcode ?: repository.shouldForceTranscode()
        reload(forceTranscode = force)
    }
}

@Composable
fun PlayerScreen(
    repository: EmbyRepository,
    itemId: String,
    title: String,
    onBack: () -> Unit,
    onPlayEpisode: (EmbyItem) -> Unit,
) {
    val vm: PlayerViewModel = viewModel(
        key = "player-$itemId",
        factory = viewModelFactory { initializer { PlayerViewModel(repository, itemId) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val prefs by repository.playbackPrefs.collectAsStateWithLifecycle()
    BackHandler { onBack() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        when {
            state.error != null -> {
                ErrorState(message = state.error!!, onRetry = { vm.retry() })
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .padding(start = 8.dp, top = 10.dp)
                        .align(Alignment.TopStart)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.35f)),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
            }

            state.loading && state.plan == null -> LoadingState(label = "正在准备播放…")
            else -> {
                val plan = state.plan ?: return@Box
                val handle = state.handle ?: return@Box
                PlayerStage(
                    plan = plan,
                    handle = handle,
                    itemTitle = title.ifBlank { plan.title },
                    notice = state.notice,
                    episodeQueue = state.episodeQueue,
                    episodeQueueLoading = state.episodeQueueLoading,
                    prefs = prefs,
                    onBack = onBack,
                    onPlayEpisode = onPlayEpisode,
                    vm = vm,
                )
            }
        }
    }
}

private enum class DragMode { SEEK, VOLUME, BRIGHTNESS }

@Composable
private fun PlayerStage(
    plan: PlaybackPlan,
    handle: PlaybackHandle,
    itemTitle: String,
    notice: String?,
    episodeQueue: List<EmbyItem>,
    episodeQueueLoading: Boolean,
    prefs: PlaybackPrefs,
    onBack: () -> Unit,
    onPlayEpisode: (EmbyItem) -> Unit,
    vm: PlayerViewModel,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val currentEpisodeIndex = episodeQueue.indexOfFirst { it.id == plan.itemId }
    val currentEpisode = episodeQueue.getOrNull(currentEpisodeIndex)
    val previousEpisode = episodeQueue.getOrNull(currentEpisodeIndex - 1).takeIf { currentEpisodeIndex > 0 }
    val nextEpisode = episodeQueue.getOrNull(currentEpisodeIndex + 1).takeIf { currentEpisodeIndex >= 0 }
    val playbackTitle = currentEpisode?.let { episode ->
        val episodeNumber = if (episode.parentIndexNumber != null && episode.indexNumber != null) {
            "S${episode.parentIndexNumber}:E${episode.indexNumber} · "
        } else {
            ""
        }
        episodeNumber + episode.name
    } ?: itemTitle

    val player = remember(handle.id) {
        val headers = mapOf(
            "X-Emby-Token" to handle.session.token,
            "X-Emby-Authorization" to
                "MediaBrowser Client=\"Emby\", Device=\"Android\", DeviceId=\"${handle.session.deviceId}\", Version=\"${EmbyApi.CLIENT_VERSION}\"",
        )
        // Reuse the API's OkHttp client: connection pooling, HTTP/2 and longer read timeouts
        // keep large HLS segments from timing out on remote servers.
        val httpFactory = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(vm.streamClient())
            .setDefaultRequestProperties(headers)
            .setUserAgent("Emby/${EmbyApi.CLIENT_VERSION} (Android)")
        ExoPlayer.Builder(context)
            // long：复用 OkHttp 处理 Emby 网络流，同时让本地字幕通过 Android content/file provider 读取。
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    androidx.media3.datasource.DefaultDataSource.Factory(context, httpFactory),
                ),
            )
            .build()
            .apply {
            setMediaItem(buildMediaItem(plan))
            if (plan.startPositionMs > 0) seekTo(plan.startPositionMs)
            prepare()
            playWhenReady = true
        }
    }

    var trackPanel by remember { mutableStateOf(TrackPanel.NONE) }
    var selectedAudio by remember(handle.id) {
        mutableStateOf(
            plan.audioTracks.firstOrNull { track ->
                prefs.audioLanguage.isNotBlank() && track.language?.startsWith(prefs.audioLanguage, true) == true
            }?.index
                ?: plan.audioTracks.firstOrNull { it.isDefault }?.index
                ?: plan.audioTracks.firstOrNull()?.index,
        )
    }
    var selectedSubtitle by remember(handle.id) {
        mutableStateOf<Int?>(
            plan.subtitleTracks.firstOrNull { track ->
                prefs.subtitleLanguage.isNotBlank() && track.language?.startsWith(prefs.subtitleLanguage, true) == true
            }?.index
                ?: plan.defaultSubtitleIndex,
        )
    }
    var localSubtitle by remember(handle.id) { mutableStateOf<MediaItem.SubtitleConfiguration?>(null) }
    var resumeAfterSubtitlePicker by remember { mutableStateOf(false) }
    val subtitleFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        // long：文件选择器会触发 ON_STOP 暂停，返回或取消时都恢复打开面板前的播放状态。
        player.playWhenReady = resumeAfterSubtitlePicker
        resumeAfterSubtitlePicker = false
        if (uri != null) {
            runCatching {
                // long：播放器离开文件选择页后仍需读取字幕 URI，因此保留用户授予的只读权限。
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { localSubtitleConfiguration(context, uri) }
                .onSuccess { subtitle ->
                    localSubtitle = subtitle
                    selectedSubtitle = null
                    reloadSubtitleSource(player, plan, subtitle)
                    trackPanel = TrackPanel.NONE
                }.onFailure {
                    Toast.makeText(context, "无法读取字幕文件，请重新选择", Toast.LENGTH_SHORT).show()
                }
        }
    }
    var speed by remember {
        mutableFloatStateOf(if (prefs.rememberSpeed) prefs.lastSpeed else 1f)
    }

    // long：轨道列表会在重载字幕后重建，按当前选择重新匹配，避免旧轨道覆盖新文件。
    fun applyTrackSelection() {
        val groups = player.currentTracks.groups
        // Emby media often arrives as one TrackGroup per stream, so flatten before indexing.
        val audioFlattened = groups
            .filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { g -> (0 until g.length).map { g.mediaTrackGroup to it } }
        val textFlattened = groups
            .filter { it.type == C.TRACK_TYPE_TEXT }
            .flatMap { g -> (0 until g.length).map { g.mediaTrackGroup to it } }
        val audioPos = plan.audioTracks.indexOfFirst { it.index == selectedAudio }
        val subtitlePos = plan.subtitleTracks.indexOfFirst { it.index == selectedSubtitle }
        val params = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        audioFlattened.getOrNull(audioPos)?.let { (group, trackIndex) ->
            params.setOverrideForType(TrackSelectionOverride(group, trackIndex))
        }
        val subtitleId = if (localSubtitle != null) LOCAL_SUBTITLE_TRACK_ID else "emby-subtitle-$selectedSubtitle"
        val textTrack = textFlattened.firstOrNull { (group, index) ->
            group.getFormat(index).id?.endsWith(subtitleId) == true
        } ?: textFlattened.getOrNull(subtitlePos)
        params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, selectedSubtitle == null && localSubtitle == null)
        textTrack?.let { (group, trackIndex) ->
            params.setOverrideForType(TrackSelectionOverride(group, trackIndex))
        }
        player.trackSelectionParameters = params.build()
    }

    val applyCurrentTrackSelection by rememberUpdatedState(::applyTrackSelection)

    LaunchedEffect(speed) {
        player.setPlaybackSpeed(speed)
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(plan.startPositionMs) }
    var bufferedPositionMs by remember { mutableLongStateOf(plan.startPositionMs) }
    var durationMs by remember { mutableLongStateOf(plan.durationMs) }
    var playing by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    var inPip by remember { mutableStateOf(false) }
    var volume by remember { mutableFloatStateOf(0f) }
    var brightness by remember { mutableFloatStateOf(0.5f) }
    var scaling by remember { mutableIntStateOf(prefs.scaling) }
    var longPressSpeedOn by remember { mutableStateOf(false) }
    var pressStartAt by remember { mutableStateOf<Long?>(null) }
    var pressMoved by remember { mutableStateOf(false) }
    var pressToken by remember { mutableIntStateOf(0) }
    var trickplay by remember { mutableStateOf<com.yellowgm.emby.data.TrickplayInfo?>(null) }
    // Stays visible for the whole long press; the transient [hint] is for one-shot toasts.
    var holdSpeedHint by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(plan.itemId) {
        trickplay = runCatching { vm.trickplayInfo() }.getOrNull()
    }

    // Long-press to speed up: a timer watches the press instead of pointer events, because
    // a stationary finger produces no events at all.
    LaunchedEffect(pressToken, pressMoved, pressStartAt) {
        val started = pressStartAt ?: return@LaunchedEffect
        if (pressMoved) return@LaunchedEffect
        delay(420)
        if (pressStartAt == started && !pressMoved) {
            longPressSpeedOn = true
            player.setPlaybackSpeed(prefs.longPressSpeed)
            holdSpeedHint = "倍速 ${prefs.longPressSpeed}x 播放中"
        }
    }

    // Restore as soon as the finger leaves (or if the release event was lost).
    LaunchedEffect(pressStartAt) {
        if (pressStartAt == null && longPressSpeedOn) {
            longPressSpeedOn = false
            player.setPlaybackSpeed(speed)
            holdSpeedHint = null
        }
    }
    var morePanel by remember { mutableStateOf(false) }
    var statsVisible by remember { mutableStateOf(false) }
    var chaptersVisible by remember { mutableStateOf(false) }
    var timerMinutes by remember { mutableIntStateOf(0) }
    var timerRemainingMs by remember { mutableLongStateOf(0L) }
    var introSkipped by remember { mutableStateOf(false) }
    var outroDismissed by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var miniMode by remember { mutableStateOf(false) }

    BackHandler(enabled = locked || morePanel || chaptersVisible || trackPanel != TrackPanel.NONE) {
        // long：系统返回优先收起当前控制面板，避免选轨时直接离开播放。
        locked = false
        morePanel = false
        chaptersVisible = false
        trackPanel = TrackPanel.NONE
        controlsVisible = true
    }

    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val configuration = LocalConfiguration.current
    val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    // Cropping a landscape video inside a portrait window zooms it past the edges,
    // which reads as "stretched fullscreen"; fall back to letterboxing in portrait.
    val effectiveScaling = if (isPortrait && scaling == 1) 0 else scaling
    val resizeMode = when (effectiveScaling) {
        1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val setVolumeFraction: (Float) -> Unit = { value ->
        volume = value.coerceIn(0f, 1f)
        audioManager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            (volume * maxVolume).roundToInt(),
            0,
        )
    }

    val setBrightnessFraction: (Float) -> Unit = { value ->
        brightness = value.coerceIn(0.01f, 1f)
        val window = activity?.window
        if (window != null) {
            val attrs = window.attributes
            attrs.screenBrightness = brightness
            window.attributes = attrs
        }
    }

    LaunchedEffect(Unit) {
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volume = current.toFloat() / maxVolume
        val attrs = activity?.window?.attributes
        brightness = when {
            prefs.brightness >= 0f -> {
                applyWindowBrightness(prefs.brightness, activity)
                prefs.brightness
            }
            else -> attrs?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
        }
    }

    // The window follows the video's own aspect ratio unless the user pinned an orientation.
    val isPortraitVideo = (plan.videoHeight ?: 0) > (plan.videoWidth ?: 0)
    val originalOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    DisposableEffect(activity, prefs.orientationMode, isPortraitVideo, originalOrientation) {
        if (activity != null) {
            activity.requestedOrientation = when (prefs.orientationMode) {
                1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                else -> if (isPortraitVideo) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }
        }
        onDispose {
            activity?.requestedOrientation = originalOrientation
        }
    }

    DisposableEffect(Unit) {
        val window = activity?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, window.decorView) }
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                android.util.Log.d(
                    "EmbyDebug",
                    "state=$playbackState buffering=${player.playbackState == Player.STATE_BUFFERING} " +
                        "dur=${player.duration}",
                )
                if (playbackState == Player.STATE_READY) {
                    vm.onReady(handle, player.currentPosition)
                    vm.prefetchNextEpisode()
                }
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                applyCurrentTrackSelection()
                tracks.groups.forEach { g ->
                    val formats = (0 until g.length).map { i ->
                        val f = g.mediaTrackGroup.getFormat(i)
                        "${f.sampleMimeType}/${f.codecs}/${f.width}x${f.height}"
                    }
                    android.util.Log.d("EmbyDebug", "track type=${g.type} supported=${g.isSupported} $formats")
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                android.util.Log.e("EmbyDebug", "exo error code=${error.errorCodeName}")
                vm.onPlayerError(handle, error)
            }
        }
        player.addListener(listener)
        onDispose {
            handle.finish(player.currentPosition)
            player.removeListener(listener)
            player.release()
        }
    }

    // Position / state polling loop, also tracks PiP mode.
    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition
            // long：缓冲位置与播放进度同频刷新，避免缓冲轨道因零值而始终不可见。
            bufferedPositionMs = player.bufferedPosition.takeIf { it >= 0L } ?: 0L
            val duration = player.duration
            if (duration > 0) durationMs = duration
            playing = player.isPlaying
            buffering = player.playbackState == Player.STATE_BUFFERING
            inPip = activity?.isInPictureInPictureMode == true
            delay(400)
        }
    }

    // Report progress in regular intervals.
    LaunchedEffect(handle.id) {
        while (true) {
            delay(15_000)
            vm.onProgress(handle, player.currentPosition, !player.isPlaying)
        }
    }

    // Auto-hide controls while playing.
    LaunchedEffect(controlsVisible, playing, seekPreview, trackPanel, morePanel, chaptersVisible) {
        val anyPanelOpen = trackPanel != TrackPanel.NONE || morePanel || chaptersVisible
        if (controlsVisible && playing && seekPreview == null && !anyPanelOpen) {
            delay(3500)
            controlsVisible = false
        }
    }

    // Sleep timer countdown.
    LaunchedEffect(timerMinutes) {
        if (timerMinutes <= 0) {
            timerRemainingMs = 0L
            return@LaunchedEffect
        }
        timerRemainingMs = timerMinutes * 60_000L
        while (timerRemainingMs > 0) {
            delay(1_000)
            timerRemainingMs -= 1_000
        }
        player.pause()
        controlsVisible = true
        hint = "定时关闭已执行"
    }

    // Clear transient gesture hints.
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(900)
            hint = null
        }
    }

    // Auto-enter PiP when the user leaves the app (Android 12+).
    DisposableEffect(activity, playing, inPip) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && activity != null) {
            runCatching {
                activity.setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .setAutoEnterEnabled(playing && !inPip)
                        .build(),
                )
            }
        }
        onDispose { }
    }

    val enterPip: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null && !inPip) {
            runCatching {
                activity.enterPictureInPictureMode(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .build(),
                )
            }
        }
    }

    var playerView by remember(player) { mutableStateOf<PlayerView?>(null) }
    var screenshotInProgress by remember { mutableStateOf(false) }
    val screenshotScope = rememberCoroutineScope()
    val takePlayerScreenshot: () -> Unit = capture@{
        val surface = playerView?.videoSurfaceView as? SurfaceView
        if (surface == null || !surface.holder.surface.isValid || screenshotInProgress) return@capture
        val bitmap = runCatching {
            Bitmap.createBitmap(surface.width.coerceAtLeast(1), surface.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        }.getOrElse {
            Toast.makeText(context, "无法截取当前播放画面", Toast.LENGTH_SHORT).show()
            return@capture
        }
        screenshotInProgress = true
        // long：直接读取视频表面可避开控制层，编码与写盘转到后台，连续点击不会重复占用大图内存。
        runCatching {
            PixelCopy.request(surface, bitmap, { result ->
                if (result != PixelCopy.SUCCESS) {
                    bitmap.recycle()
                    screenshotInProgress = false
                    Toast.makeText(context, "无法截取当前播放画面", Toast.LENGTH_SHORT).show()
                } else {
                    screenshotScope.launch {
                        val saved = runCatching { withContext(Dispatchers.IO) { savePlayerScreenshot(context, bitmap) } }
                            .onFailure { if (it is CancellationException) throw it }
                            .isSuccess
                        Toast.makeText(context, if (saved) "播放截图已保存" else "播放截图保存失败", Toast.LENGTH_SHORT).show()
                    }.invokeOnCompletion {
                        bitmap.recycle()
                        screenshotInProgress = false
                    }
                }
            }, Handler(Looper.getMainLooper()))
        }.onFailure {
            bitmap.recycle()
            screenshotInProgress = false
            Toast.makeText(context, "无法截取当前播放画面", Toast.LENGTH_SHORT).show()
        }
    }

    var seekAccumulator by remember { mutableLongStateOf(0L) }

    val togglePlay: () -> Unit = {
        if (player.isPlaying) player.pause() else player.play()
        controlsVisible = true
    }
    val speedStops = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    fun adjustSpeed(direction: Int) {
        val next = if (direction > 0) {
            speedStops.firstOrNull { it > speed + 0.01f } ?: speedStops.last()
        } else {
            speedStops.lastOrNull { it < speed - 0.01f } ?: speedStops.first()
        }
        speed = next
        vm.setSpeed(next)
        vm.updatePrefs { it.copy(lastSpeed = next) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = if (miniMode) {
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 96.dp)
                    .width(300.dp)
                    .height(169.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black)
            } else {
                Modifier.fillMaxSize()
            },
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    this.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    this.player = player
                    playerView = this
                }
            },
            update = { view ->
                playerView = view
                view.player = player
                view.resizeMode = resizeMode
            },
        )

        // Gesture surface.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .playerGestures(
                    onTap = {
                        if (morePanel || chaptersVisible || trackPanel != TrackPanel.NONE) {
                            morePanel = false
                            chaptersVisible = false
                            trackPanel = TrackPanel.NONE
                        } else {
                            controlsVisible = !controlsVisible
                        }
                    },
                    onDoubleTap = { ratio ->
                        when {
                            ratio < 0.33f -> {
                                player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0))
                                hint = "« 10 秒"
                            }
                            ratio > 0.67f -> {
                                player.seekTo(player.currentPosition + 10_000)
                                hint = "10 秒 »"
                            }
                            else -> togglePlay()
                        }
                        controlsVisible = true
                    },
                    onDragStart = { mode ->
                        controlsVisible = true
                        if (mode == DragMode.SEEK) seekAccumulator = player.currentPosition
                    },
                    onDragSeek = { fraction ->
                        seekAccumulator = (seekAccumulator + fraction * durationMs * 0.5f)
                            .coerceIn(0f, durationMs.toFloat())
                            .toLong()
                        seekPreview = seekAccumulator
                        player.seekTo(seekAccumulator)
                    },
                    onDragVertical = { mode, fraction ->
                        when (mode) {
                            DragMode.VOLUME -> {
                                setVolumeFraction(volume - fraction * 1.2f)
                                hint = "音量 ${(volume * 100).roundToInt()}%"
                            }
                            DragMode.BRIGHTNESS -> {
                                setBrightnessFraction(brightness - fraction * 1.2f)
                                hint = "亮度 ${(brightness * 100).roundToInt()}%"
                            }
                            else -> Unit
                        }
                    },
                    onDragEnd = {
                        seekPreview = null
                        vm.updatePrefs { it.copy(brightness = brightness) }
                    },
                    onPressStart = {
                        pressToken += 1
                        pressStartAt = SystemClock.uptimeMillis()
                        pressMoved = false
                    },
                    onPressMove = { pressMoved = true },
                    onPressEnd = { pressStartAt = null },
                ),
        )

        if (locked) {
            LockOverlay(
                modifier = Modifier.fillMaxSize(),
                onUnlock = {
                    locked = false
                    controlsVisible = true
                },
            )
        }

        // Prefer the server's media segments when the library has them; otherwise fall back to
        // the user's configured number of seconds. Chips only show when the clip is long
        // enough that the window makes sense (a 60s clip would otherwise always show "skip outro").
        val introStart = plan.introStartMs ?: 0L
        val introEnd = plan.introEndMs ?: (prefs.introSeconds * 1000L)
        val outroStart = plan.creditsStartMs ?: (durationMs - prefs.outroSeconds * 1000L)
        val introUsable = introEnd > introStart && durationMs > introEnd + 15_000L
        val outroUsable = outroStart > 0L && durationMs > outroStart + 5_000L
        val introWindow = prefs.skipIntro && !introSkipped && introUsable &&
            positionMs in introStart..introEnd
        val outroWindow = !outroDismissed && outroUsable &&
            positionMs in outroStart..(durationMs - 1_000L)

        if (introWindow && !locked) {
            SkipChip(
                text = if (plan.introEndMs != null) "跳过片头" else "跳过片头（${prefs.introSeconds}s）",
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.systemGestures)
                    .padding(start = 18.dp, bottom = 190.dp),
                onClick = {
                    player.seekTo(introEnd)
                    introSkipped = true
                },
            )
        }

        if (outroWindow && !locked) {
            SkipChip(
                text = "跳过片尾",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.systemGestures)
                    .padding(end = 18.dp, bottom = 190.dp),
                onClick = {
                    outroDismissed = true
                    player.seekTo(durationMs)
                },
            )
        }

        if (buffering && !inPip) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(44.dp),
            )
        }

        if (notice != null && controlsVisible && !inPip) {
            Text(
                text = notice,
                color = MaterialTheme.colorScheme.secondary,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 76.dp),
            )
        }

        if (statsVisible && !inPip && !locked) {
            val groups = player.currentTracks.groups
            val videoFormat = groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
                ?.takeIf { it.length > 0 }?.mediaTrackGroup?.getFormat(0)
            val audioFormat = groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }
                ?.takeIf { it.length > 0 }?.mediaTrackGroup?.getFormat(0)
            StatsOverlay(
                stats = buildStats(plan.container, videoFormat, audioFormat),
                decodeMode = if (plan.transcode) "服务器转码" else "本机直连",
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 120.dp),
            )
        }

        val activeHint = holdSpeedHint ?: hint
        if (activeHint != null && !locked) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = (-72).dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(activeHint, color = Color.White, fontSize = 16.sp)
                Spacer(Modifier.height(6.dp))
                val fraction = when {
                    activeHint.startsWith("音量") -> volume
                    activeHint.startsWith("亮度") -> brightness
                    else -> null
                }
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .width(140.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.25f),
                    )
                }
            }
        }

        if (seekPreview != null) {
            val info = trickplay
            val thumb = info?.locate(seekPreview!!)?.let { (tile, _, _) ->
                vm.trickplayTileUrl(info.width, tile)
            }
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = (-72).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            if (thumb != null) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 6.dp)
                        .size(width = 240.dp, height = (240 * info.height / info.width.coerceAtLeast(1)).dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black.copy(alpha = 0.6f)),
                ) {
                    AsyncImage(
                        model = thumb,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Text(
                text = "${formatClock(seekPreview!!)} / ${formatClock(durationMs)}",
                color = Color.White,
                fontSize = 18.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
            }
        }

        if (controlsVisible && !inPip && !locked) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f)),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", modifier = Modifier.size(18.dp), tint = PlayerHudColors.primary)
                }
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.44f))
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TopBarIcon(
                        description = if (miniMode) "恢复全屏播放器" else "缩小播放器",
                        onClick = { miniMode = !miniMode },
                    ) { tint ->
                        MiniWindowGlyph(Modifier.size(17.dp), tint, expanded = miniMode)
                    }
                    TopBarIcon(description = "画中画", onClick = { enterPip() }) { tint ->
                        PictureInPictureGlyph(Modifier.size(17.dp), tint)
                    }
                    TopBarIcon(
                        description = "更多播放选项",
                        onClick = {
                            morePanel = !morePanel
                            trackPanel = TrackPanel.NONE
                            chaptersVisible = false
                        },
                    ) { tint ->
                        Canvas(Modifier.size(16.dp)) {
                            val r = size.width * 0.10f
                            val cx = size.width / 2f
                            listOf(0.25f, 0.5f, 0.75f).forEach { ratio ->
                                drawCircle(tint, r, Offset(cx, size.height * ratio))
                            }
                        }
                    }
                }
            }

            TopBarIcon(
                description = "锁定播放控制",
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp),
                surface = Color.Black.copy(alpha = 0.38f),
                onClick = {
                    locked = true
                    controlsVisible = false
                },
            ) { tint ->
                LockGlyph(Modifier.size(18.dp), tint)
            }
            PlayerQuickOption(
                description = "截取播放器画面",
                active = false,
                enabled = !screenshotInProgress,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(y = (-50).dp)
                    .padding(start = 10.dp)
                    .background(Color.Black.copy(alpha = 0.34f), CircleShape),
                onClick = takePlayerScreenshot,
            ) { tint -> ScreenshotGlyph(Modifier.size(18.dp), tint) }

            PlayerSpeedControl(
                speedLabel = formatSpeed(speed),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .windowInsetsPadding(WindowInsets.systemGestures)
                    .padding(end = 10.dp),
                onDecrease = { adjustSpeed(-1) },
                onSelect = {
                    morePanel = false
                    chaptersVisible = false
                    trackPanel = if (trackPanel == TrackPanel.SPEED) TrackPanel.NONE else TrackPanel.SPEED
                },
                onIncrease = { adjustSpeed(1) },
            )

            if (!playing) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f))
                        .clickable(role = Role.Button, onClick = togglePlay)
                        .semantics { contentDescription = "继续播放" },
                    contentAlignment = Alignment.Center,
                ) {
                    PlayPauseGlyph(playing = false, modifier = Modifier.size(26.dp))
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.66f)),
                        ),
                    )
                    .windowInsetsPadding(WindowInsets.systemGestures)
                    .padding(horizontal = 18.dp)
                    .padding(top = 12.dp, bottom = 4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 48.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = playbackTitle,
                        color = PlayerHudColors.primary,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (plan.transcode) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "转码 · ${plan.videoLabel ?: "HLS"}",
                            color = PlayerHudColors.secondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                        )
                    }
                }
                // long：片名放在进度条上方，进度与两侧操作组共享同一底栏对齐线。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val seekPositionMs = seekPreview ?: positionMs
                    val playbackProgress = if (durationMs > 0L) {
                        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val seekProgress = if (durationMs > 0L) {
                        (seekPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val bufferedProgress = if (durationMs > 0L) {
                        maxOf(
                            playbackProgress,
                            (bufferedPositionMs.coerceIn(0L, durationMs).toFloat() / durationMs.toFloat())
                                .coerceIn(0f, 1f),
                        )
                    } else {
                        seekProgress
                    }
                    Text(
                        text = formatClock(seekPreview ?: positionMs),
                        color = PlayerHudColors.primary,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        modifier = Modifier.width(48.dp),
                    )
                    SeekTrack(
                        progress = seekProgress,
                        buffered = bufferedProgress,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .padding(horizontal = 4.dp),
                        onSeek = { fraction ->
                            val target = (fraction * durationMs).toLong()
                            seekPreview = target
                            player.seekTo(target)
                        },
                        onSeekFinished = {
                            seekPreview = null
                            controlsVisible = true
                        },
                    )
                    Text(
                        text = formatClock(durationMs),
                        color = PlayerHudColors.secondary,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        modifier = Modifier.width(48.dp),
                        textAlign = TextAlign.End,
                    )
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.46f))
                            .padding(2.dp),
                    ) {
                        if (plan.seriesId.isNullOrBlank()) {
                            ControlIconButton(
                                label = "",
                                description = "后退10秒",
                                active = false,
                                showLabel = false,
                                onClick = {
                                    player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
                                    hint = "« 10 秒"
                                },
                            ) { tint -> StepSeekGlyph(Modifier.size(21.dp), tint, backward = true) }
                        } else {
                            ControlIconButton(
                                label = "",
                                description = "上一集",
                                active = false,
                                showLabel = false,
                                enabled = previousEpisode != null,
                                onClick = { previousEpisode?.let(onPlayEpisode) },
                            ) { tint -> EpisodeNavigationGlyph(Modifier.size(18.dp), tint, backward = true) }
                        }
                        ControlIconButton(
                            label = "",
                            description = if (playing) "暂停" else "播放",
                            active = false,
                            showLabel = false,
                            onClick = togglePlay,
                        ) { tint ->
                            PlayPauseGlyph(playing = playing, modifier = Modifier.size(18.dp))
                        }
                        if (plan.seriesId.isNullOrBlank()) {
                            ControlIconButton(
                                label = "",
                                description = "快进10秒",
                                active = false,
                                showLabel = false,
                                onClick = {
                                    player.seekTo((player.currentPosition + 10_000L).coerceAtMost(durationMs))
                                    hint = "10 秒 »"
                                },
                            ) { tint -> StepSeekGlyph(Modifier.size(21.dp), tint, backward = false) }
                        } else {
                            ControlIconButton(
                                label = "",
                                description = "下一集",
                                active = false,
                                showLabel = false,
                                enabled = nextEpisode != null,
                                onClick = { nextEpisode?.let(onPlayEpisode) },
                            ) { tint -> EpisodeNavigationGlyph(Modifier.size(18.dp), tint, backward = false) }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.46f))
                            .padding(2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                    PlayerQuickOption(
                        description = "弹幕",
                        active = trackPanel == TrackPanel.DANMU,
                        onClick = {
                            morePanel = false
                            chaptersVisible = false
                            trackPanel = if (trackPanel == TrackPanel.DANMU) TrackPanel.NONE else TrackPanel.DANMU
                        },
                    ) { tint -> DanmuGlyph(Modifier.size(18.dp), tint) }
                    PlayerQuickOption(
                        description = "音轨",
                        active = trackPanel == TrackPanel.AUDIO,
                        enabled = plan.audioTracks.isNotEmpty(),
                        onClick = {
                            morePanel = false
                            chaptersVisible = false
                            trackPanel = if (trackPanel == TrackPanel.AUDIO) TrackPanel.NONE else TrackPanel.AUDIO
                        },
                    ) { tint -> AudioTrackGlyph(Modifier.size(18.dp), tint) }
                    PlayerQuickOption(
                        description = if (selectedSubtitle == null && localSubtitle == null) "字幕，当前关闭" else "字幕，当前开启",
                        active = trackPanel == TrackPanel.SUBTITLE,
                        onClick = {
                            morePanel = false
                            chaptersVisible = false
                            trackPanel = if (trackPanel == TrackPanel.SUBTITLE) TrackPanel.NONE else TrackPanel.SUBTITLE
                        },
                    ) { tint -> SubtitleGlyph(Modifier.size(18.dp), tint) }
                    if (episodeQueue.size > 1 || episodeQueueLoading) {
                        PlayerQuickOption(
                            description = "播放列表，${episodeQueue.size} 集",
                            active = trackPanel == TrackPanel.PLAYLIST,
                            onClick = {
                                morePanel = false
                                chaptersVisible = false
                                trackPanel = if (trackPanel == TrackPanel.PLAYLIST) TrackPanel.NONE else TrackPanel.PLAYLIST
                            },
                        ) { tint -> PlaylistGlyph(Modifier.size(18.dp), tint) }
                    }
                    }
                }
            }

            if (morePanel || chaptersVisible || trackPanel != TrackPanel.NONE) {
                // long：面板打开时空白点击只收起面板，避免触发底下的暂停按钮或播放手势。
                Box(
                    Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) {
                        morePanel = false
                        chaptersVisible = false
                        trackPanel = TrackPanel.NONE
                    },
                )
            }

            if (morePanel) {
                PlayerMorePanel(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.systemGestures)
                        .padding(top = 58.dp, bottom = 68.dp, end = 12.dp),
                    prefs = prefs,
                    timerMinutes = timerMinutes,
                    timerRemainingMinutes = (timerRemainingMs / 60_000L).toInt(),
                    statsVisible = statsVisible,
                    chapterCount = plan.chapters.size,
                    scaling = scaling,
                    onTimerSelected = { minutes ->
                        timerMinutes = minutes
                        morePanel = false
                        if (minutes > 0) hint = "已设置 ${minutes} 分钟后关闭"
                    },
                    onScalingSelected = { index ->
                        scaling = index
                        vm.updatePrefs { it.copy(scaling = index) }
                        morePanel = false
                    },
                    onToggleSkipIntro = { enabled ->
                        vm.updatePrefs { it.copy(skipIntro = enabled) }
                    },
                    onToggleStats = {
                        statsVisible = !statsVisible
                        morePanel = false
                    },
                    externalPlayers = remember { ExternalPlayer.candidates(context).map { it.label } },
                    subtitleSettingsAvailable = true,
                    onOpenSubtitleSettings = {
                        morePanel = false
                        trackPanel = TrackPanel.SUBTITLE_SETTINGS
                    },
                    onOpenExternalPlayer = { label ->
                        val current = player.currentPosition
                        val candidates = ExternalPlayer.candidates(context)
                        val target = candidates.firstOrNull { it.label == label } ?: candidates.firstOrNull()
                        val launched = ExternalPlayer.launch(
                            context = context,
                            url = plan.url,
                            title = plan.title,
                            positionMs = current,
                            packageName = target?.packageName,
                        )
                        if (launched) {
                            // long：转交播放后外部播放器仍在读取该 URL，页面销毁不能停止服务器流。
                            handle.transferOwnership()
                            onBack()
                        } else {
                            hint = "没有可用的外部播放器"
                        }
                    },
                    onOpenChapters = {
                        chaptersVisible = true
                        morePanel = false
                        trackPanel = TrackPanel.NONE
                    },
                )
            }

            if (chaptersVisible) {
                ChapterList(
                    chapters = plan.chapters,
                    positionMs = positionMs,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.systemGestures)
                        .padding(end = 14.dp, bottom = 72.dp)
                        .heightIn(max = (configuration.screenHeightDp - 144).coerceAtLeast(160).dp),
                    onSeek = { target ->
                        player.seekTo(target)
                        chaptersVisible = false
                    },
                )
            }

            if (trackPanel != TrackPanel.NONE) {
                val panelModifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.systemGestures)
                    .padding(end = 14.dp, bottom = 72.dp)
                    .heightIn(max = (configuration.screenHeightDp - 144).coerceAtLeast(160).dp)
                if (trackPanel == TrackPanel.PLAYLIST) {
                    EpisodeQueuePanel(
                        episodes = episodeQueue,
                        currentEpisodeId = plan.itemId,
                        loading = episodeQueueLoading,
                        modifier = panelModifier,
                        onSelect = { episode ->
                            trackPanel = TrackPanel.NONE
                            onPlayEpisode(episode)
                        },
                    )
                } else {
                    TrackPanelContent(
                    modifier = Modifier
                        .then(panelModifier),
                    panel = trackPanel,
                    plan = plan,
                    selectedAudio = selectedAudio,
                    selectedSubtitle = selectedSubtitle,
                    localSubtitleSelected = localSubtitle != null,
                    selectedSubtitleLanguage = prefs.subtitleLanguage,
                    speed = speed,
                    onAudio = { idx ->
                        selectedAudio = idx
                        trackPanel = TrackPanel.NONE
                        applyTrackSelection()
                    },
                    onSubtitle = { idx ->
                        val hadLocalSubtitle = localSubtitle != null
                        val hadAttachedSubtitle = player.currentMediaItem
                            ?.localConfiguration?.subtitleConfigurations?.isNotEmpty() == true
                        val textGroup = player.currentTracks.groups
                            .firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }
                        val position = plan.subtitleTracks.indexOfFirst { it.index == idx }
                        val needsServerSubtitleFile = idx != null &&
                            (textGroup == null || position !in 0 until textGroup.length)
                        selectedSubtitle = idx
                        localSubtitle = null
                        trackPanel = TrackPanel.NONE
                        if (hadLocalSubtitle || hadAttachedSubtitle || needsServerSubtitleFile) {
                            // long：内嵌轨直接切换选择，外挂轨或本地轨则重载源并保留当前位置。
                            reloadSubtitleSource(
                                player,
                                plan,
                                if (needsServerSubtitleFile) serverSubtitleConfiguration(plan, idx) else null,
                            )
                        } else {
                            applyTrackSelection()
                        }
                    },
                    onAddSubtitleFile = {
                        resumeAfterSubtitlePicker = player.playWhenReady
                        subtitleFilePicker.launch(
                            arrayOf("text/*", "application/x-subrip", "application/octet-stream", "application/x-ass", "application/x-ssa"),
                        )
                    },
                    onOpenSubtitleSettings = {
                        trackPanel = if (trackPanel == TrackPanel.SUBTITLE_SETTINGS) TrackPanel.SUBTITLE else TrackPanel.SUBTITLE_SETTINGS
                    },
                    onSubtitleLanguageSelected = { language ->
                        vm.updatePrefs { it.copy(subtitleLanguage = language) }
                        // long：首选字幕语言作用于本次会话后续播放，设置页保留当前位置供用户接着选当前轨道。
                        trackPanel = TrackPanel.SUBTITLE
                    },
                    onSpeed = { value ->
                        speed = value
                        vm.setSpeed(value)
                        vm.updatePrefs { it.copy(lastSpeed = value) }
                        trackPanel = TrackPanel.NONE
                    },
                    onClose = { trackPanel = TrackPanel.NONE },
                )
                }
            }
        }

    }
}

@Composable
private fun TrackPanelContent(
    modifier: Modifier = Modifier,
    panel: TrackPanel,
    plan: PlaybackPlan,
    selectedAudio: Int?,
    selectedSubtitle: Int?,
    localSubtitleSelected: Boolean,
    selectedSubtitleLanguage: String,
    speed: Float,
    onAudio: (Int) -> Unit,
    onSubtitle: (Int?) -> Unit,
    onAddSubtitleFile: () -> Unit,
    onOpenSubtitleSettings: () -> Unit,
    onSubtitleLanguageSelected: (String) -> Unit,
    onSpeed: (Float) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = modifier
            .width(190.dp)
            .heightIn(max = 340.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(PlayerHudColors.panel.copy(alpha = 0.97f))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        when (panel) {
            TrackPanel.AUDIO -> {
                PanelTitle("音轨")
                if (plan.audioTracks.isEmpty()) {
                    PanelEmpty("当前媒体没有可用音轨")
                } else if (plan.audioTracks.size == 1) {
                    plan.audioTracks.firstOrNull()?.let { OptionRow(it.label, selected = true, onClick = { onClose() }) }
                } else {
                    plan.audioTracks.forEach { track ->
                        OptionRow(
                            label = track.label,
                            selected = track.index == selectedAudio,
                            onClick = { onAudio(track.index) },
                        )
                    }
                }
            }
            TrackPanel.SUBTITLE -> {
                PanelTitle("字幕")
                OptionRow(
                    label = "关闭字幕",
                    selected = selectedSubtitle == null && !localSubtitleSelected,
                    onClick = { onSubtitle(null) },
                )
                if (localSubtitleSelected) {
                    OptionRow(
                        label = "本地字幕文件 · 已加载",
                        selected = true,
                        onClick = { onSubtitle(null) },
                    )
                }
                OptionRow(
                    label = "添加字幕文件",
                    selected = false,
                    role = Role.Button,
                    onClick = onAddSubtitleFile,
                )
                OptionRow(
                    label = "字幕设置　›",
                    selected = false,
                    role = Role.Button,
                    onClick = onOpenSubtitleSettings,
                )
                if (plan.subtitleTracks.isEmpty()) {
                    PanelEmpty("这个媒体没有内嵌或外挂字幕")
                } else {
                    plan.subtitleTracks.forEach { track ->
                        val supported = plan.subtitleUrls.containsKey(track.index)
                        OptionRow(
                            label = if (supported) track.label else "${track.label}（图形字幕，暂不支持）",
                            selected = track.index == selectedSubtitle,
                            enabled = supported,
                            onClick = { if (supported) onSubtitle(track.index) },
                        )
                    }
                }
            }
            TrackPanel.SUBTITLE_SETTINGS -> {
                PanelTitle("字幕设置")
                OptionRow(
                    label = "首选语言 · 自动",
                    selected = selectedSubtitleLanguage.isBlank(),
                    onClick = { onSubtitleLanguageSelected("") },
                )
                plan.subtitleTracks
                    .mapNotNull { it.language?.takeIf(String::isNotBlank) }
                    .distinct()
                    .forEach { language ->
                        OptionRow(
                            label = "首选语言 · $language",
                            selected = selectedSubtitleLanguage.equals(language, ignoreCase = true),
                            onClick = { onSubtitleLanguageSelected(language) },
                        )
                    }
                OptionRow(
                    label = "返回字幕列表",
                    selected = false,
                    role = Role.Button,
                    onClick = onOpenSubtitleSettings,
                )
            }
            TrackPanel.DANMU -> {
                PanelTitle("弹幕")
                PanelEmpty("当前播放器暂不支持弹幕播放")
            }
            TrackPanel.PLAYLIST -> Unit
            TrackPanel.SPEED -> {
                PanelTitle("播放速度")
                listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { value ->
                    OptionRow(
                        label = formatSpeed(value),
                        selected = speed == value,
                        onClick = { onSpeed(value) },
                    )
                }
            }
            TrackPanel.NONE -> Unit
        }
    }
}

@Composable
private fun PanelTitle(text: String) {
    Text(
        text = text,
        color = PlayerHudColors.secondary,
        fontSize = 12.sp,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
    )
}

@Composable
private fun PanelEmpty(text: String) {
    Text(
        text = text,
        color = PlayerHudColors.secondary,
        fontSize = 11.sp,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
    )
}

@Composable
private fun OptionRow(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    role: Role = Role.RadioButton,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) PlayerHudColors.selected else Color.Transparent,
            )
            .clickable(enabled = enabled, role = role, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                this.role = role
                if (role == Role.RadioButton) this.selected = selected
                if (!enabled) stateDescription = "不可用"
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = when {
                !enabled -> PlayerHudColors.secondary.copy(alpha = 0.40f)
                selected -> PlayerHudColors.primary
                else -> PlayerHudColors.primary.copy(alpha = 0.92f)
            },
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (selected) {
            Text("✓", color = PlayerHudColors.primary, fontSize = 14.sp)
        }
    }
}

@Composable
private fun TopBarIcon(
    description: String,
    modifier: Modifier = Modifier,
    surface: Color = Color.Transparent,
    onClick: () -> Unit,
    content: @Composable (tint: Color) -> Unit,
) {
    Box(
        modifier = modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(surface)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        content(Color.White.copy(alpha = 0.92f))
    }
}

/** long：细轨道保留 44dp 触控区域，方便横屏拖动且不挤占画面。 */
@Composable
private fun SeekTrack(
    progress: Float,
    buffered: Float,
    modifier: Modifier = Modifier,
    onSeek: (Float) -> Unit,
    onSeekFinished: () -> Unit,
) {
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentOnSeekFinished by rememberUpdatedState(onSeekFinished)
    Box(
        modifier = modifier
            .pointerInput(Unit) {
                // long：按下轨道任意位置即可定位，拖动中连续更新，键盘辅助操作也复用同一进度入口。
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    currentOnSeek((down.position.x / size.width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f))
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            currentOnSeekFinished()
                            break
                        }
                        currentOnSeek((change.position.x / size.width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f))
                        change.consume()
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = "播放进度"
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                setProgress { value ->
                    onSeek(value.coerceIn(0f, 1f))
                    onSeekFinished()
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawSeekTrack(
                progress = progress,
                buffered = buffered,
                trackColor = Color.White.copy(alpha = 0.24f),
                bufferedColor = Color.White.copy(alpha = 0.38f),
                progressColor = Color.White,
                thumbColor = Color.White,
                trackHeight = 3.dp.toPx(),
                thumbRadius = 7.dp.toPx(),
            )
        }
    }
}

/** Player action button: small glyph above a compact label, GSY-style. */
@Composable
private fun ControlIconButton(
    label: String,
    description: String = label,
    active: Boolean,
    showLabel: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable (tint: Color) -> Unit,
) {
    val tint = if (enabled) PlayerHudColors.primary else PlayerHudColors.secondary.copy(alpha = 0.35f)
    Column(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (active) PlayerHudColors.selected else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
                if (active) stateDescription = "已选中"
                if (!enabled) stateDescription = "不可用"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            content(tint)
        }
        if (showLabel) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                color = tint.copy(alpha = if (active) 1f else 0.82f),
                fontSize = 10.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ControlChip(
    label: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = if (enabled) 0.14f else 0.06f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = if (enabled) 0.85f else 0.35f),
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = value,
            color = if (enabled) MaterialTheme.colorScheme.secondary else Color.White.copy(alpha = 0.35f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

private fun formatSpeed(speed: Float): String {
    val text = if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()
    return "${text}x"
}

private fun buildMediaItem(
    plan: PlaybackPlan,
    subtitleConfiguration: MediaItem.SubtitleConfiguration? = null,
): MediaItem {
    val builder = MediaItem.Builder().setUri(plan.url)
    subtitleConfiguration?.let { builder.setSubtitleConfigurations(listOf(it)) }
    return builder.build()
}

private const val LOCAL_SUBTITLE_TRACK_ID = "emby-local-subtitle"

private fun reloadSubtitleSource(
    player: ExoPlayer,
    plan: PlaybackPlan,
    subtitleConfiguration: MediaItem.SubtitleConfiguration?,
) {
    val position = player.currentPosition
    val wasPlaying = player.playWhenReady
    player.setMediaItem(buildMediaItem(plan, subtitleConfiguration))
    player.seekTo(position)
    player.prepare()
    player.playWhenReady = wasPlaying
}

private fun serverSubtitleConfiguration(
    plan: PlaybackPlan,
    subtitleIndex: Int,
): MediaItem.SubtitleConfiguration? {
    val url = plan.subtitleUrls[subtitleIndex] ?: return null
    val track = plan.subtitleTracks.firstOrNull { it.index == subtitleIndex }
    return MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
        .setId("emby-subtitle-$subtitleIndex")
        .setMimeType(subtitleMime(track?.codec))
        .setLanguage(track?.language ?: "und")
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .build()
}

private fun savePlayerScreenshot(context: Context, bitmap: Bitmap) {
    val filename = "Emby-${System.currentTimeMillis()}.png"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Emby")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("无法创建截图文件")
        try {
            resolver.openOutputStream(uri)?.use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "无法保存截图" }
            } ?: error("无法写入截图文件")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) > 0) { "无法发布截图" }
        } catch (error: Exception) {
            // long：失败时撤销本次创建的媒体库记录，防止留下未发布或部分写入的图片。
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    } else {
        // long：旧系统保存到应用自己的相册目录，避免为了单次截图申请整库写入权限。
        val folder = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: error("截图目录不可用")
        check(folder.exists() || folder.mkdirs()) { "无法创建截图目录" }
        val file = File(folder, filename)
        try {
            file.outputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "无法保存截图" }
            }
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }
}

private fun localSubtitleConfiguration(context: Context, uri: Uri): MediaItem.SubtitleConfiguration {
    // long：文档 URI 的 ID 可能没有扩展名，以提供方的显示名称判断格式，兼容下载和云盘文件。
    val filename = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    val mime = when (context.contentResolver.getType(uri)) {
        MimeTypes.TEXT_VTT -> MimeTypes.TEXT_VTT
        MimeTypes.TEXT_SSA, "application/x-ass", "application/x-ssa" -> MimeTypes.TEXT_SSA
        MimeTypes.APPLICATION_TTML -> MimeTypes.APPLICATION_TTML
        else -> subtitleMime(filename?.substringAfterLast('.', ""))
    }
    return MediaItem.SubtitleConfiguration.Builder(uri)
        .setId(LOCAL_SUBTITLE_TRACK_ID)
        .setMimeType(mime)
        .setLanguage("und")
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .build()
}

private fun subtitleMime(codec: String?): String = when (codec?.lowercase()) {
    "webvtt", "vtt" -> MimeTypes.TEXT_VTT
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    "ttml" -> MimeTypes.APPLICATION_TTML
    else -> MimeTypes.APPLICATION_SUBRIP
}

private enum class TrackPanel { NONE, AUDIO, SUBTITLE, SUBTITLE_SETTINGS, SPEED, DANMU, PLAYLIST }

private fun applyWindowBrightness(value: Float, activity: Activity?) {
    val window = activity?.window ?: return
    val attrs = window.attributes
    attrs.screenBrightness = value.coerceIn(0.01f, 1f)
    window.attributes = attrs
}

@Composable
private fun PlayPauseGlyph(playing: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        if (playing) {
            val barWidth = size.width * 0.3f
            val radius = CornerRadius(2f, 2f)
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(size.width * 0.06f, 0f),
                size = Size(barWidth, size.height),
                cornerRadius = radius,
            )
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(size.width * 0.64f, 0f),
                size = Size(barWidth, size.height),
                cornerRadius = radius,
            )
        } else {
            val path = Path().apply {
                moveTo(size.width * 0.12f, 0f)
                lineTo(size.width * 0.95f, size.height * 0.5f)
                lineTo(size.width * 0.12f, size.height)
                close()
            }
            drawPath(path, Color.White)
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.playerGestures(
    onTap: () -> Unit,
    onDoubleTap: (Float) -> Unit,
    onDragStart: (DragMode) -> Unit,
    onDragSeek: (Float) -> Unit,
    onDragVertical: (DragMode, Float) -> Unit,
    onDragEnd: () -> Unit,
    onPressStart: () -> Unit,
    onPressMove: () -> Unit,
    onPressEnd: () -> Unit,
): Modifier {
    // long：播放进度与弹层状态会持续变化，手势协程读取最新回调且不打断正在进行的拖动。
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragSeek by rememberUpdatedState(onDragSeek)
    val currentOnDragVertical by rememberUpdatedState(onDragVertical)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnPressStart by rememberUpdatedState(onPressStart)
    val currentOnPressMove by rememberUpdatedState(onPressMove)
    val currentOnPressEnd by rememberUpdatedState(onPressEnd)
    return this.pointerInput(Unit) {
        var lastTapTime = 0L
        var lastTapPos = Offset.Zero
        var lastTapRatio = 0f

        while (true) {
            var activeMode: DragMode = DragMode.SEEK
            var accumulated = Offset.Zero
            var last = Offset.Zero
            var dragging = false
            var downPos = Offset.Zero

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                downPos = down.position
                last = down.position
                accumulated = Offset.Zero
                dragging = false
                currentOnPressStart()

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break

                    if (!change.pressed) {
                        currentOnPressEnd()
                        if (dragging) {
                            currentOnDragEnd()
                        } else {
                            val now = SystemClock.uptimeMillis()
                            if (now - lastTapTime < 300 &&
                                (downPos - lastTapPos).getDistance() < 120f
                            ) {
                                lastTapTime = 0
                                currentOnDoubleTap(lastTapRatio)
                            } else {
                                lastTapTime = now
                                lastTapPos = downPos
                                lastTapRatio = downPos.x / size.width.toFloat()
                                currentOnTap()
                            }
                        }
                        break
                    }

                    val delta = change.position - last
                    last = change.position
                    accumulated += delta
                    if (accumulated.getDistance() > 8f) currentOnPressMove()

                    if (!dragging && accumulated.getDistance() > viewConfiguration.touchSlop) {
                        dragging = true
                        activeMode = when {
                            abs(accumulated.x) > abs(accumulated.y) -> DragMode.SEEK
                            down.position.x > size.width / 2f -> DragMode.VOLUME
                            else -> DragMode.BRIGHTNESS
                        }
                        currentOnDragStart(activeMode)
                    }

                    if (dragging) {
                        when (activeMode) {
                            DragMode.SEEK -> currentOnDragSeek(delta.x / size.width.toFloat())
                            DragMode.VOLUME, DragMode.BRIGHTNESS ->
                                currentOnDragVertical(activeMode, delta.y / size.height.toFloat())
                        }
                        change.consume()
                    }
                }
            }
        }
    }
}
