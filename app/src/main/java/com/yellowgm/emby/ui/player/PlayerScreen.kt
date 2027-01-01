@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.app.Activity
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.ui.theme.AppTextStyles
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import com.yellowgm.emby.ui.common.LoadingIndicator
import com.yellowgm.emby.ui.common.LoadingArtwork
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import android.net.Uri
import android.content.BroadcastReceiver
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.PlaybackPrefs
import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.data.PlayerControlPreferences
import com.yellowgm.emby.data.ThumbnailSet
import com.yellowgm.emby.data.languageMatch
import com.yellowgm.emby.data.preferredLanguageTrack
import com.yellowgm.emby.data.ChapterVisibility
import com.yellowgm.emby.data.PlaybackOrientation
import com.yellowgm.emby.ui.common.ErrorState
import com.yellowgm.emby.ui.common.LoadingState
import com.yellowgm.emby.ui.common.formatClock
import com.yellowgm.emby.data.offline.OfflineDownloads
import com.yellowgm.emby.ui.player.ChapterList
import com.yellowgm.emby.ui.player.SkipChip
import com.yellowgm.emby.ui.player.StatsOverlay
import com.yellowgm.emby.ui.player.buildStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun PlayerScreen(
    repository: EmbyRepository,
    itemId: String,
    title: String,
    sourceId: String?,
    onBack: () -> Unit,
    offlineDownloads: OfflineDownloads? = null,
    restart: Boolean = false,
    audioIndex: Int? = null,
    subtitleIndex: Int? = null,
    audioDisabled: Boolean = false,
    subtitleDisabled: Boolean = false,
) {
    val appContext = LocalContext.current.applicationContext
    val vm: PlayerViewModel = viewModel(
        key = "player-$itemId",
        factory = viewModelFactory {
            initializer {
                PlayerViewModel(appContext, repository, itemId, sourceId, offlineDownloads, restart,
                    audioIndex, subtitleIndex, audioDisabled, subtitleDisabled)
            }
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val prefs by repository.playbackPrefs.collectAsStateWithLifecycle()
    val host = LocalContext.current as? ComponentActivity
    val entryOrientation = LocalConfiguration.current.orientation
    // long：在整个播放页内保留进入时的方向。切集或换源会重建画面，此时的横屏属于播放器。
    val originalOrientation = remember(host) { host?.requestedOrientation }
    val orientationToRestore = remember(host, entryOrientation, originalOrientation) {
        playerOrientationToRestore(originalOrientation, entryOrientation)
    }
    DisposableEffect(host) {
        onDispose {
            if (host != null && orientationToRestore != null && host.requestedOrientation != orientationToRestore) {
                // long：未指定方向的详情页进入播放器前可能是竖屏，直接恢复 UNSPECIFIED 会把播放器横屏姿态带回详情页。
                host.requestedOrientation = orientationToRestore
            }
        }
    }
    val activePlan = state.plan?.takeIf { state.player != null && state.error == null }
    // long：手动旋转仅在本次播放页生效，切集继续沿用，退出时交还进入前的屏幕方向。
    var rotationOverride by remember { mutableStateOf<Int?>(null) }
    val requestedOrientation = if (activePlan == null) originalOrientation else rotationOverride ?: run {
        when (PlaybackOrientation.fromId(prefs.orientationMode)) {
            PlaybackOrientation.SENSOR_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            PlaybackOrientation.SENSOR_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            PlaybackOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            PlaybackOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            PlaybackOrientation.FULL_SENSOR -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            PlaybackOrientation.VIDEO -> if ((activePlan.videoHeight ?: 0) > (activePlan.videoWidth ?: 0)) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }
    SideEffect {
        if (host != null && requestedOrientation != null && host.requestedOrientation != requestedOrientation) {
            host.requestedOrientation = requestedOrientation
        }
    }
    val exitPlayback = {
        vm.stopPlayback()
        onBack()
    }
    BackHandler(onBack = exitPlayback)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val currentExitPlayback by rememberUpdatedState(exitPlayback)
    DisposableEffect(lifecycle, vm, host) {
        var pipExit: Job? = null
        var unlockRetry: Job? = null
        fun screenLocked(): Boolean = appContext.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked ||
            !appContext.getSystemService(android.os.PowerManager::class.java).isInteractive
        fun restoreVideoAfterUnlock() {
            unlockRetry?.cancel()
            unlockRetry = scope.launch {
                repeat(12) {
                    delay(250)
                    val unlocked = !screenLocked()
                    val visible = host?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
                    if (unlocked && visible) {
                        // long：部分 ROM 先恢复 Activity、稍后才解除 Keyguard，延迟重查才能重新启用视频轨。
                        vm.setForeground(true, host.isInPictureInPictureMode, locked = false)
                        return@launch
                    }
                }
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START || event == Lifecycle.Event.ON_RESUME ||
                event == Lifecycle.Event.ON_STOP
            ) {
                val visible = event != Lifecycle.Event.ON_STOP
                if (visible) pipExit?.cancel()
                vm.setForeground(visible, host?.isInPictureInPictureMode == true, screenLocked())
                if (event == Lifecycle.Event.ON_RESUME) restoreVideoAfterUnlock()
            }
        }
        val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> vm.setForeground(false, false, locked = true)
                    Intent.ACTION_USER_PRESENT -> {
                        // long：部分 Android ROM 锁屏只发屏幕广播而不重建 Activity，解锁后显式恢复视频轨。
                        restoreVideoAfterUnlock()
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            appContext,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val pipObserver = Consumer<PictureInPictureModeChangedInfo> { info ->
            pipExit?.cancel()
            vm.setForeground(host?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true,
                info.isInPictureInPictureMode, screenLocked())
            if (!info.isInPictureInPictureMode && host != null) {
                // long：展开和关闭小窗都会回调退出，等待前台生命周期恢复后再判断用户是否关闭了播放。
                pipExit = scope.launch {
                    delay(800)
                    // long：系统锁屏会隐藏小窗，只有亮屏主动关闭才退出播放页，熄屏按锁屏偏好继续或暂停。
                    if (shouldCloseAfterPictureInPicture(host.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
                            host.isInPictureInPictureMode, screenLocked())) {
                        currentExitPlayback()
                    }
                }
            }
        }
        lifecycle.addObserver(lifecycleObserver)
        host?.addOnPictureInPictureModeChangedListener(pipObserver)
        onDispose {
            pipExit?.cancel()
            unlockRetry?.cancel()
            host?.removeOnPictureInPictureModeChangedListener(pipObserver)
            lifecycle.removeObserver(lifecycleObserver)
            appContext.unregisterReceiver(screenReceiver)
        }
    }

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
                    onClick = exitPlayback,
                    modifier = Modifier
                        .padding(start = 8.dp, top = 10.dp)
                        .align(Alignment.TopStart)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.35f)),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
            }

            state.loading && state.player == null -> LoadingState(Modifier.fillMaxSize())
            else -> {
                val plan = state.plan ?: return@Box
                val handle = state.handle ?: return@Box
                val player = state.player ?: return@Box
                key(handle.id) {
                    PlayerStage(
                        player = player,
                        plan = plan,
                        handle = handle,
                        itemTitle = if (plan.itemId == itemId) title.ifBlank { plan.title } else plan.title,
                        mediaItem = state.mediaItem,
                        notice = state.notice.orEmpty(),
                        audioOnly = state.audioOnly,
                        episodeQueue = state.episodeQueue,
                        episodeQueueLoading = state.episodeQueueLoading,
                        episodeQueueError = state.episodeQueueError,
                        canPlayPreviousEpisode = state.canPlayPreviousEpisode,
                        canPlayNextEpisode = state.canPlayNextEpisode,
                        prefs = prefs,
                        onBack = exitPlayback,
                        onPlayEpisode = vm::playEpisode,
                        vm = vm,
                        repository = repository,
                        bitrate = if (plan.isOffline) null else state.bitrateMbps ?:
                            if (plan.transcode) prefs.maxBitrateMbps else 0,
                        onRotate = { portrait ->
                            rotationOverride = if (portrait) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        },
                    )
                }
            }
        }
    }
}


private const val MIN_SPEED_TENTHS = 1
private const val NORMAL_SPEED_TENTHS = 10
private const val MAX_SPEED_TENTHS = 80
internal const val HOLD_SPEED_DELAY_MS = 420L

internal fun playerOrientationToRestore(requestedOrientation: Int?, entryOrientation: Int): Int? = when {
    requestedOrientation == null || requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED -> requestedOrientation
    entryOrientation == Configuration.ORIENTATION_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    entryOrientation == Configuration.ORIENTATION_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    else -> requestedOrientation
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerStage(
    player: ExoPlayer,
    plan: PlaybackPlan,
    handle: PlaybackHandle,
    itemTitle: String,
    mediaItem: EmbyItem?,
    notice: String,
    audioOnly: Boolean,
    episodeQueue: List<EmbyItem>,
    episodeQueueLoading: Boolean,
    episodeQueueError: String?,
    canPlayPreviousEpisode: Boolean,
    canPlayNextEpisode: Boolean,
    prefs: PlaybackPrefs,
    onBack: () -> Unit,
    onPlayEpisode: (EmbyItem) -> Unit,
    vm: PlayerViewModel,
    repository: EmbyRepository,
    bitrate: Int?,
    onRotate: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val currentEpisodeIndex = episodeQueue.indexOfFirst { it.id == plan.itemId }
    val currentEpisode = episodeQueue.getOrNull(currentEpisodeIndex)
    val playbackInfoItem = currentEpisode ?: mediaItem?.takeIf { it.id == plan.itemId }
    val playbackTitle = currentEpisode?.let { episode ->
        val episodeNumber = if (episode.parentIndexNumber != null && episode.indexNumber != null) {
            "S${episode.parentIndexNumber}:E${episode.indexNumber} · "
        } else {
            ""
        }
        episodeNumber + episode.name
    } ?: itemTitle

    var trackPanel by remember { mutableStateOf(TrackPanel.NONE) }
    val rendering = vm.rendering
    var audioDelayMs by remember { mutableIntStateOf(rendering.audioDelayMs) }
    var subtitleDelayMs by remember(handle.id) { mutableIntStateOf(prefs.subtitleDelayMs) }
    LaunchedEffect(handle.id, prefs.subtitleDelayMs) {
        // long：切换播放项时同步全局偏好，避免上一部影片临时修改的时间校准泄漏到新片。
        subtitleDelayMs = prefs.subtitleDelayMs.coerceIn(-3000, 3000)
        rendering.subtitleDelayMs = subtitleDelayMs
    }
    var audioDisabled by remember(player) { mutableStateOf(C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes) }
    var selectedAudio by remember(handle.id) { mutableStateOf(initialAudioIndex(plan).takeUnless { audioDisabled }) }
    var selectedSubtitle by remember(handle.id) { mutableStateOf(plan.defaultSubtitleIndex) }
    var availableTextTracks by remember(handle.id, player) { mutableStateOf(player.currentTracks.supportedTextTracks()) }
    val pgsTracks = remember(plan, availableTextTracks) { embeddedPgsTracks(plan, availableTextTracks) }
    val availableEmbeddedSubtitles = remember(plan, availableTextTracks, pgsTracks) {
        // long：内嵌文本字幕和 PGS 都由本机解码，纳入可用集合后 HUD 才能准确反映首选字幕状态。
        pgsTracks.keys + plan.subtitleTracks.mapNotNull { track ->
            track.index.takeIf { embeddedTextTrack(plan, availableTextTracks, it) != null }
        }
    }
    val attachedServerSubtitleIndices = player.currentMediaItem?.localConfiguration?.subtitleConfigurations.orEmpty()
        .mapNotNull { configuration -> configuration.id?.removePrefix("emby-subtitle-")?.toIntOrNull() }.toSet()
    val availableSubtitleIndex = selectedSubtitle?.takeIf {
        it in availableEmbeddedSubtitles || it in attachedServerSubtitleIndices
    }
    var localSubtitle by remember(handle.id) {
        mutableStateOf(player.currentMediaItem?.localConfiguration?.subtitleConfigurations
            ?.firstOrNull { it.id == LOCAL_SUBTITLE_TRACK_ID })
    }
    var resumeAfterSubtitlePicker by remember { mutableStateOf(false) }
    var subtitlePickerOpen by remember { mutableStateOf(false) }
    val fontPicker = rememberSubtitleFontPicker(repository) { open ->
        subtitlePickerOpen = open
        if (open) {
            resumeAfterSubtitlePicker = player.playWhenReady
            player.pause()
        } else {
            player.playWhenReady = resumeAfterSubtitlePicker
            resumeAfterSubtitlePicker = false
        }
    }
    val subtitleFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        subtitlePickerOpen = false
        // long：打开选择器时暂停，返回或取消时恢复打开前的播放状态。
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
        val savedSpeed = player.playbackParameters.speed.takeIf { it.isFinite() }
        val savedTenths = savedSpeed?.let { (it * 10).roundToInt().coerceIn(MIN_SPEED_TENTHS, MAX_SPEED_TENTHS) }
        mutableIntStateOf(savedTenths ?: NORMAL_SPEED_TENTHS)
    }
    val speed = speedTenths / 10f

    fun selectSpeed(tenths: Int) {
        if (tenths == speedTenths) return
        speedTenths = tenths
        val newSpeed = tenths / 10f
        vm.updatePrefs { it.copy(lastSpeed = newSpeed) }
    }

    fun applyTrackSelection() = applyPlayerTrackSelection(player, plan, selectedAudio, selectedSubtitle, localSubtitle != null)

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
        if (!controls.showProgressThumbnails || plan.isOffline) return@LaunchedEffect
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
    var pendingExternalPlayer by remember(handle.id) { mutableStateOf<ExternalPlayer.Candidate?>(null) }
    var chaptersVisible by remember { mutableStateOf(false) }
    var playbackInfoVisible by remember(handle.id) { mutableStateOf(false) }
    val timerMinutes = vm.timerMinutes
    var timerRemainingMinutes by remember { mutableIntStateOf(0) }
    var creditsSkipped by remember { mutableStateOf(false) }
    var introSkipped by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var fillScreen by remember { mutableStateOf(false) }

    val drawerOpen = trackPanel.drawer
    fun closeDrawer() {
        trackPanel = TrackPanel.NONE
        controlsVisible = false
    }

    BackHandler(enabled = locked || morePanel || chaptersVisible || playbackInfoVisible || trackPanel != TrackPanel.NONE) {
        // long：系统返回优先收起当前控制面板，避免选轨时直接离开播放。
        if (playbackInfoVisible) {
            playbackInfoVisible = false
            return@BackHandler
        }
        if (drawerOpen) {
            closeDrawer()
            return@BackHandler
        }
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
    // long：手势热区只影响底部按钮。可滚动面板贴近画面底边，末行仍能向上滚动。
    val panelBottom = if (isPortrait) maxOf(8.dp, safeBottom) else maxOf(8.dp, with(density) {
        displayCutout.getBottom(density).toDp()
    })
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
                // long：播放时长与状态只用于本机 Debug 排障，正式包不常驻写入系统日志。
                if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                    android.util.Log.d(
                        "EmbyDebug",
                        "state=$playbackState buffering=${player.playbackState == Player.STATE_BUFFERING} " +
                            "dur=${player.duration}",
                    )
                }
                playbackEnded = playbackState == Player.STATE_ENDED
                if (playbackEnded) controlsVisible = true
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                availableTextTracks = tracks.supportedTextTracks()
                applyCurrentTrackSelection()
                tracks.groups.forEach { g ->
                    val formats = (0 until g.length).map { i ->
                        val f = g.mediaTrackGroup.getFormat(i)
                        "${f.sampleMimeType}/${f.codecs}/${f.width}x${f.height}"
                    }
                    // long：轨道编码和分辨率属于播放诊断数据，仅在 Debug 构建中输出。
                    if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                        android.util.Log.d("EmbyDebug", "track type=${g.type} supported=${g.isSupported} $formats")
                    }
                }
            }

        }
        player.addListener(listener)
        // long：从通知回到播放器时轨道可能已准备好，要应用页面当前的字幕和选轨状态。
        if (player.currentTracks.groups.isNotEmpty()) applyCurrentTrackSelection()
        onDispose { player.removeListener(listener) }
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

    // long：按住画面时暂停自动隐藏，松手或调整倍速后重新留出五秒操作时间。
    LaunchedEffect(
        controlsVisible, playing, seekPreview, trackPanel, morePanel, chaptersVisible, playbackInfoVisible,
        speedTenths, pressToken, pressStartAt,
    ) {
        val anyPanelOpen = trackPanel != TrackPanel.NONE || morePanel || chaptersVisible || playbackInfoVisible
        if (controlsVisible && playing && seekPreview == null && !anyPanelOpen && pressStartAt == null) {
            val lastPress = pressToken
            delay(5_000)
            if (pressToken == lastPress && pressStartAt == null) controlsVisible = false
        }
    }

    LaunchedEffect(vm.timerDeadlineMs, morePanel) {
        if (!morePanel || timerMinutes == 0) return@LaunchedEffect
        while (true) {
            val now = SystemClock.elapsedRealtime()
            timerRemainingMinutes = sleepTimerRemainingMinutes(vm.timerDeadlineMs, now)
            if (sleepTimerExpired(vm.timerDeadlineMs, now)) break
            delay(1_000)
        }
    }

    // Clear transient gesture hints.
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(900)
            hint = null
        }
    }

    val supportsPip = !audioOnly && activity != null && remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    val videoWidth = plan.videoWidth ?: 0
    val videoHeight = plan.videoHeight ?: 0
    val pipRatio = remember(videoWidth, videoHeight) {
        val ratio = videoWidth.toFloat() / videoHeight
        if (ratio in 0.42f..2.38f) Rational(videoWidth, videoHeight) else Rational(16, 9)
    }
    // long：仅音频模式优先于自动小窗，避免离开播放器后仍把视频画面留在桌面。
    DisposableEffect(activity, supportsPip, pipRatio, playing, inPip, controls.autoPictureInPicture, controls.backgroundAudioOnly) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supportsPip) {
            runCatching {
                activity.setPictureInPictureParams(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(pipRatio)
                        .setAutoEnterEnabled(shouldAutomaticallyEnterPictureInPicture(controls, playing, inPip))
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
    DisposableEffect(activity, supportsPip, player, controls.autoPictureInPicture, controls.backgroundAudioOnly) {
        // long：Android 11 及更早版本需要拦截用户离开，其他后台路径仍由生命周期暂停。
        val host = (activity as? ComponentActivity)?.takeIf {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S && supportsPip &&
                shouldAutomaticallyEnterPictureInPicture(controls, playing = true, inPictureInPicture = false)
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
    val showHud = controlsVisible && !inPip && !locked && !drawerOpen
    val panelOpen = morePanel || chaptersVisible || trackPanel != TrackPanel.NONE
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
    val introWindow = prefs.skipIntro && !prefs.options.autoSkipIntro && !introSkipped && introUsable && positionMs in introStart..introEnd
    // long：片尾按钮只在服务器给出有效片尾标记后出现，避免猜测片尾位置误跳正文。
    val creditsWindow = prefs.skipCredits && !prefs.options.autoSkipCredits && !creditsSkipped &&
        inCredits(plan.creditsStartMs, durationMs, positionMs)
    LaunchedEffect(player, prefs.options.autoSkipIntro, positionMs, playing, durationMs, seekPreview) {
        // long：自动跳过只认完整且有效的服务器片头区间，手动按钮的秒数不能触发自动定位。
        val end = autoIntroTarget(plan, durationMs, positionMs)
        if (prefs.options.autoSkipIntro && !introSkipped && playing && seekPreview == null && end != null) {
            if (seekToPosition(end, revealControls = false)) introSkipped = true
        }
    }
    LaunchedEffect(player, prefs.options.autoSkipCredits, positionMs, playing, durationMs, seekPreview) {
        // long：主动拖到片尾后仍可回看，同一集只自动跳一次，不在画面上增加片尾按钮。
        if (prefs.options.autoSkipCredits && !creditsSkipped && playing && seekPreview == null &&
            inCredits(plan.creditsStartMs, durationMs, positionMs)
        ) creditsSkipped = seekToPosition(durationMs, revealControls = false)
    }
    val chapters = when (prefs.options.chapterVisibility) {
        ChapterVisibility.ALWAYS -> plan.chapters
        ChapterVisibility.WITH_IMAGES -> plan.chapters.takeIf { markers -> markers.any { it.imageUrl != null } }.orEmpty()
        ChapterVisibility.HIDDEN -> emptyList()
    }
    val gestureSafety = remember { PlayerGestureSafety() }
    // long：锁定和画中画期间停止接收背景手势，避免误触改变当前播放状态。
    val videoGestures = if (!locked && !inPip && !panelOpen) {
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
        PlayerVideoSurface(
            player = player,
            resizeMode = resizeMode,
            audioOnly = audioOnly,
            inPip = inPip,
            isPortrait = isPortrait,
            cutoutTop = cutoutTop,
            statusBarTop = statusBarTop,
            onPlayerView = { playerView = it },
        )

        if (introWindow && !locked && !inPip && !panelOpen) {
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

        if (creditsWindow && !locked && !inPip && !panelOpen) {
            SkipChip(
                text = "跳过片尾",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.systemGestures)
                    .padding(end = 18.dp, bottom = 190.dp)
                    .then(gestureSafety.control()),
                onClick = {
                    if (seekToPosition(durationMs)) creditsSkipped = true
                },
            )
        }

        if (buffering && showBufferingIndicator && seekPreview == null && !inPip) {
            LoadingIndicator(Modifier.align(Alignment.Center), color = Color.White)
        }

        PlayerNotice(
            text = notice,
            visible = showHud && !panelOpen,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 76.dp),
        )

        if (statsVisible && !inPip && !locked && !drawerOpen) {
            val groups = player.currentTracks.groups
            // long：轨道统计只取播放器当前选中的组和格式，避免多轨媒体误显示排序第一条而不是实际播放内容。
            fun selectedFormat(type: Int): Format? {
                val group = groups.firstOrNull { it.type == type && it.isSelected && it.length > 0 }
                    ?: groups.firstOrNull { it.type == type && it.length > 0 }
                    ?: return null
                val selectedIndex = (0 until group.length).firstOrNull(group::isTrackSelected) ?: 0
                return group.mediaTrackGroup.getFormat(selectedIndex)
            }
            val videoFormat = selectedFormat(C.TRACK_TYPE_VIDEO)
            val audioFormat = selectedFormat(C.TRACK_TYPE_AUDIO)
            StatsOverlay(
                stats = buildStats(plan, videoFormat, audioFormat),
                decodeMode = if (plan.transcode) "服务器转码" else "本机直连",
                maxWidth = if (isPortrait) 340.dp else 460.dp,
                maxHeight = if (isPortrait) 520.dp else 300.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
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
                Text(activeHint, color = Color.White, style = AppTextStyles.gestureFeedback)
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
                    LoadingArtwork(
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
                style = AppTextStyles.seekPreview,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
            }
        }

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
                screenshotEnabled = !audioOnly && !screenshotInProgress,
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
            PlayerTopHud(
                isPortrait = isPortrait,
                controls = controls,
                cutoutTop = cutoutTop,
                hudVerticalMargin = hudVerticalMargin,
                hudHorizontal = hudHorizontal,
                gestureSafety = gestureSafety,
                fillScreen = fillScreen,
                onFillScreen = { fillScreen = !fillScreen },
                supportsPip = supportsPip,
                onEnterPip = enterPip,
                morePanel = morePanel,
                onToggleMore = {
                    morePanel = !morePanel
                    trackPanel = TrackPanel.NONE
                    chaptersVisible = false
                },
                speedTenths = speedTenths,
                canDecreaseSpeed = speedTenths > MIN_SPEED_TENTHS,
                canIncreaseSpeed = speedTenths < MAX_SPEED_TENTHS,
                onDecreaseSpeed = { selectSpeed((speedTenths - 1).coerceAtLeast(MIN_SPEED_TENTHS)) },
                onSelectSpeed = {
                    morePanel = false
                    chaptersVisible = false
                    trackPanel = if (trackPanel == TrackPanel.SPEED) TrackPanel.NONE else TrackPanel.SPEED
                },
                onIncreaseSpeed = { selectSpeed((speedTenths + 1).coerceAtMost(MAX_SPEED_TENTHS)) },
                onBack = onBack,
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
                PlayerProgressHud(
                    playbackTitle = playbackTitle,
                    transcodeLabel = if (plan.transcode) "转码 · ${plan.videoLabel ?: "HLS"}" else null,
                    playbackInfoEnabled = playbackInfoItem != null,
                    positionMs = positionMs,
                    seekPreview = seekPreview,
                    durationMs = durationMs,
                    bufferedPositionMs = bufferedPositionMs,
                    gestureSafety = gestureSafety,
                    onTitleClick = { playbackInfoVisible = true },
                    onPreview = { fraction -> seekPreview = fraction?.let { (it * durationMs.toDouble()).toLong() } },
                    onSeek = { fraction -> seekToPosition((fraction * durationMs.toDouble()).toLong()) },
                )
                Spacer(Modifier.height(4.dp))

                val hasPlaylist = episodeQueue.size > 1 || canPlayPreviousEpisode || canPlayNextEpisode || episodeQueueError != null
                PlayerBottomActions(
                    isSeries = !plan.seriesId.isNullOrBlank(),
                    hasPlaylist = hasPlaylist,
                    canPlayPreviousEpisode = canPlayPreviousEpisode,
                    canPlayNextEpisode = canPlayNextEpisode,
                    canSeek = durationMs > 0,
                    playing = playing,
                    buffering = buffering,
                    playbackEnded = playbackEnded,
                    playWhenReady = player.playWhenReady,
                    controls = controls,
                    trackPanel = trackPanel,
                    hasAudio = plan.audioTracks.isNotEmpty(),
                    subtitleEnabled = availableSubtitleIndex != null || localSubtitle != null,
                    gestureSafety = gestureSafety,
                    onStepSeek = { backward -> stepSeek(backward) },
                    onMoveEpisode = vm::moveEpisode,
                    onPlayPause = togglePlay,
                    onTogglePanel = { panel ->
                        morePanel = false
                        chaptersVisible = false
                        trackPanel = if (trackPanel == panel) TrackPanel.NONE else panel
                    },
                    onOpenPlaylist = {
                        val wasOpen = trackPanel == TrackPanel.PLAYLIST
                        morePanel = false
                        chaptersVisible = false
                        trackPanel = if (wasOpen) TrackPanel.NONE else TrackPanel.PLAYLIST
                        if (!wasOpen) vm.loadPlaylist()
                    },
                )
            }

            val panelSpacing = hudVerticalMargin + PlayerHudButtonHeight + 4.dp
            if (morePanel) {
                PlayerMorePanel(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .then(hudHorizontal)
                        .padding(top = panelSpacing, bottom = panelBottom),
                    decoder = rendering.decoder,
                    bitrate = bitrate,
                    audioOnly = audioOnly,
                    hasAudio = plan.audioTracks.isNotEmpty() && !audioDisabled,
                    timerMinutes = timerMinutes,
                    timerRemainingMinutes = timerRemainingMinutes,
                    onRotate = {
                        morePanel = false
                        onRotate(isPortrait)
                    },
                    onDecoder = { preference ->
                        morePanel = false
                        if (rendering.decoder != preference) {
                            rendering.chooseVideoDecoder(preference)
                            // long：重新准备同一播放项以释放旧解码器，不重建 Emby 会话或丢弃外挂字幕。
                            val media = player.currentMediaItem
                            if (media != null) {
                                player.setMediaItem(media, player.currentPosition)
                                player.prepare()
                            }
                        }
                    },
                    onBitrate = { target ->
                        morePanel = false
                        if (target != bitrate) vm.switchStream(target, selectedAudio.takeUnless { audioDisabled },
                            availableSubtitleIndex, localSubtitle, audioDisabled)
                    },
                    onAudioOnly = {
                        vm.setManualAudioOnly(!audioOnly)
                        morePanel = false
                    },
                    statsVisible = statsVisible,
                    chapterCount = chapters.size,
                    showChapters = prefs.options.chapterVisibility == ChapterVisibility.ALWAYS || chapters.isNotEmpty(),
                    scaling = scaling,
                    onTimerSelected = { minutes ->
                        vm.setTimer(minutes)
                        morePanel = false
                        if (minutes > 0) hint = "已设置 ${minutes} 分钟后关闭"
                    },
                    onScalingSelected = { index ->
                        scaling = index
                        if (controls.rememberScaling) vm.updatePrefs { it.copy(scaling = index) }
                        morePanel = false
                    },
                    onSkipSettings = {
                        morePanel = false
                        trackPanel = TrackPanel.SKIP_SETTINGS
                    },
                    onToggleStats = {
                        statsVisible = !statsVisible
                        morePanel = false
                    },
                    externalPlayers = remember(plan.isOffline) {
                        if (plan.isOffline) emptyList() else ExternalPlayer.candidates(context)
                    },
                    onOpenSubtitleSettings = {
                        morePanel = false
                        trackPanel = TrackPanel.SUBTITLE_SETTINGS
                    },
                    onOpenExternalPlayer = { label ->
                        pendingExternalPlayer = label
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

            if (trackPanel != TrackPanel.NONE && !drawerOpen) {
                PlayerTrackPanelHost(
                    modifier = Modifier.align(Alignment.BottomEnd).then(hudHorizontal)
                        .padding(top = hudTopMargin, bottom = panelSpacing),
                    panel = trackPanel,
                    plan = plan,
                    selectedAudio = selectedAudio.takeUnless { audioDisabled },
                    selectedSubtitle = availableSubtitleIndex,
                    availableEmbeddedSubtitles = availableEmbeddedSubtitles,
                    localSubtitleSelected = localSubtitle != null,
                    audioDelayMs = audioDelayMs,
                    onAudioDelay = {
                        audioDelayMs = it
                        rendering.audioDelayMs = it
                    },
                    speedTenths = speedTenths,
                    onAudio = { idx ->
                        trackPanel = TrackPanel.NONE
                        if (idx == null && audioOnly) {
                            hint = "请先恢复视频播放"
                        } else if (idx != null && idx != selectedAudio && plan.transcode) {
                            vm.switchStream(bitrate ?: prefs.maxBitrateMbps, idx, availableSubtitleIndex, localSubtitle)
                        } else {
                            // long：关闭音轨只停用当前播放器的音频，不改变系统音量或丢失原音轨。
                            audioDisabled = idx == null
                            if (idx != null) selectedAudio = idx
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, audioDisabled).build()
                            applyTrackSelection()
                        }
                    },
                    onSubtitle = { idx ->
                        trackPanel = TrackPanel.NONE
                        if (subtitleSelectionAlreadyApplied(
                                selectedSubtitle, idx, localSubtitle != null,
                                availableEmbeddedSubtitles, attachedServerSubtitleIndices,
                            )) return@PlayerTrackPanelHost
                        // long：计划里的字幕索引不代表播放器已加载它，缺少实际轨道时重复选择会补挂服务器字幕。
                        val hadLocalSubtitle = localSubtitle != null
                        val hadAttachedSubtitle = player.currentMediaItem
                            ?.localConfiguration?.subtitleConfigurations?.isNotEmpty() == true
                        val file = idx?.takeIf { it in plan.subtitleUrls && embeddedTextTrack(plan, availableTextTracks, it) == null }
                            ?.let { serverSubtitleConfiguration(plan, it) }
                        selectedSubtitle = idx
                        localSubtitle = null
                        if (hadLocalSubtitle || hadAttachedSubtitle || file != null) {
                            // long：内嵌轨直接切换选择，外挂轨或本地轨则重载源并保留当前位置。
                            reloadSubtitleSource(player, plan, file)
                        } else {
                            applyTrackSelection()
                        }
                    },
                    onAddSubtitleFile = {
                        resumeAfterSubtitlePicker = player.playWhenReady
                        subtitlePickerOpen = true
                        player.pause()
                        subtitleFilePicker.launch(
                            arrayOf("text/*", "application/x-subrip", "application/octet-stream", "application/x-ass", "application/x-ssa"),
                        )
                    },
                    onOpenSubtitleSettings = { trackPanel = TrackPanel.SUBTITLE_SETTINGS },
                    onSpeed = {
                        selectSpeed(it)
                        trackPanel = TrackPanel.NONE
                    },
                    onClose = { trackPanel = TrackPanel.NONE },
                )
            }

        }

        if (drawerOpen && !inPip) {
            // long：独立侧栏遮住整组控制，防止滑动列表时误触右侧倍速或底部进度条。
            Box(Modifier.fillMaxSize().background(Color.Black.copy(.32f))
                .clickable(interactionSource = null, indication = null, onClick = ::closeDrawer))
            val drawerModifier = Modifier.align(Alignment.CenterEnd)
                .padding(start = 8.dp, end = maxOf(8.dp, horizontalCutout),
                    top = if (isPortrait) hudTopMargin else maxOf(8.dp, cutoutTop), bottom = panelBottom)
            when (trackPanel) {
                TrackPanel.PLAYLIST -> EpisodeQueuePanel(
                    episodes = episodeQueue, currentEpisodeId = plan.itemId, positionMs = positionMs,
                    durationMs = durationMs, loading = episodeQueueLoading, error = episodeQueueError,
                    onRetry = vm::loadPlaylist, modifier = drawerModifier, artwork = vm::episodeArtwork,
                    onClose = ::closeDrawer, onSelect = { episode ->
                        closeDrawer()
                        onPlayEpisode(episode)
                    },
                )
                TrackPanel.SUBTITLE_SETTINGS -> SubtitleSettingsDrawer(
                    modifier = drawerModifier, plan = plan, prefs = prefs, font = fontPicker,
                    delayMs = subtitleDelayMs, onDelay = {
                        subtitleDelayMs = it
                        rendering.subtitleDelayMs = it
                        vm.updatePrefs { prefs -> prefs.copy(subtitleDelayMs = it.coerceIn(-3000, 3000)) }
                    }, onPrefs = vm::updatePrefs, onClose = ::closeDrawer,
                )
                TrackPanel.SKIP_SETTINGS -> SkipSettingsDrawer(drawerModifier, prefs, vm::updatePrefs, ::closeDrawer)
                else -> Unit
            }
        }

        PlayerInfoOverlay(
            item = playbackInfoItem,
            repository = repository,
            visible = playbackInfoVisible,
            onDismiss = { playbackInfoVisible = false },
        )
        pendingExternalPlayer?.let { candidate ->
            AlertDialog(
                onDismissRequest = { pendingExternalPlayer = null },
                title = { Text("交给外部播放器？") },
                text = {
                    Text("播放地址包含 Emby 服务器访问令牌。${candidate.label} 将收到完整链接，请确认该应用可信后继续。")
                },
                dismissButton = {
                    TextButton(onClick = { pendingExternalPlayer = null }) { Text("取消") }
                },
                confirmButton = {
                    TextButton(onClick = {
                        // long：二次确认绑定用户点选的具体 Activity，候选项变化时不能把令牌转交给别的 App。
                        pendingExternalPlayer = null
                        val launched = ExternalPlayer.launch(
                            context = context,
                            url = plan.url,
                            title = plan.title,
                            positionMs = player.currentPosition,
                            packageName = candidate.packageName,
                            activityName = candidate.activityName,
                            allowFallback = false,
                        )
                        if (launched) {
                            // long：转交播放后外部播放器仍在读取该 URL，页面销毁不能停止服务器流。
                            handle.transferOwnership()
                            onBack()
                        } else {
                            hint = "没有可用的外部播放器"
                        }
                    }) { Text("继续") }
                },
            )
        }
    }
}

internal fun inCredits(startMs: Long?, durationMs: Long, positionMs: Long): Boolean =
    startMs != null && startMs > 0 && startMs < durationMs && positionMs in startMs until durationMs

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
            style = AppTextStyles.badge,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = value,
            color = if (enabled) MaterialTheme.colorScheme.secondary else Color.White.copy(alpha = 0.35f),
            style = AppTextStyles.badge,
            maxLines = 1,
        )
    }
}

internal fun formatSpeed(tenths: Int): String = "${tenths / 10}.${tenths % 10}x"

internal fun buildMediaItem(
    plan: PlaybackPlan,
    subtitleConfiguration: MediaItem.SubtitleConfiguration? = null,
    artworkUri: Uri? = null,
    seriesTitle: String? = null,
): MediaItem {
    val builder = MediaItem.Builder()
        .setMediaId(plan.itemId)
        .setUri(plan.url)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(plan.title).setDisplayTitle(plan.title)
                .setAlbumTitle(seriesTitle ?: "Emby Lite")
                .setArtist(seriesTitle ?: "正在播放").apply {
                    artworkUri?.let(::setArtworkUri)
                }.build(),
        )
    // long：main.m3u8 不以扩展名结尾，显式标注 HLS 让 Media3 选择分段解析器。
    if (plan.isHls) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    subtitleConfiguration?.let { builder.setSubtitleConfigurations(listOf(it)) }
    return builder.build()
}

internal fun initialAudioIndex(plan: PlaybackPlan): Int? =
    plan.initialAudioIndex ?: plan.audioTracks.firstOrNull { it.isDefault }?.index ?: plan.audioTracks.firstOrNull()?.index

internal fun applyPlayerTrackSelection(
    player: ExoPlayer,
    plan: PlaybackPlan,
    selectedAudio: Int?,
    selectedSubtitle: Int?,
    hasLocalSubtitle: Boolean = false,
) {
    val groups = player.currentTracks.groups
    // long：Emby 的每条轨道可能各占一个组，先展开才能按片源轨道顺序匹配。
    val audioFlattened = groups
        .filter { it.type == C.TRACK_TYPE_AUDIO }
        .flatMap { g -> (0 until g.length).map { g.mediaTrackGroup to it } }
    val textTracks = player.currentTracks.supportedTextTracks()
    val audioPos = plan.audioTracks.indexOfFirst { it.index == selectedAudio }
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
    val textTrack = if (hasLocalSubtitle) {
        textTracks.firstOrNull { it.format.id?.endsWith(LOCAL_SUBTITLE_TRACK_ID) == true }
    } else selectedSubtitle?.let { index ->
        textTracks.firstOrNull { it.format.id?.endsWith("emby-subtitle-$index") == true }
            ?: embeddedPgsTracks(plan, textTracks)[index]
            ?: embeddedTextTrack(plan, textTracks, index)
    }
    params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, textTrack == null)
    textTrack?.let {
        params.setOverrideForType(TrackSelectionOverride(it.group, it.index))
    }
    player.trackSelectionParameters = params.build()
}

private const val LOCAL_SUBTITLE_TRACK_ID = "emby-local-subtitle"

private fun reloadSubtitleSource(
    player: ExoPlayer,
    plan: PlaybackPlan,
    subtitleConfiguration: MediaItem.SubtitleConfiguration?,
) {
    val position = player.currentPosition
    val wasPlaying = player.playWhenReady
    // long：切换外挂字幕时保留已补全的封面和集名，避免系统锁屏卡片退回只有片名的状态。
    player.setMediaItem(buildMediaItem(plan, subtitleConfiguration).buildUpon().setMediaMetadata(player.mediaMetadata).build())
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

internal fun initialSubtitleConfiguration(plan: PlaybackPlan, subtitleIndex: Int): MediaItem.SubtitleConfiguration? {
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
