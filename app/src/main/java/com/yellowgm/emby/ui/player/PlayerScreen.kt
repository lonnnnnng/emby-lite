@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.app.Activity
import android.app.ActivityManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Typeface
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
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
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
import androidx.compose.ui.layout.onGloballyPositioned
import coil3.compose.AsyncImage
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.ChapterMarker
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.PlaybackPrefs
import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.data.PlayerControlPreferences
import com.yellowgm.emby.data.ThumbnailFrame
import com.yellowgm.emby.data.ThumbnailSet
import com.yellowgm.emby.data.TrackOption
import com.yellowgm.emby.data.languageMatch
import com.yellowgm.emby.data.preferredLanguageTrack
import com.yellowgm.emby.data.ChapterVisibility
import com.yellowgm.emby.data.PlaybackOrientation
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
    private val sourceId: String? = null,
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
    internal val diagnostics = PlaybackDiagnostics.start()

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
                diagnostics.record("协商播放 转码=$forceTranscode")
                loadEpisodeQueue(detail.seriesId.takeIf { detail.type == "Episode" })
                val plan = repository.resolvePlayback(
                    item = detail,
                    forceTranscode = forceTranscode,
                    audioStreamIndex = audioIndex,
                    subtitleStreamIndex = subtitleIndex,
                    session = session,
                    mediaSourceId = _state.value.plan?.mediaSourceId ?: sourceId,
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
                    diagnostics.record("协商失败 ${error.javaClass.simpleName}")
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
        if (plan.transcode || forceTranscodeNext) {
            _state.value = _state.value.copy(error = "播放失败：服务器转码也未能返回可播放的视频流")
            return
        }
        _state.value = _state.value.copy(
            notice = "直连播放失败，已切换服务器转码",
            loading = true,
        )
        reload(forceTranscode = true)
    }

    suspend fun thumbnailSet(handle: PlaybackHandle): ThumbnailSet = repository.thumbnailSet(handle.session, handle.plan)

    fun thumbnailUrl(handle: PlaybackHandle, frame: ThumbnailFrame): String =
        repository.thumbnailUrl(handle.session, handle.plan, frame)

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
    sourceId: String?,
    onBack: () -> Unit,
    onPlayEpisode: (EmbyItem) -> Unit,
) {
    val vm: PlayerViewModel = viewModel(
        key = "player-$itemId",
        factory = viewModelFactory { initializer { PlayerViewModel(repository, itemId, sourceId) } },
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
                Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
                    ExportPlaybackDiagnostics(vm.diagnostics)
                }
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

private const val MIN_SPEED_TENTHS = 1
private const val NORMAL_SPEED_TENTHS = 10
private const val MAX_SPEED_TENTHS = 80
private const val HOLD_SPEED_DELAY_MS = 420L

@OptIn(ExperimentalLayoutApi::class)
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
        val loadControl = DefaultLoadControl.Builder()
            // long：定位后尽快续播，流量跟不上时仍按原门槛积累缓冲，避免反复卡顿。
            .setBufferDurationsMs(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                1_000,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .apply {
                // long：直连保留最近的关键帧和样本，短距离回退可复用已有数据。
                if (!plan.transcode && context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == false) {
                    setBackBuffer(15_000, true)
                }
            }
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            // long：复用 OkHttp 处理 Emby 网络流，同时让本地字幕通过 Android content/file provider 读取。
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    androidx.media3.datasource.DefaultDataSource.Factory(context, httpFactory),
                ),
            )
            .build()
            .apply {
                addAnalyticsListener(vm.diagnostics.analyticsListener())
                val subtitle = plan.defaultSubtitleIndex?.let { initialSubtitleConfiguration(plan, it) }
                setMediaItem(buildMediaItem(plan, subtitle))
                if (plan.startPositionMs > 0) seekTo(plan.startPositionMs)
                prepare()
                playWhenReady = true
            }
    }

    var trackPanel by remember { mutableStateOf(TrackPanel.NONE) }
    var selectedAudio by remember(handle.id) {
        mutableStateOf(
            plan.initialAudioIndex
                ?: plan.audioTracks.firstOrNull { it.isDefault }?.index
                ?: plan.audioTracks.firstOrNull()?.index,
        )
    }
    var selectedSubtitle by remember(handle.id) { mutableStateOf(plan.defaultSubtitleIndex) }
    var localSubtitle by remember(handle.id) { mutableStateOf<MediaItem.SubtitleConfiguration?>(null) }
    var resumeAfterSubtitlePicker by remember { mutableStateOf(false) }
    var subtitlePickerOpen by remember { mutableStateOf(false) }
    val subtitleFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        subtitlePickerOpen = false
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
    var speedTenths by remember {
        // long：把旧版保存的倍速对齐到 0.1x 档位，避免显示值与实际速度不同。
        val savedSpeed = prefs.lastSpeed.takeIf { prefs.rememberSpeed && it.isFinite() }
        val savedTenths = savedSpeed?.let { (it * 10).roundToInt().coerceIn(MIN_SPEED_TENTHS, MAX_SPEED_TENTHS) }
        mutableIntStateOf(savedTenths ?: NORMAL_SPEED_TENTHS)
    }
    val speed = speedTenths / 10f

    fun selectSpeed(tenths: Int) {
        if (tenths == speedTenths) return
        speedTenths = tenths
        val newSpeed = tenths / 10f
        vm.setSpeed(newSpeed)
        vm.updatePrefs { it.copy(lastSpeed = newSpeed) }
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
        val subtitlePos = plan.subtitleTracks.filterNot(TrackOption::isExternal).indexOfFirst { it.index == selectedSubtitle }
        val params = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (!plan.transcode || audioFlattened.size > 1) {
            val audioLanguage = plan.audioTracks.getOrNull(audioPos)?.language.orEmpty()
            val trackAtPosition = audioFlattened.getOrNull(audioPos)
            val matchingTracks = audioFlattened.filter { (group, index) ->
                languageMatch(audioLanguage, group.getFormat(index).language) > 0
            }
            val chosen = if (trackAtPosition in matchingTracks) trackAtPosition else
                preferredLanguageTrack(matchingTracks, audioLanguage) { (group, index) -> group.getFormat(index).language }
                    ?: trackAtPosition
            chosen?.let { (group, index) -> params.setOverrideForType(TrackSelectionOverride(group, index)) }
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

    LaunchedEffect(player, speed) {
        player.setPlaybackSpeed(speed)
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var positionMs by remember(player) { mutableLongStateOf(plan.startPositionMs) }
    var bufferedPositionMs by remember(player) { mutableLongStateOf(plan.startPositionMs) }
    var durationMs by remember(player) { mutableLongStateOf(plan.durationMs) }
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var playbackEnded by remember(player) { mutableStateOf(player.playbackState == Player.STATE_ENDED) }
    var buffering by remember(player) { mutableStateOf(player.playbackState == Player.STATE_BUFFERING) }
    var showBufferingIndicator by remember(player) { mutableStateOf(false) }
    var seekPreview by remember(player) { mutableStateOf<Long?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    var inPip by remember { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    var volume by remember { mutableFloatStateOf(0f) }
    var brightness by remember { mutableFloatStateOf(0.5f) }
    val controls = prefs.controls
    var scaling by remember { mutableIntStateOf(if (controls.rememberScaling) prefs.scaling else 0) }
    var longPressSpeedOn by remember(player) { mutableStateOf(false) }
    var pressStartAt by remember(player) { mutableStateOf<Long?>(null) }
    var pressMoved by remember(player) { mutableStateOf(false) }
    var pressToken by remember(player) { mutableIntStateOf(0) }
    var thumbnails by remember(handle.id) { mutableStateOf<ThumbnailSet?>(null) }
    // Stays visible for the whole long press; the transient [hint] is for one-shot toasts.
    var holdSpeedHint by remember(player) { mutableStateOf<String?>(null) }

    LaunchedEffect(handle.id, controls.showProgressThumbnails) {
        thumbnails = null
        if (!controls.showProgressThumbnails) return@LaunchedEffect
        thumbnails = try {
            vm.thumbnailSet(handle)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    // Long-press to speed up: a timer watches the press instead of pointer events, because
    // a stationary finger produces no events at all.
    LaunchedEffect(pressToken, pressMoved, pressStartAt, controls.longPressEnabled) {
        val started = pressStartAt ?: return@LaunchedEffect
        if (pressMoved || !controls.longPressEnabled) return@LaunchedEffect
        delay(HOLD_SPEED_DELAY_MS)
        if (pressStartAt == started && !pressMoved) {
            longPressSpeedOn = true
            val held = (prefs.longPressSpeed * 10).roundToInt().coerceIn(MIN_SPEED_TENTHS, MAX_SPEED_TENTHS)
            player.setPlaybackSpeed(held / 10f)
            holdSpeedHint = "临时倍速 ${formatSpeed(held)}"
        }
    }

    // Restore as soon as the finger leaves (or if the release event was lost).
    LaunchedEffect(pressStartAt, controls.longPressEnabled) {
        if ((pressStartAt == null || !controls.longPressEnabled) && longPressSpeedOn) {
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
    var locked by remember { mutableStateOf(false) }
    var fillScreen by remember { mutableStateOf(false) }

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
    // long：全屏按钮临时等比放大画面，恢复后继续使用播放设置里的画面比例。
    val resizeMode = when {
        inPip -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        fillScreen || effectiveScaling == 1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        effectiveScaling == 2 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val displayCutout = WindowInsets.displayCutout
    val cutoutTop = with(density) { displayCutout.getTop(density).toDp() }
    val statusBarTop = with(density) { WindowInsets.statusBarsIgnoringVisibility.getTop(density).toDp() }
    val safeBottom = with(density) {
        WindowInsets.systemGestures.union(displayCutout).getBottom(density).toDp()
    }
    // long：竖屏为系统状态栏留位，横屏为自定义状态栏留位，上下按钮使用相同的边距。
    val hudTopMargin = if (isPortrait) maxOf(cutoutTop, statusBarTop) + 8.dp else cutoutTop + 24.dp
    val hudVerticalMargin = maxOf(hudTopMargin, safeBottom + 4.dp)
    // long：两侧点按控件共用同一屏边距，只在实体开孔占用屏边时同步让位。
    val horizontalCutout = with(density) {
        maxOf(displayCutout.getLeft(density, layoutDirection), displayCutout.getRight(density, layoutDirection)).toDp()
    }
    val hudHorizontal = Modifier.padding(horizontal = maxOf(PlayerHudHorizontalMargin, horizontalCutout))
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
            controls.rememberBrightness && prefs.brightness >= 0f -> {
                applyWindowBrightness(prefs.brightness, activity)
                prefs.brightness
            }
            else -> attrs?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
        }
    }
    DisposableEffect(activity?.window) {
        val window = activity?.window
        val original = window?.attributes?.screenBrightness
        // long：亮度覆盖只属于播放窗口，离开时还给系统，关闭记忆后下次不会继承上个视频的亮度。
        onDispose {
            if (window != null && original != null) {
                val attrs = window.attributes
                attrs.screenBrightness = original
                window.attributes = attrs
            }
        }
    }

    // The window follows the video's own aspect ratio unless the user pinned an orientation.
    val isPortraitVideo = (plan.videoHeight ?: 0) > (plan.videoWidth ?: 0)
    val originalOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    DisposableEffect(activity, prefs.orientationMode, isPortraitVideo, originalOrientation) {
        if (activity != null) {
            activity.requestedOrientation = when (PlaybackOrientation.fromId(prefs.orientationMode)) {
                PlaybackOrientation.SENSOR_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                PlaybackOrientation.SENSOR_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                PlaybackOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                PlaybackOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                PlaybackOrientation.FULL_SENSOR -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                PlaybackOrientation.VIDEO -> if (isPortraitVideo) {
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

    val window = activity?.window
    val insetsController = remember(window) {
        window?.let { WindowInsetsControllerCompat(it, it.decorView) }
    }
    LaunchedEffect(insetsController, isPortrait, inPip) {
        val controller = insetsController ?: return@LaunchedEffect
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.navigationBars())
        if (isPortrait && !inPip) controller.show(WindowInsetsCompat.Type.statusBars())
        else controller.hide(WindowInsetsCompat.Type.statusBars())
    }
    DisposableEffect(insetsController) {
        onDispose { insetsController?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && activity?.isInPictureInPictureMode != true) {
                player.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(activity) {
        val host = activity as? ComponentActivity
        val listener = Consumer<PictureInPictureModeChangedInfo> { info ->
            // long：用系统回调收起控制层，避免等进度轮询时把控件一起带进小窗。
            inPip = info.isInPictureInPictureMode
            if (inPip) {
                morePanel = false
                chaptersVisible = false
                trackPanel = TrackPanel.NONE
            } else {
                controlsVisible = true
            }
        }
        host?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { host?.removeOnPictureInPictureModeChangedListener(listener) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                android.util.Log.d(
                    "EmbyDebug",
                    "state=$playbackState buffering=${player.playbackState == Player.STATE_BUFFERING} " +
                        "dur=${player.duration}",
                )
                if (playbackState == Player.STATE_READY) {
                    vm.onReady(handle, player.currentPosition)
                    vm.prefetchNextEpisode()
                }
                playbackEnded = playbackState == Player.STATE_ENDED
                if (playbackEnded) controlsVisible = true
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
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

    LaunchedEffect(player, playbackEnded, nextEpisode?.id) {
        // long：等待可播放的下一集，与手动切集共用导航，旧播放器会按原流程上报并释放。
        if (playbackEnded && player.playWhenReady && nextEpisode != null) {
            onPlayEpisode(nextEpisode)
        }
    }

    // Position / state polling loop.
    LaunchedEffect(player) {
        while (true) {
            positionMs = player.currentPosition
            // long：缓冲位置与播放进度同频刷新，避免缓冲轨道因零值而始终不可见。
            bufferedPositionMs = player.bufferedPosition.takeIf { it >= 0L } ?: 0L
            val duration = player.duration
            if (duration > 0) durationMs = duration
            delay(400)
        }
    }

    LaunchedEffect(player, buffering) {
        // long：短暂定位不闪现转圈，超过半秒的实际缓冲再提示等待。
        if (buffering) delay(500)
        showBufferingIndicator = buffering
    }

    // Report progress in regular intervals.
    LaunchedEffect(handle.id) {
        while (true) {
            delay(15_000)
            vm.onProgress(handle, player.currentPosition, !player.isPlaying)
        }
    }

    // long：按住画面时暂停自动隐藏，松手或调整倍速后重新留出五秒操作时间。
    LaunchedEffect(
        controlsVisible, playing, seekPreview, trackPanel, morePanel, chaptersVisible, speedTenths, pressToken, pressStartAt,
    ) {
        val anyPanelOpen = trackPanel != TrackPanel.NONE || morePanel || chaptersVisible
        if (controlsVisible && playing && seekPreview == null && !anyPanelOpen && pressStartAt == null) {
            val lastPress = pressToken
            delay(5_000)
            if (pressToken == lastPress && pressStartAt == null) controlsVisible = false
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

    val supportsPip = activity != null && remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    val videoWidth = plan.videoWidth ?: 0
    val videoHeight = plan.videoHeight ?: 0
    val pipRatio = remember(videoWidth, videoHeight) {
        val ratio = videoWidth.toFloat() / videoHeight
        if (ratio in 0.42f..2.38f) Rational(videoWidth, videoHeight) else Rational(16, 9)
    }
    // long：进后台只在正在播放时自动进入小窗，退出播放器后恢复普通的返回桌面行为。
    DisposableEffect(activity, supportsPip, pipRatio, playing, inPip, controls.autoPictureInPicture) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supportsPip) {
            runCatching {
                activity.setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(pipRatio)
                        .setAutoEnterEnabled(controls.autoPictureInPicture && playing && !inPip)
                        .build(),
                )
            }
        }
        onDispose { }
    }
    DisposableEffect(activity, supportsPip) {
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supportsPip) {
                runCatching {
                    activity.setPictureInPictureParams(
                        PictureInPictureParams.Builder().setAutoEnterEnabled(false).build(),
                    )
                }
            }
        }
    }
    val enterPip: () -> Unit = {
        if (supportsPip && !inPip) {
            val entered = runCatching {
                activity.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(pipRatio).build())
            }.getOrDefault(false)
            if (!entered) hint = "无法进入画中画，请检查系统的画中画权限"
        }
    }
    val currentEnterPip by rememberUpdatedState(enterPip)
    DisposableEffect(activity, supportsPip, player, controls.autoPictureInPicture) {
        // long：Android 11 及更早版本需要拦截用户离开，其他后台路径仍由生命周期暂停。
        val host = (activity as? ComponentActivity)?.takeIf {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S && supportsPip && controls.autoPictureInPicture
        }
        val listener = Runnable { if (player.isPlaying && !subtitlePickerOpen) currentEnterPip() }
        host?.addOnUserLeaveHintListener(listener)
        onDispose { host?.removeOnUserLeaveHintListener(listener) }
    }

    var playerView by remember(player) { mutableStateOf<PlayerView?>(null) }
    val fontUri = prefs.options.subtitles.fontUri
    var subtitleFont by remember(fontUri) { mutableStateOf<Typeface?>(null) }
    LaunchedEffect(context, fontUri) {
        subtitleFont = fontUri?.let { uri ->
            withContext(Dispatchers.IO) { loadSubtitleFont(context, Uri.parse(uri)) }
        }
    }
    LaunchedEffect(playerView, prefs.options.subtitles, subtitleFont) {
        playerView?.subtitleView?.applyAppearance(prefs.options.subtitles, subtitleFont)
    }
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

    var dragSeekOriginMs by remember(player) { mutableLongStateOf(0L) }

    fun seekToPosition(requestedMs: Long, revealControls: Boolean = true): Boolean {
        if (!player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)) return false
        val targetMs = requestedMs.coerceIn(0L, durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
        player.seekTo(targetMs)
        // long：松手立即以播放器的新位置接续进度条，避免等轮询时先跳回旧位置。
        positionMs = player.currentPosition
        bufferedPositionMs = player.bufferedPosition.takeIf { it >= 0L } ?: positionMs
        if (revealControls) controlsVisible = true
        return true
    }

    val togglePlay: () -> Unit = {
        when {
            player.playbackState == Player.STATE_ENDED -> {
                player.seekToDefaultPosition()
                player.play()
            }
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
    }
    val showHud = controlsVisible && !inPip && !locked
    fun stepSeek(backward: Boolean, revealControls: Boolean = true) {
        val seconds = if (backward) controls.rewindSeconds else controls.forwardSeconds
        val delta = seconds * if (backward) -1_000L else 1_000L
        if (seekToPosition(player.currentPosition + delta, revealControls)) {
            hint = if (backward) "« $seconds 秒" else "$seconds 秒 »"
        }
    }
    // long：服务端没有片头标记时使用本地设置，短片避免在几乎全程显示提示。
    val introStart = plan.introStartMs ?: 0L
    val introEnd = plan.introEndMs ?: (prefs.introSeconds * 1000L)
    val introUsable = introEnd > introStart && durationMs > introEnd + 15_000L
    val introWindow = prefs.skipIntro && !introSkipped && introUsable && positionMs in introStart..introEnd
    LaunchedEffect(player, prefs.options.autoSkipIntro, positionMs, playing, durationMs, seekPreview) {
        // long：自动跳过只认完整且有效的服务器片头区间，手动按钮的秒数不能触发自动定位。
        val end = autoIntroTarget(plan, durationMs, positionMs)
        if (prefs.options.autoSkipIntro && !introSkipped && playing && seekPreview == null && end != null) {
            if (seekToPosition(end, revealControls = false)) introSkipped = true
        }
    }
    val chapters = when (prefs.options.chapterVisibility) {
        ChapterVisibility.ALWAYS -> plan.chapters
        ChapterVisibility.WITH_IMAGES -> plan.chapters.takeIf { markers -> markers.any { it.imageUrl != null } }.orEmpty()
        ChapterVisibility.HIDDEN -> emptyList()
    }
    val gestureSafety = remember { PlayerGestureSafety() }
    // long：锁定和画中画期间停止接收背景手势，避免误触改变当前播放状态。
    val videoGestures = if (!locked && !inPip) {
        Modifier.playerGestures(
            gestureSafety = gestureSafety,
            controls = controls,
            player = player,
            isHolding = { longPressSpeedOn },
            onHoldDrag = { fraction ->
                val held = ((prefs.longPressSpeed * 10).roundToInt() + (fraction * 40f).roundToInt())
                    .coerceIn(MIN_SPEED_TENTHS, MAX_SPEED_TENTHS)
                if (player.playbackParameters.speed != held / 10f) player.setPlaybackSpeed(held / 10f)
                holdSpeedHint = "临时倍速 ${formatSpeed(held)}"
            },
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
                // long：双击只操作视频，工具栏继续保持双击之前的显示状态。
                when {
                    ratio < 0.33f -> if (controls.doubleTapSeek) stepSeek(backward = true, revealControls = false)
                    ratio > 0.67f -> if (controls.doubleTapSeek) stepSeek(backward = false, revealControls = false)
                    else -> if (controls.doubleTapPlayPause) togglePlay()
                }
            },
            onDragStart = { mode ->
                controlsVisible = true
                if (mode == DragMode.SEEK) dragSeekOriginMs = player.currentPosition
            },
            onDragSeek = { fraction ->
                if (durationMs > 0L) {
                    val offsetMs = (fraction * durationMs.toDouble() * 0.5).toLong()
                    seekPreview = (dragSeekOriginMs + offsetMs).coerceIn(0L, durationMs)
                }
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
            onDragEnd = { mode, completed ->
                when (mode) {
                    DragMode.SEEK -> {
                        if (completed) seekPreview?.let(::seekToPosition)
                        seekPreview = null
                    }
                    DragMode.BRIGHTNESS -> if (controls.rememberBrightness) vm.updatePrefs { it.copy(brightness = brightness) }
                    DragMode.VOLUME -> Unit
                }
            },
            onPressStart = {
                pressToken += 1
                pressStartAt = SystemClock.uptimeMillis()
                pressMoved = false
            },
            onPressMove = { pressMoved = true },
            onPressEnd = {
                pressStartAt = null
                if (longPressSpeedOn) {
                    longPressSpeedOn = false
                    player.setPlaybackSpeed(speed)
                    holdSpeedHint = null
                }
            },
        )
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { gestureSafety.playerCoordinates = it }
            .then(videoGestures),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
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

        if (isPortrait && !inPip) {
            // long：竖屏填充后视频可能延伸到系统时间下方，顶部渐变保留系统图标的对比度。
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(maxOf(cutoutTop, statusBarTop) + 12.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent))),
            )
        }

        if (introWindow && !locked && !inPip) {
            SkipChip(
                text = if (plan.introEndMs != null) "跳过片头" else "跳过片头（${prefs.introSeconds}s）",
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.systemGestures)
                    .padding(start = 18.dp, bottom = 190.dp)
                    .then(gestureSafety.control()),
                onClick = {
                    if (seekToPosition(introEnd)) introSkipped = true
                },
            )
        }

        if (buffering && showBufferingIndicator && seekPreview == null && !inPip) {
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
        if (activeHint != null && !locked && !inPip) {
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

        if (seekPreview != null && !inPip) {
            val thumbnailSet = thumbnails?.takeIf { controls.showProgressThumbnails }
            val frame = thumbnailSet?.frameAt(seekPreview!!)
            val thumb = remember(handle.id, frame) { frame?.let { vm.thumbnailUrl(handle, it) } }
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = (-72).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            if (thumb != null && thumbnailSet != null) {
                val ratio = thumbnailSet.aspectRatio.takeIf { it.isFinite() && it in .4f..4f } ?: 16f / 9f
                Box(
                    modifier = Modifier
                        .padding(bottom = 6.dp)
                        .size(width = 200.dp, height = (200 / ratio).coerceIn(56f, 160f).dp)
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

        val panelOpen = morePanel || chaptersVisible || trackPanel != TrackPanel.NONE
        if (showHud && !panelOpen && seekPreview == null && holdSpeedHint == null &&
            !(buffering && showBufferingIndicator) && (controls.showCenterButton || controls.showSideButtons)
        ) {
            val pauseAction = playing || player.playWhenReady && !playbackEnded
            PlayerCenterControls(
                modifier = Modifier.align(Alignment.Center),
                safety = gestureSafety,
                controls = controls,
                pauseAction = pauseAction,
                onPlay = togglePlay,
                onSeek = { stepSeek(it) },
            )
        }

        if (showHud && panelOpen) {
            // long：收起面板的遮罩位于工具栏下面，空白处关闭面板，工具栏仍可直接切换面板。
            Box(
                Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) {
                    morePanel = false
                    chaptersVisible = false
                    trackPanel = TrackPanel.NONE
                },
            )
        }

        if (!inPip && (showHud || locked)) {
            PlayerSideControls(
                locked = locked,
                screenshotEnabled = !screenshotInProgress,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(y = -(PlayerHudButtonHeight / 2))
                    .then(hudHorizontal)
                    .then(gestureSafety.control()),
                onScreenshot = takePlayerScreenshot,
                onToggleLock = {
                    locked = !locked
                    controlsVisible = !locked
                    pressStartAt = null
                    seekPreview = null
                },
            )
        }

        if (showHud) {
            if (!isPortrait && (controls.showStatusTime || controls.showStatusSpeed || controls.showStatusBattery)) {
                PlayerStatusBar(
                    showTime = controls.showStatusTime,
                    showSpeed = controls.showStatusSpeed,
                    showBattery = controls.showStatusBattery,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .then(hudHorizontal)
                        .padding(top = cutoutTop)
                        .height(22.dp),
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .then(hudHorizontal)
                    .padding(top = hudVerticalMargin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerHudButton(
                    "返回",
                    surface = PlayerHudColors.buttonSurface,
                    modifier = gestureSafety.control(),
                    onClick = onBack,
                ) { tint -> Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(18.dp), tint = tint) }
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier
                        .background(PlayerHudColors.buttonSurface, CircleShape)
                        .then(gestureSafety.control()),
                ) {
                    PlayerHudButton(
                        description = if (fillScreen) "退出全屏填充" else "全屏填充",
                        active = fillScreen,
                        onClick = { fillScreen = !fillScreen },
                    ) { tint ->
                        FullscreenGlyph(Modifier.size(width = 20.dp, height = 18.dp), tint, filled = fillScreen)
                    }
                    PlayerHudButton(
                        description = if (supportsPip) "画中画" else "设备不支持画中画",
                        enabled = supportsPip,
                        onClick = enterPip,
                    ) { tint -> PictureInPictureGlyph(Modifier.size(width = 20.dp, height = 17.dp), tint) }
                    PlayerHudButton(
                        description = "更多播放选项",
                        active = morePanel,
                        onClick = {
                            morePanel = !morePanel
                            trackPanel = TrackPanel.NONE
                            chaptersVisible = false
                        },
                    ) { tint -> Icon(Icons.Filled.MoreVert, null, Modifier.size(20.dp), tint = tint) }
                }
            }

            PlayerSpeedControl(
                speedLabel = formatSpeed(speedTenths),
                canDecrease = speedTenths > MIN_SPEED_TENTHS,
                canIncrease = speedTenths < MAX_SPEED_TENTHS,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .then(hudHorizontal)
                    .then(gestureSafety.control()),
                onDecrease = { selectSpeed((speedTenths - 1).coerceAtLeast(MIN_SPEED_TENTHS)) },
                onSelect = {
                    morePanel = false
                    chaptersVisible = false
                    trackPanel = if (trackPanel == TrackPanel.SPEED) TrackPanel.NONE else TrackPanel.SPEED
                },
                onIncrease = { selectSpeed((speedTenths + 1).coerceAtMost(MAX_SPEED_TENTHS)) },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.66f)),
                        ),
                    )
                    .then(hudHorizontal)
                    .padding(top = 12.dp, bottom = hudVerticalMargin),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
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
                    modifier = Modifier.fillMaxWidth().then(gestureSafety.control()),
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
                        enabled = durationMs > 0L,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .padding(horizontal = 4.dp),
                        onPreview = { fraction -> seekPreview = fraction?.let { (it * durationMs.toDouble()).toLong() } },
                        onSeek = { fraction -> seekToPosition((fraction * durationMs.toDouble()).toLong()) },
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

                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // long：窄屏缩减单个按钮宽度，七个入口共用同一高度，左右操作组仍然贴边。
                    val hasPlaylist = episodeQueue.size > 1
                    val actionCount = if (hasPlaylist) 7 else 6
                    val buttonWidth = minOf(PlayerHudButtonHeight, (maxWidth - 8.dp) / actionCount)
                    val canSeek = durationMs > 0
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier
                                .background(PlayerHudColors.buttonSurface, CircleShape)
                                .then(gestureSafety.control()),
                        ) {
                            if (plan.seriesId.isNullOrBlank()) {
                                PlayerHudButton("后退${controls.rewindSeconds}秒", enabled = canSeek, width = buttonWidth,
                                    onClick = { stepSeek(backward = true) },
                                ) { tint -> StepSeekGlyph(Modifier.size(20.dp), tint, backward = true, seconds = controls.rewindSeconds) }
                            } else {
                                PlayerHudButton("上一集", enabled = previousEpisode != null, width = buttonWidth, onClick = {
                                    previousEpisode?.let(onPlayEpisode)
                                }) { tint -> EpisodeNavigationGlyph(Modifier.size(18.dp), tint, backward = true) }
                            }
                            val pauseAction = !playbackEnded && (playing || (buffering && player.playWhenReady))
                            PlayerHudButton(
                                description = if (pauseAction) "暂停" else "播放",
                                width = buttonWidth,
                                onClick = togglePlay,
                            ) { tint ->
                                if (pauseAction) PauseGlyph(Modifier.size(16.dp), tint)
                                else PlayGlyph(Modifier.size(16.dp), tint)
                            }
                            if (plan.seriesId.isNullOrBlank()) {
                                PlayerHudButton("快进${controls.forwardSeconds}秒", enabled = canSeek, width = buttonWidth,
                                    onClick = { stepSeek(backward = false) },
                                ) { tint -> StepSeekGlyph(Modifier.size(20.dp), tint, backward = false, seconds = controls.forwardSeconds) }
                            } else {
                                PlayerHudButton("下一集", enabled = nextEpisode != null, width = buttonWidth, onClick = {
                                    nextEpisode?.let(onPlayEpisode)
                                }) { tint -> EpisodeNavigationGlyph(Modifier.size(18.dp), tint, backward = false) }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Row(
                            Modifier
                                .background(PlayerHudColors.buttonSurface, CircleShape)
                                .then(gestureSafety.control()),
                        ) {
                            val togglePanel: (TrackPanel) -> Unit = { panel ->
                                morePanel = false
                                chaptersVisible = false
                                trackPanel = if (trackPanel == panel) TrackPanel.NONE else panel
                            }
                            PlayerHudButton(
                                "弹幕", active = trackPanel == TrackPanel.DANMU, width = buttonWidth,
                                onClick = { togglePanel(TrackPanel.DANMU) },
                            ) { tint -> DanmuGlyph(Modifier.size(18.dp), tint) }
                            PlayerHudButton(
                                "音轨", active = trackPanel == TrackPanel.AUDIO, width = buttonWidth,
                                enabled = plan.audioTracks.isNotEmpty(),
                                onClick = { togglePanel(TrackPanel.AUDIO) },
                            ) { tint -> AudioTrackGlyph(Modifier.size(18.dp), tint) }
                            PlayerHudButton(
                                description = if (selectedSubtitle == null && localSubtitle == null) "字幕，当前关闭" else "字幕，当前开启",
                                active = trackPanel == TrackPanel.SUBTITLE || trackPanel == TrackPanel.SUBTITLE_SETTINGS,
                                width = buttonWidth,
                                onClick = { togglePanel(TrackPanel.SUBTITLE) },
                            ) { tint -> SubtitleGlyph(Modifier.size(18.dp), tint) }
                            if (hasPlaylist) {
                                PlayerHudButton(
                                    "播放列表，${episodeQueue.size} 集", active = trackPanel == TrackPanel.PLAYLIST,
                                    width = buttonWidth, onClick = { togglePanel(TrackPanel.PLAYLIST) },
                                ) { tint -> PlaylistGlyph(Modifier.size(18.dp), tint) }
                            }
                        }
                    }
                }
            }

            val panelSpacing = hudVerticalMargin + PlayerHudButtonHeight + 6.dp
            if (morePanel) {
                PlayerMorePanel(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .then(hudHorizontal)
                        .padding(vertical = panelSpacing),
                    prefs = prefs,
                    timerMinutes = timerMinutes,
                    timerRemainingMinutes = (timerRemainingMs / 60_000L).toInt(),
                    statsVisible = statsVisible,
                    chapterCount = chapters.size,
                    showChapters = prefs.options.chapterVisibility == ChapterVisibility.ALWAYS || chapters.isNotEmpty(),
                    scaling = scaling,
                    onTimerSelected = { minutes ->
                        timerMinutes = minutes
                        morePanel = false
                        if (minutes > 0) hint = "已设置 ${minutes} 分钟后关闭"
                    },
                    onScalingSelected = { index ->
                        scaling = index
                        if (controls.rememberScaling) vm.updatePrefs { it.copy(scaling = index) }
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

            if (chaptersVisible && chapters.isNotEmpty()) {
                ChapterList(
                    chapters = chapters,
                    positionMs = positionMs,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .then(hudHorizontal)
                        .padding(bottom = panelSpacing)
                        .heightIn(max = (configuration.screenHeightDp - 144).coerceAtLeast(160).dp),
                    onSeek = { target ->
                        if (seekToPosition(target)) chaptersVisible = false
                    },
                )
            }

            if (trackPanel != TrackPanel.NONE) {
                val panelModifier = Modifier
                    .align(Alignment.BottomEnd)
                    .then(hudHorizontal)
                    .padding(bottom = panelSpacing)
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
                    speedTenths = speedTenths,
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
                        val embedded = plan.subtitleTracks.filterNot(TrackOption::isExternal)
                        val position = embedded.indexOfFirst { it.index == idx }
                        val needsServerSubtitleFile = idx != null &&
                            (plan.transcode || textGroup == null || position !in embedded.indices)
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
                        subtitlePickerOpen = true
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
                    onSpeed = { tenths ->
                        selectSpeed(tenths)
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
    speedTenths: Int,
    onAudio: (Int) -> Unit,
    onSubtitle: (Int?) -> Unit,
    onAddSubtitleFile: () -> Unit,
    onOpenSubtitleSettings: () -> Unit,
    onSubtitleLanguageSelected: (String) -> Unit,
    onSpeed: (Int) -> Unit,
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
                listOf(5, 8, NORMAL_SPEED_TENTHS, 13, 15, 20).forEach { tenths ->
                    OptionRow(
                        label = formatSpeed(tenths),
                        selected = speedTenths == tenths,
                        onClick = { onSpeed(tenths) },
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

/** long：细轨道保留 44dp 触控区域，方便横屏拖动且不挤占画面。 */
@Composable
private fun SeekTrack(
    progress: Float,
    buffered: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onPreview: (Float?) -> Unit,
    onSeek: (Float) -> Boolean,
) {
    val currentOnPreview by rememberUpdatedState(onPreview)
    val currentOnSeek by rememberUpdatedState(onSeek)
    Box(
        modifier = modifier
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                // long：拖动时只更新目标预览，释放时才请求定位，避免反复清空解码缓冲。
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val trackWidth = size.width.coerceAtLeast(1).toFloat()
                    currentOnPreview((down.position.x / trackWidth).coerceIn(0f, 1f))
                    down.consume()
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            val fraction = (change.position.x / trackWidth).coerceIn(0f, 1f)
                            if (!change.pressed) {
                                // long：抬手事件先结算定位，避免其他手势消费抬手后丢失最后一次 seek。
                                change.consume()
                                currentOnSeek(fraction)
                                break
                            }
                            if (change.isConsumed) break
                            change.consume()
                            currentOnPreview(fraction)
                        }
                    } finally {
                        currentOnPreview(null)
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = "播放进度"
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                if (enabled) setProgress { onSeek(it.coerceIn(0f, 1f)) }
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

private fun formatSpeed(tenths: Int): String = "${tenths / 10}.${tenths % 10}x"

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
        .setMimeType(if (Uri.parse(url).lastPathSegment?.endsWith(".vtt", ignoreCase = true) == true)
            MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
        .setLanguage(track?.language ?: "und")
        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
        .build()
}

private fun initialSubtitleConfiguration(plan: PlaybackPlan, subtitleIndex: Int): MediaItem.SubtitleConfiguration? {
    val track = plan.subtitleTracks.firstOrNull { it.index == subtitleIndex } ?: return null
    // long：直连保留内嵌字幕；外挂和转码的文本轨在开播前附加，否则首选语言选中后仍无字幕可显示。
    if (!plan.transcode && !plan.isHls && !track.isExternal) return null
    return serverSubtitleConfiguration(plan, subtitleIndex)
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

internal fun autoIntroTarget(plan: PlaybackPlan, durationMs: Long, positionMs: Long): Long? {
    val start = plan.introStartMs ?: return null
    val end = plan.introEndMs ?: return null
    return end.takeIf { start >= 0 && end > start && end < durationMs && positionMs in start until end }
}

private fun applyWindowBrightness(value: Float, activity: Activity?) {
    val window = activity?.window ?: return
    val attrs = window.attributes
    attrs.screenBrightness = value.coerceIn(0.01f, 1f)
    window.attributes = attrs
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.playerGestures(
    gestureSafety: PlayerGestureSafety,
    controls: PlayerControlPreferences,
    player: Player,
    isHolding: () -> Boolean,
    onHoldDrag: (Float) -> Unit,
    onTap: () -> Unit,
    onDoubleTap: (Float) -> Unit,
    onDragStart: (DragMode) -> Unit,
    onDragSeek: (Float) -> Unit,
    onDragVertical: (DragMode, Float) -> Unit,
    onDragEnd: (DragMode, Boolean) -> Unit,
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
    val currentControls by rememberUpdatedState(controls)
    val currentIsHolding by rememberUpdatedState(isHolding)
    val currentOnHoldDrag by rememberUpdatedState(onHoldDrag)
    return this.pointerInput(gestureSafety, player) {
        var pendingTap: PlayerBackgroundTap? = null

        awaitEachGesture {
            val previousTap = pendingTap
            pendingTap = null
            // long：首击先等待第二次按下，只有等待超时才切换工具栏，双击过程中不会闪动。
            val down = if (previousTap == null) {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            } else {
                withTimeoutOrNull(PLAYER_DOUBLE_TAP_TIMEOUT_MS) {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                } ?: run {
                    currentOnTap()
                    return@awaitEachGesture
                }
            }
            val downPos = down.position
            val doubleTapCandidate = previousTap?.takeIf { it.isCloseTo(downPos, down.uptimeMillis) }
            // long：给控件外留一段点按余量，手指落在倍速按钮附近时不会触发视频手势。
            val safeAreas = gestureSafety.safeAreas(marginPx = 24.dp.toPx())
            if (safeAreas.any { downPos in it } || doubleTapCandidate?.protects(downPos) == true) {
                return@awaitEachGesture
            }
            // long：面板和按钮优先处理按下，已消费的点按会结束当前背景双击配对。
            awaitPointerEvent(PointerEventPass.Main)
            if (down.isConsumed) return@awaitEachGesture
            var last = downPos
            var activeMode: DragMode? = null
            var movedBeyondSlop = false
            var completed = false
            var holdDragStart: Float? = null
            currentOnPressStart()

            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break

                    if (change.isConsumed) break
                    if (!change.pressed) {
                        completed = true
                        // long：长按松手只还原倍速，避免把一次长按顺带识别为单击或双击。
                        val shortPress = change.uptimeMillis - down.uptimeMillis < HOLD_SPEED_DELAY_MS
                        if (!movedBeyondSlop && shortPress && safeAreas.none { change.position in it }) {
                            if (doubleTapCandidate != null) {
                                if (!doubleTapCandidate.protects(change.position)) {
                                    currentOnDoubleTap(doubleTapCandidate.position.x / size.width.toFloat())
                                }
                            } else {
                                if (previousTap != null) currentOnTap()
                                pendingTap = PlayerBackgroundTap(downPos, change.uptimeMillis, safeAreas)
                            }
                        }
                        break
                    }

                    val delta = change.position - last
                    last = change.position
                    val accumulated = change.position - downPos
                    if (currentIsHolding()) {
                        // long：倍速已触发时独占拖动，松手只还原速度，绝不改变进度或音量。
                        val start = holdDragStart ?: (change.position.x - delta.x).also { holdDragStart = it }
                        if (currentControls.adjustHoldSpeed) {
                            currentOnHoldDrag((change.position.x - start) / size.width.toFloat())
                        }
                        change.consume()
                        continue
                    }
                    if (accumulated.getDistance() > 8f) currentOnPressMove()

                    if (!movedBeyondSlop && accumulated.getDistance() > viewConfiguration.touchSlop) {
                        movedBeyondSlop = true
                        val mode = when {
                            abs(accumulated.x) > abs(accumulated.y) -> DragMode.SEEK
                            down.position.x > size.width / 2f -> DragMode.VOLUME
                            else -> DragMode.BRIGHTNESS
                        }
                        val enabled = when (mode) {
                            DragMode.SEEK -> currentControls.seekGesture
                            DragMode.VOLUME -> currentControls.volumeGesture
                            DragMode.BRIGHTNESS -> currentControls.brightnessGesture
                        }
                        // long：关掉一种手势后仍识别这是拖动，松手不能当点按切换工具栏。
                        if (enabled) {
                            activeMode = mode
                            currentOnDragStart(mode)
                        }
                    }

                    activeMode?.let { mode ->
                        when (mode) {
                            DragMode.SEEK -> currentOnDragSeek(accumulated.x / size.width.toFloat())
                            DragMode.VOLUME, DragMode.BRIGHTNESS ->
                                currentOnDragVertical(mode, delta.y / size.height.toFloat())
                        }
                        change.consume()
                    }
                }
            } finally {
                // long：系统手势取消后清除预览和长按状态，只有正常松手才提交定位。
                currentOnPressEnd()
                activeMode?.let { currentOnDragEnd(it, completed) }
            }
        }
    }
}
