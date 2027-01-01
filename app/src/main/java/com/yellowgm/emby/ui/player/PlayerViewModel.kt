@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.data.PlaybackPrefs
import com.yellowgm.emby.data.PlayerControlPreferences
import com.yellowgm.emby.data.Session
import com.yellowgm.emby.data.ThumbnailFrame
import com.yellowgm.emby.data.ThumbnailSet
import com.yellowgm.emby.data.TrackOption
import com.yellowgm.emby.data.isEmbeddedPgs
import com.yellowgm.emby.data.offline.OfflineDownloads
import com.yellowgm.emby.data.preferredLanguageTrack
import com.yellowgm.emby.data.toTrackOption
import com.yellowgm.emby.ui.common.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

internal fun acceptsPlaybackChange(bitrate: Int, audio: Int?, plan: PlaybackPlan): Boolean =
    // long：原画表示不设码率上限，Emby 仍可按设备和片源能力选择所需的转码路径。
    (bitrate == 0 || plan.transcode) && (audio == null || !plan.transcode || plan.initialAudioIndex == audio)

internal fun audioOutputDisabledAfterStreamChange(audioIndex: Int?, explicitlyDisabled: Boolean): Boolean =
    // long：无音轨索引表示交由服务器默认选轨，只有用户明确关闭声音时才停用音频渲染器。
    audioIndex == null && explicitlyDisabled

internal enum class BackgroundPlaybackMode { FOREGROUND, PAUSE, VIDEO, AUDIO_ONLY }

internal fun backgroundPlaybackMode(
    foreground: Boolean,
    inPictureInPicture: Boolean,
    controls: PlayerControlPreferences,
    screenLocked: Boolean = false,
): BackgroundPlaybackMode = when {
    !screenLocked && (foreground || inPictureInPicture) -> BackgroundPlaybackMode.FOREGROUND
    controls.backgroundAudioOnly || (screenLocked && controls.continueOnLockScreen) -> BackgroundPlaybackMode.AUDIO_ONLY
    controls.backgroundPlayback -> BackgroundPlaybackMode.VIDEO
    else -> BackgroundPlaybackMode.PAUSE
}

internal fun shouldCloseAfterPictureInPicture(visible: Boolean, inPictureInPicture: Boolean, screenLocked: Boolean): Boolean =
    !visible && !inPictureInPicture && !screenLocked

internal fun shouldKeepPlaybackAfterTaskRemoved(
    backgroundRequested: Boolean,
    hasPlayer: Boolean,
    playbackEnded: Boolean,
    playbackIdle: Boolean,
): Boolean = backgroundRequested && hasPlayer && !playbackEnded && !playbackIdle

internal fun shouldAutomaticallyEnterPictureInPicture(
    controls: PlayerControlPreferences,
    playing: Boolean,
    inPictureInPicture: Boolean,
): Boolean {
    // long：用户选择后台仅音频时必须抑制系统自动小窗，否则视频轨仍会继续显示在桌面上。
    return controls.autoPictureInPicture && !controls.backgroundAudioOnly && playing && !inPictureInPicture
}

internal class PlayerViewModel(
    private val context: Context,
    private val repository: EmbyRepository,
    private var itemId: String,
    private var sourceId: String? = null,
    private val offlineDownloads: OfflineDownloads? = null,
    restart: Boolean = false,
    private val initialAudioIndex: Int? = null,
    private val initialSubtitleIndex: Int? = null,
    private val initialAudioDisabled: Boolean = false,
    private val initialSubtitleDisabled: Boolean = false,
) : ViewModel() {

    private fun traceBackgroundAudio(event: String) {
        diagnostics.record(event)
        // long：后台音频状态只在 Debug 构建即时写入 logcat，便于核验生命周期切换且不泄露播放凭据。
        if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            android.util.Log.d("EmbyDebug", event)
        }
    }

    // long：从头播放仅覆盖进入时的这一集，正常续播和后续切集仍使用各自进度。
    private var restartPlayback = restart
    val rendering = PlayerRendering()
    var timerDeadlineMs by androidx.compose.runtime.mutableLongStateOf(0L)
        private set
    var timerMinutes by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    fun setTimer(minutes: Int) {
        // long：截止时间属于整个播放页，切集、换码率和应用切到后台均不重置倒计时。
        timerMinutes = minutes
        timerDeadlineMs = if (minutes == 0) 0L else android.os.SystemClock.elapsedRealtime() + minutes * 60_000L
    }

    fun episodeArtwork(episode: EmbyItem): String? = repository.previewImageUrl(episode, maxHeight = 180)

    data class UiState(
        val loading: Boolean = true,
        val error: String? = null,
        val plan: PlaybackPlan? = null,
        val handle: PlaybackHandle? = null,
        val player: ExoPlayer? = null,
        val notice: String? = null,
        val selectedAudioIndex: Int? = null,
        val selectedSubtitleIndex: Int? = null,
        val bitrateMbps: Int? = null,
        val mediaItem: EmbyItem? = null,
        val episodeQueue: List<EmbyItem> = emptyList(),
        val episodeQueueLoading: Boolean = false,
        val episodeQueueError: String? = null,
        val canPlayPreviousEpisode: Boolean = false,
        val canPlayNextEpisode: Boolean = false,
        val audioOnly: Boolean = false,
    )

    private val _state = MutableStateFlow(
        UiState(selectedAudioIndex = initialAudioIndex, selectedSubtitleIndex = initialSubtitleIndex),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var item: EmbyItem? = null
    private var startedHandleId: Long? = null
    private var service: PlaybackService? = null
    private var bound = false
    private var foreground = true
    private var screenLocked = false
    private var manualAudioOnly = false
    private var backgroundAudioOnlyActive = false
    private var activeServerAudioOnly = false
    private var requestedServerAudioOnly: Boolean? = null
    private var audioOnlyFallbackActive = false
    private var stopped = false
    private var pending: PreparedPlayback? = null
    private var activeCache: PrefetchedEpisode? = null
    private var playbackLoop: Job? = null
    private var switchingEpisode = false
    private var audioSelectionDisabled = initialAudioDisabled
    private var subtitleSelectionDisabled = initialSubtitleDisabled
    private var preloadAttempted = false
    private var preloadJob: Job? = null
    private var nextPreparedId = Long.MIN_VALUE
    private var preloaded: PreparedPlayback? = null

    private data class PreparedPlayback(
        val handle: PlaybackHandle,
        val cache: PrefetchedEpisode? = null,
        val episode: EmbyItem? = null,
        val prefs: PlaybackPrefs? = null,
        val replacement: StreamChange? = null,
    ) {
        fun discard() {
            handle.discard()
            cache?.discard()
        }
    }

    private data class StreamChange(
        val owner: PlaybackHandle,
        val bitrate: Int,
        val audio: Int?,
        val audioDisabled: Boolean,
        val subtitle: Int?,
        val localSubtitle: MediaItem.SubtitleConfiguration?,
    )

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (stopped) return
            service = (binder as PlaybackService.PlayerBinding).service
            service?.setMediaSessionEnabled(repository.playbackPrefs.value.controls.mediaSessionEnabled)
            service?.setNextEpisodeAction { moveEpisode(forward = true) }
            service?.setNextEpisodeAvailable(_state.value.canPlayNextEpisode)
            openPending()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            closeActivePlayback()
            _state.value = _state.value.copy(error = "播放服务已断开")
        }
    }
    private var forceTranscodeNext = repository.autoTranscode.value
    private var resolveJob: Job? = null
    private var resolveRequestId = 0L
    private var episodeQueueJob: Job? = null
    private var playlistJob: Job? = null
    private var episodeMoveJob: Job? = null
    private var episodeQueue: SeasonEpisodeQueue? = null
    private var episodeQueueSeriesId: String? = null
    private var episodeQueueSession: Session? = null
    internal val diagnostics = PlaybackDiagnostics.start()

    init {
        // long：播放器首次建链前从持久化偏好初始化解码顺序，单次播放菜单仍可临时覆盖视频模式。
        repository.playbackPrefs.value.options.let {
            rendering.applyDecoderPreferences(it.videoDecoderPreference, it.audioDecoderPreference)
        }
        bound = context.bindService(PlaybackService.bindingIntent(context), serviceConnection, Context.BIND_AUTO_CREATE)
        if (bound) {
            viewModelScope.launch {
                // long：媒体会话偏好可在播放服务存活期间变更，立即移除或恢复系统锁屏与耳机控制。
                repository.playbackPrefs.map { it.controls.mediaSessionEnabled }.distinctUntilChanged().collect { enabled ->
                    service?.setMediaSessionEnabled(enabled)
                }
            }
            reload(forceTranscode = repository.shouldForceTranscode())
            viewModelScope.launch {
                repository.session.collect { session ->
                    val owner = (_state.value.handle ?: pending?.handle)?.session
                    if (owner != null && !samePlaybackIdentity(owner, session)) {
                        stopPlayback()
                        _state.value = _state.value.copy(error = "账号或线路已变化，请重新打开播放器")
                    }
                }
            }
        } else {
            _state.value = UiState(loading = false, error = "无法连接播放器服务")
        }
    }

    fun reload(forceTranscode: Boolean, resumePositionMs: Long? = null) {
        if (stopped || !bound) return
        cancelPreload()
        forceTranscodeNext = forceTranscode
        _state.value = _state.value.copy(loading = true, error = null, notice = null)
        resolvePlayback(
            forceTranscode = forceTranscode,
            audioIndex = _state.value.selectedAudioIndex,
            subtitleIndex = _state.value.selectedSubtitleIndex,
            audioOnly = activeServerAudioOnly,
            // long：直连失败回退转码时沿用播放器已经播放到的位置，避免回到进入页面时的续播点。
            resumePositionMs = resumePositionMs ?: if (restartPlayback) {
                _state.value.player?.currentPosition?.coerceAtLeast(0) ?: 0L
            } else null,
        )
    }

    private fun resolvePlayback(
        forceTranscode: Boolean,
        audioIndex: Int?,
        subtitleIndex: Int?,
        resumePositionMs: Long? = null,
        change: StreamChange? = null,
        audioOnly: Boolean = activeServerAudioOnly,
    ) {
        val requestId = ++resolveRequestId
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            try {
                if (offlineDownloads != null) {
                    openOffline(requestId, offlineDownloads)
                    return@launch
                }
                val session = repository.requireSession()
                val detail = item ?: repository.item(itemId, session).also { item = it }
                if (_state.value.mediaItem?.id != detail.id) {
                    // long：片名弹层使用当前播放条目的简介与演员，解析到新分集时同步更新避免残留上一集资料。
                    _state.value = _state.value.copy(mediaItem = detail)
                }
                diagnostics.record("协商播放 转码=$forceTranscode")
                if (change == null) loadEpisodeQueue(detail, session)
                val resolvedPlan = repository.resolvePlayback(
                    item = detail,
                    forceTranscode = forceTranscode,
                    audioStreamIndex = audioIndex,
                    subtitleStreamIndex = subtitleIndex,
                    prefs = repository.playbackPrefs.value.let { prefs ->
                        if (change == null) prefs else prefs.copy(maxBitrateMbps = change.bitrate,
                            preferredHeight = if (change.bitrate == 0) 0 else prefs.preferredHeight)
                    },
                    session = session,
                    mediaSourceId = _state.value.plan?.takeIf { it.itemId == detail.id }?.mediaSourceId ?: sourceId,
                    audioOnly = audioOnly,
                    resumePositionMs = resumePositionMs ?: _state.value.player?.currentPosition?.takeIf { change != null },
                )
                // long：关闭选择属于当前集，直连失败重协商也必须保留，切到下一集才重新应用字幕偏好。
                val plan = if (change == null && subtitleSelectionDisabled) {
                    resolvedPlan.copy(defaultSubtitleIndex = null)
                } else resolvedPlan
                // long：后台音频回归要能区分模式决策、服务器协商和流加载，诊断只记路径而不记录地址或令牌。
                if (audioOnly) traceBackgroundAudio(
                    "后台音频计划 HLS=${resolvedPlan.isHls} 路径=${android.net.Uri.parse(resolvedPlan.url).encodedPath}",
                )
                // long：切换中旧流继续播放，等服务器返回后再读取实际进度，避免回跳到点菜单的时刻。
                val readyPlan = if (change != null) {
                    plan.copy(startPositionMs = _state.value.player?.currentPosition?.coerceAtLeast(0) ?: 0L,
                        defaultSubtitleIndex = plan.defaultSubtitleIndex.takeIf { change.subtitle != null })
                } else if (resumePositionMs != null) {
                    plan.copy(startPositionMs = resumePositionMs.coerceAtLeast(0))
                } else {
                    plan
                }
                val handle = makeHandle(requestId, session, readyPlan)
                if (requestId != resolveRequestId || stopped || !samePlaybackIdentity(session, repository.session.value)) {
                    handle.discard()
                    return@launch
                }
                if (change != null && (change.owner !== _state.value.handle || change.owner.isFinished ||
                        !change.accepts(readyPlan))) {
                    handle.discard()
                    _state.value = _state.value.copy(loading = false, notice = "服务器未提供所选播放流，已保留原流")
                    return@launch
                }
                pending?.discard()
                pending = PreparedPlayback(handle, replacement = change)
                openPending()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                if (requestId == resolveRequestId) {
                    diagnostics.record("协商失败 ${error.javaClass.simpleName}")
                    if (audioOnly) {
                        // long：服务端不支持音频-only协商时自动恢复原片源，后台仍可通过客户端停视频轨继续听。
                        audioOnlyFallbackActive = true
                        activeServerAudioOnly = false
                        requestedServerAudioOnly = null
                        viewModelScope.launch {
                            yield()
                            resolvePlayback(
                                forceTranscode = false,
                                audioIndex = audioIndex,
                                subtitleIndex = subtitleIndex,
                                resumePositionMs = _state.value.player?.currentPosition?.coerceAtLeast(0),
                                audioOnly = false,
                            )
                        }
                        return@launch
                    }
                    if (change != null && _state.value.handle === change.owner && !change.owner.isFinished) {
                        _state.value = _state.value.copy(loading = false, notice = "切换失败，已保留原流")
                        return@launch
                    }
                    closeActivePlayback()
                    _state.value = _state.value.copy(loading = false, error = error.userMessage())
                }
            }
        }
    }

    private suspend fun openOffline(requestId: Long, downloads: OfflineDownloads) {
        val (task, file) = downloads.playback(itemId)
        val audio = task.streams.filter { it.type == "Audio" }.mapIndexed { index, stream -> stream.toTrackOption(index + 1) }
        val subtitles = task.streams.filter { it.type == "Subtitle" }.mapIndexed { index, stream -> stream.toTrackOption(index + 1) }
        val selectable = subtitles.filter { it.isText || it.isEmbeddedPgs(task.container, false, false) }
        val prefs = repository.playbackPrefs.value
        val video = task.streams.firstOrNull { it.type == "Video" }
        val plan = PlaybackPlan(
            itemId = task.itemId,
            title = task.title,
            url = android.net.Uri.fromFile(file).toString(),
            isHls = false,
            transcode = false,
            mediaSourceId = task.sourceId,
            playSessionId = null,
            startPositionMs = task.positionMs,
            durationMs = task.durationMs,
            videoLabel = task.version,
            audioTracks = audio,
            subtitleTracks = subtitles,
            initialAudioIndex = preferredLanguageTrack(audio, prefs.audioLanguage, TrackOption::language)?.index,
            defaultSubtitleIndex = preferredLanguageTrack(selectable, prefs.subtitleLanguage, TrackOption::language)?.index
                ?: selectable.firstOrNull { it.isDefault }?.index,
            container = task.container,
            sourceContainer = task.container,
            sourceSizeBytes = file.length(),
            sourceBitrate = task.sourceBitrate,
            sourceVideo = video,
            videoWidth = video?.width,
            videoHeight = video?.height,
            isOffline = true,
        )
        // long：本地会话只保存已实际开播的进度。文件加载失败时保留之前的续播点。
        val handle = PlaybackHandle(
            id = requestId,
            plan = plan,
            session = null,
            onFinish = { position, _ ->
                if (startedHandleId == requestId) downloads.savePosition(task.id, offlinePosition(plan, position))
            },
        )
        pending?.discard()
        pending = PreparedPlayback(handle)
        openPending()
    }

    private fun loadEpisodeQueue(detail: EmbyItem, session: Session) {
        val seriesId = detail.seriesId?.takeIf { it.isNotBlank() && detail.type == "Episode" } ?: run {
            episodeQueueJob?.cancel()
            episodeQueueJob = null
            episodeQueue = null
            episodeQueueSeriesId = null
            episodeQueueSession = null
            service?.setNextEpisodeAvailable(false)
            _state.value = _state.value.copy(
                episodeQueue = emptyList(),
                episodeQueueLoading = false,
                canPlayPreviousEpisode = false,
                canPlayNextEpisode = false,
            )
            return
        }
        episodeQueueJob?.cancel()
        if (seriesId != episodeQueueSeriesId || !samePlaybackIdentity(session, episodeQueueSession)) {
            playlistJob?.cancel()
            episodeQueueSeriesId = seriesId
            episodeQueueSession = session
            episodeQueue = SeasonEpisodeQueue({ repository.seasons(seriesId, session) }) { seasonId ->
                repository.episodes(seriesId, seasonId, session)
            }
        }
        val queue = episodeQueue ?: return
        _state.value = _state.value.copy(episodeQueue = listOf(detail),
            canPlayPreviousEpisode = false, canPlayNextEpisode = false, episodeQueueError = null)
        service?.setNextEpisodeAvailable(false)
        episodeQueueJob = viewModelScope.launch {
            try {
                val loaded = queue.snapshot(detail)
                if (queue === episodeQueue && detail.id == itemId && !stopped) {
                    _state.value = _state.value.copy(episodeQueue = loaded.episodes,
                        canPlayPreviousEpisode = loaded.canGoBack, canPlayNextEpisode = loaded.canGoForward)
                    service?.setNextEpisodeAvailable(loaded.canGoForward)
                    advanceIfEnded()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (queue === episodeQueue && detail.id == itemId && !stopped) {
                    service?.setNextEpisodeAvailable(false)
                    _state.value = _state.value.copy(episodeQueueError = failure.userMessage())
                }
            }
        }
    }

    fun loadPlaylist() {
        val queue = episodeQueue ?: return
        if (stopped || playlistJob?.isActive == true) return
        _state.value = _state.value.copy(episodeQueueLoading = true, episodeQueueError = null)
        playlistJob = viewModelScope.launch {
            try {
                val episodes = queue.loadPlaylist()
                val current = item ?: return@launch
                val loaded = queue.snapshot(current)
                if (queue === episodeQueue && !stopped) _state.value = _state.value.copy(episodeQueue = episodes,
                    canPlayPreviousEpisode = loaded.canGoBack, canPlayNextEpisode = loaded.canGoForward)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _state.value = _state.value.copy(episodeQueueError = failure.userMessage())
            } finally {
                if (queue === episodeQueue) _state.value = _state.value.copy(episodeQueueLoading = false)
            }
        }
    }

    private fun StreamChange.accepts(plan: PlaybackPlan): Boolean =
        acceptsPlaybackChange(bitrate, audio, plan)

    fun switchStream(
        bitrate: Int,
        audio: Int?,
        subtitle: Int?,
        localSubtitle: MediaItem.SubtitleConfiguration?,
        audioDisabled: Boolean = false,
    ) {
        val current = _state.value
        val owner = current.handle ?: return
        if (owner.plan.isOffline || owner.isFinished || stopped || switchingEpisode || current.loading) return
        // long：空音轨索引交由服务器选择默认轨，显式关闭状态单独保存以免切流后误静音。
        val change = StreamChange(owner, bitrate, audio, audioDisabled, subtitle, localSubtitle)
        _state.value = current.copy(loading = true, notice = "正在切换播放流…")
        resolvePlayback(forceTranscode = bitrate > 0, audioIndex = audio, subtitleIndex = subtitle, change = change)
    }

    fun updatePrefs(transform: (PlaybackPrefs) -> PlaybackPrefs) {
        viewModelScope.launch { repository.updatePlaybackPrefs(transform) }
    }

    private fun onPlayerError(handle: PlaybackHandle, error: Throwable? = null) {
        if (_state.value.handle !== handle || handle.isFinished) return
        // long：异常信息可能包含媒体 URL 或 api_key，只记固定错误码和异常类型。
        android.util.Log.e("EmbyDebug", "player error type=${error?.javaClass?.simpleName ?: "unknown"}")
        val plan = handle.plan
        if (plan.audioOnly) {
            // long：音频编码器或服务器转码不可用时仍保留声音，退回原片源并由客户端停用视频轨。
            audioOnlyFallbackActive = true
            activeServerAudioOnly = false
            requestedServerAudioOnly = null
            _state.value = _state.value.copy(notice = "服务器音频流不可用，已使用兼容播放模式")
            reload(forceTranscode = false, resumePositionMs = _state.value.player?.currentPosition?.coerceAtLeast(0))
            return
        }
        if (plan.isOffline) {
            closeActivePlayback()
            _state.value = _state.value.copy(error = "无法播放这个本地文件")
            return
        }
        if (plan.itemId != itemId) return
        if (plan.transcode || forceTranscodeNext) {
            closeActivePlayback()
            _state.value = _state.value.copy(error = "播放失败：服务器转码也未能返回可播放的视频流")
            return
        }
        _state.value = _state.value.copy(
            notice = "直连播放失败，已切换服务器转码",
            loading = true,
        )
        reload(forceTranscode = true, resumePositionMs = _state.value.player?.currentPosition?.coerceAtLeast(0))
    }

    suspend fun thumbnailSet(handle: PlaybackHandle): ThumbnailSet =
        repository.thumbnailSet(requireNotNull(handle.session), handle.plan)

    fun thumbnailUrl(handle: PlaybackHandle, frame: ThumbnailFrame): String =
        repository.thumbnailUrl(requireNotNull(handle.session), handle.plan, frame)

    fun setForeground(visible: Boolean, inPictureInPicture: Boolean, locked: Boolean = false) {
        screenLocked = locked
        foreground = !locked && (visible || inPictureInPicture)
        val controls = repository.playbackPrefs.value.controls
        val mode = backgroundPlaybackMode(visible, inPictureInPicture, controls, locked)
        backgroundAudioOnlyActive = mode == BackgroundPlaybackMode.AUDIO_ONLY
        val audioOnly = manualAudioOnly || backgroundAudioOnlyActive
        traceBackgroundAudio("前后台模式=$mode 锁屏=$locked 手动仅音频=$manualAudioOnly 服务器音频流=${_state.value.plan?.audioOnly == true}")
        if (!audioOnly) audioOnlyFallbackActive = false
        _state.value = _state.value.copy(audioOnly = audioOnly)
        service?.setBackgroundPlaybackActive(
            active = mode == BackgroundPlaybackMode.VIDEO || mode == BackgroundPlaybackMode.AUDIO_ONLY,
            audioOnly = mode == BackgroundPlaybackMode.AUDIO_ONLY,
        )
        if (mode == BackgroundPlaybackMode.PAUSE) _state.value.player?.pause()
        syncAudioOnlyPlayback(audioOnly)
    }

    fun setManualAudioOnly(enabled: Boolean) {
        manualAudioOnly = enabled
        val audioOnly = manualAudioOnly || backgroundAudioOnlyActive
        _state.value = _state.value.copy(audioOnly = audioOnly)
        if (!audioOnly) audioOnlyFallbackActive = false
        syncAudioOnlyPlayback(audioOnly)
    }

    private fun syncAudioOnlyPlayback(audioOnly: Boolean) {
        val current = _state.value
        val player = current.player ?: return
        val handle = current.handle ?: return
        // long：后台切流等待期间先隐藏视频；若 HLS 失败使用兼容流，返回前台时也必须重新启用视频轨。
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly).build()
        if (handle.plan.isOffline || handle.session == null) {
            return
        }

        val targetServerAudioOnly = audioOnly && !audioOnlyFallbackActive
        traceBackgroundAudio("音频流目标=$targetServerAudioOnly 当前=${handle.plan.audioOnly} 回退=$audioOnlyFallbackActive")
        if (handle.plan.audioOnly == targetServerAudioOnly) {
            if (requestedServerAudioOnly != null && requestedServerAudioOnly != targetServerAudioOnly) {
                // long：用户在服务端切流完成前改变前后台状态时，取消过期协商，避免旧模式晚到覆盖新选择。
                resolveJob?.cancel()
                resolveRequestId += 1
                pending?.discard()
                pending = null
                requestedServerAudioOnly = null
                _state.value = _state.value.copy(loading = false)
            }
            activeServerAudioOnly = targetServerAudioOnly
            return
        }
        if (requestedServerAudioOnly == targetServerAudioOnly) return

        requestedServerAudioOnly = targetServerAudioOnly
        activeServerAudioOnly = targetServerAudioOnly
        _state.value = _state.value.copy(
            loading = true,
            notice = if (targetServerAudioOnly) "正在切换低流量音频流…" else "正在恢复视频流…",
        )
        resolvePlayback(
            forceTranscode = false,
            audioIndex = current.selectedAudioIndex,
            subtitleIndex = current.selectedSubtitleIndex,
            resumePositionMs = player.currentPosition.coerceAtLeast(0),
            audioOnly = targetServerAudioOnly,
        )
    }

    fun playEpisode(episode: EmbyItem) {
        if (offlineDownloads != null || stopped || switchingEpisode || episode.id == itemId) return
        switchingEpisode = true
        // long：预载命中也要让旧的片源协商失效，否则旧请求晚到时会关闭已经打开的新分集。
        resolveRequestId += 1
        resolveJob?.cancel()
        resolveJob = null
        val prepared = preloaded?.takeIf {
            it.handle.plan.itemId == episode.id && it.prefs == repository.playbackPrefs.value &&
                !repository.shouldForceTranscode() && !it.handle.plan.transcode &&
                it.handle.session?.let { owner ->
                    repository.allowsEpisodePreload(owner) && samePlaybackIdentity(owner, repository.session.value)
                } == true
        }
        if (prepared != null) preloaded = null
        cancelPreload()
        itemId = episode.id
        restartPlayback = false
        audioSelectionDisabled = false
        subtitleSelectionDisabled = false
        item = prepared?.episode
        sourceId = null
        forceTranscodeNext = repository.shouldForceTranscode()
        _state.value = _state.value.copy(
            loading = true, error = null, notice = null,
            // long：播放列表已带当前分集简介与演职人员，切集时先显示该数据，不等片源协商往返。
            mediaItem = episode,
            selectedAudioIndex = null, selectedSubtitleIndex = null, bitrateMbps = null,
        )
        if (prepared != null) {
            prepared.episode?.let { loadEpisodeQueue(it, requireNotNull(prepared.handle.session)) }
            pending?.discard()
            pending = prepared
            openPending()
        } else {
            resolvePlayback(forceTranscodeNext, null, null)
        }
    }

    private fun makeHandle(id: Long, session: Session, plan: PlaybackPlan): PlaybackHandle {
        val reports = repository.playbackReportQueue(session, plan)
        return PlaybackHandle(
            id = id,
            plan = plan,
            session = session,
            onFinish = reports::finish,
            onStarted = reports::start,
            onProgress = reports::progress,
            onTransfer = reports::transfer,
        )
    }

    private fun samePlaybackIdentity(a: Session, b: Session?): Boolean =
        b != null && a.serverUrl == b.serverUrl && a.userId == b.userId && a.token == b.token && a.deviceId == b.deviceId

    private fun openPending() {
        val host = service ?: return
        val prepared = pending ?: return
        pending = null
        val (handle, cache) = prepared
        val change = prepared.replacement
        val disableAudioOnOpen = change?.let { audioOutputDisabledAfterStreamChange(it.audio, it.audioDisabled) }
            ?: audioSelectionDisabled
        val previous = _state.value.player
        val wasPlaying = previous?.playWhenReady
        val speed = previous?.playbackParameters?.speed
        val playbackOptions = repository.playbackPrefs.value.options
        val backgroundMode = backgroundPlaybackMode(foreground, false, repository.playbackPrefs.value.controls, screenLocked)
        backgroundAudioOnlyActive = backgroundMode == BackgroundPlaybackMode.AUDIO_ONLY
        val audioOnly = manualAudioOnly || backgroundAudioOnlyActive
        val player = try {
            rendering.applyDecoderPreferences(playbackOptions.videoDecoderPreference, playbackOptions.audioDecoderPreference)
            host.open(
                handle,
                repository.streamClient(),
                diagnostics,
                cache,
                rendering,
                playbackOptions,
                change?.localSubtitle,
                mediaSessionEnabled = repository.playbackPrefs.value.controls.mediaSessionEnabled,
                artworkUrl = _state.value.mediaItem?.let { repository.posterUrl(it, maxHeight = 300) },
                seriesTitle = _state.value.mediaItem?.seriesName,
            )
        } catch (error: RuntimeException) {
            prepared.discard()
            closeActivePlayback()
            _state.value = _state.value.copy(loading = false, error = error.userMessage())
            return
        }
        if (change != null) {
            audioSelectionDisabled = disableAudioOnOpen
            subtitleSelectionDisabled = change.subtitle == null && change.localSubtitle == null
        }
        activeCache?.discard()
        activeCache = cache
        requestedServerAudioOnly = null
        activeServerAudioOnly = handle.plan.audioOnly
        cancelPreload()
        preloadAttempted = false
        switchingEpisode = false
        startedHandleId = null
        if (audioOnly || change != null || disableAudioOnOpen) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, disableAudioOnOpen).build()
        }
        if (change != null) forceTranscodeNext = handle.plan.transcode
        _state.value = _state.value.copy(loading = false, error = null, plan = handle.plan, handle = handle,
            player = player,
            notice = "服务器音频流不可用，已使用兼容播放模式".takeIf { audioOnly && audioOnlyFallbackActive },
            bitrateMbps = change?.bitrate,
            audioOnly = audioOnly,
            // long：初次开播后保留已解析的轨道，回退转码才能继续协商同一条音轨和字幕。
            selectedAudioIndex = (if (change != null) change.audio else initialAudioIndex(handle.plan))
                .takeUnless { disableAudioOnOpen },
            selectedSubtitleIndex = if (change != null) change.subtitle else handle.plan.defaultSubtitleIndex)
        val prefs = repository.playbackPrefs.value
        val savedSpeed = prefs.lastSpeed.takeIf { prefs.rememberSpeed && it.isFinite() } ?: 1f
        player.setPlaybackSpeed((if (change != null && speed != null) speed else savedSpeed).coerceIn(0.1f, 8f))
        player.addListener(object : Player.Listener {
            private var initialTracksApplied = false

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (!initialTracksApplied && tracks.groups.isNotEmpty()) {
                    initialTracksApplied = true
                    // long：后台切集时没有视频页面参与，首选音轨仍要随新片源生效。
                    applyPlayerTrackSelection(player, handle.plan, initialAudioIndex(handle.plan),
                        handle.plan.defaultSubtitleIndex, change?.localSubtitle != null)
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (_state.value.handle !== handle || handle.isFinished) return
                if (state == Player.STATE_READY && startedHandleId != handle.id) {
                    startedHandleId = handle.id
                    if (handle.session != null) handle.reportStarted(player.currentPosition)
                }
                if (state == Player.STATE_ENDED) {
                    if (handle.plan.isOffline) reportProgress(handle, player)
                    else advanceIfEnded()
                }
                // long：通知的停止也可能发生在首次缓冲期间，同样需要结束服务端会话并释放播放器。
                if (state == Player.STATE_IDLE && player.playerError == null) {
                    viewModelScope.launch {
                        yield()
                        if (_state.value.handle === handle && player.playbackState == Player.STATE_IDLE && player.playerError == null) {
                            closeActivePlayback()
                            _state.value = _state.value.copy(error = "播放已停止")
                        }
                    }
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (_state.value.handle === handle && startedHandleId == handle.id && !handle.isFinished) {
                    reportProgress(handle, player)
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                viewModelScope.launch {
                    yield()
                    onPlayerError(handle, error)
                }
            }
        })
        player.playWhenReady = (change == null || wasPlaying == true) &&
            backgroundMode != BackgroundPlaybackMode.PAUSE
        service?.setBackgroundPlaybackActive(
            active = backgroundMode == BackgroundPlaybackMode.VIDEO || backgroundMode == BackgroundPlaybackMode.AUDIO_ONLY,
            audioOnly = backgroundMode == BackgroundPlaybackMode.AUDIO_ONLY,
        )
        player.prepare()
        // long：后台在初始播放协商期间可能已进入仅音频状态，播放器就绪后补做服务端音频流切换。
        syncAudioOnlyPlayback(audioOnly)
        playbackLoop?.cancel()
        playbackLoop = viewModelScope.launch {
            var ticks = 0
            while (!handle.isFinished) {
                delay(1_000)
                if (_state.value.handle !== handle || handle.isFinished) break
                if (sleepTimerExpired(timerDeadlineMs, android.os.SystemClock.elapsedRealtime())) {
                    setTimer(0)
                    player.pause()
                    _state.value = _state.value.copy(notice = "定时关闭已执行")
                }
                if (++ticks % 15 == 0 && startedHandleId == handle.id) reportProgress(handle, player)
                maybePreloadNext(handle, player)
            }
        }
    }

    private fun reportProgress(handle: PlaybackHandle, player: ExoPlayer) {
        val position = player.currentPosition
        val owner = handle.session
        if (owner == null) {
            offlineDownloads?.savePosition(itemId, offlinePosition(handle.plan, position))
            return
        }
        val paused = !player.playWhenReady
        handle.reportProgress(position, paused)
    }

    private fun offlinePosition(plan: PlaybackPlan, position: Long): Long =
        if (plan.durationMs > 0 && position >= plan.durationMs - 1_000) 0 else position.coerceAtLeast(0)

    private fun advanceIfEnded() {
        val player = _state.value.player ?: return
        val handle = _state.value.handle ?: return
        if (player.playbackState != Player.STATE_ENDED || !player.playWhenReady || handle.isFinished) return
        // long：锁屏时 Compose 可能停止收集状态，仍由同一播放会话推进到下一集。
        moveEpisode(forward = true, ended = true)
    }

    fun moveEpisode(forward: Boolean, ended: Boolean = false) {
        val queue = episodeQueue ?: return
        val handle = _state.value.handle ?: return
        val owner = handle.session ?: return
        val player = _state.value.player ?: return
        val current = item?.takeIf { it.id == handle.plan.itemId } ?: return
        if (stopped || switchingEpisode || episodeMoveJob?.isActive == true) return
        episodeMoveJob = viewModelScope.launch {
            try {
                // long：自然结束的调用来自播放器回调，等当前事件派发完成再替换播放会话。
                yield()
                val neighbor = queue.adjacent(current, forward)
                if (_state.value.handle !== handle || handle.isFinished || !samePlaybackIdentity(owner, repository.session.value)) return@launch
                if (ended && (player.playbackState != Player.STATE_ENDED || !player.playWhenReady)) return@launch
                neighbor?.let(::playEpisode)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (_state.value.handle === handle && !stopped) _state.value = _state.value.copy(notice = "无法获取相邻分集 · ${failure.userMessage()}")
            }
        }
    }

    private fun maybePreloadNext(handle: PlaybackHandle, player: ExoPlayer) {
        val owner = handle.session ?: return
        val prefs = repository.playbackPrefs.value
        if (!prefs.options.preloadNextEpisode || !repository.allowsEpisodePreload(owner)) {
            if (preloadJob != null || preloaded != null) cancelPreload()
            return
        }
        if (preloadAttempted || switchingEpisode || repository.shouldForceTranscode() || handle.plan.transcode ||
            !player.isPlaying || player.duration <= 0 || !NextEpisodeCache.supports(handle)
        ) return
        val remaining = player.duration - player.currentPosition
        if (remaining !in 3_000L..45_000L || player.totalBufferedDuration < minOf(remaining, 6_000L)) return
        val queue = episodeQueue ?: return
        val current = item?.takeIf { it.id == handle.plan.itemId } ?: return
        preloadAttempted = true
        preloadJob = viewModelScope.launch {
            var candidate: PlaybackHandle? = null
            var cached: PrefetchedEpisode? = null
            try {
                val next = queue.adjacent(current, forward = true) ?: return@launch
                val detail = repository.item(next.id, owner)
                val plan = repository.resolvePlayback(detail, forceTranscode = false, session = owner, prefs = prefs)
                val target = makeHandle(++nextPreparedId, owner, plan).also { candidate = it }
                if (!NextEpisodeCache.supports(target)) return@launch
                cached = NextEpisodeCache.write(
                    context = context,
                    handle = target,
                    client = repository.streamClient(),
                    diagnostics = diagnostics,
                    maxSizeMb = prefs.options.nextEpisodePreloadMb,
                )
                if (cached != null && _state.value.handle === handle && repository.playbackPrefs.value == prefs &&
                    samePlaybackIdentity(owner, repository.session.value)
                ) {
                    preloaded = PreparedPlayback(target, cached, detail, prefs)
                    candidate = null
                    cached = null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                diagnostics.record("下一集预加载失败 ${error.javaClass.simpleName}")
            } finally {
                candidate?.discard()
                cached?.discard()
            }
        }
    }

    private fun cancelPreload() {
        preloadJob?.cancel()
        preloadJob = null
        preloaded?.discard()
        preloaded = null
    }

    private fun closeActivePlayback() {
        playbackLoop?.cancel()
        playbackLoop = null
        cancelPreload()
        service?.setNextEpisodeAvailable(false)
        val handle = _state.value.handle
        if (handle != null) service?.close(handle)
        activeCache?.discard()
        activeCache = null
        switchingEpisode = false
        _state.value = _state.value.copy(handle = null, player = null)
    }

    fun stopPlayback() {
        if (stopped) return
        stopped = true
        service?.setNextEpisodeAction(null)
        service?.setNextEpisodeAvailable(false)
        resolveRequestId += 1
        resolveJob?.cancel()
        episodeQueueJob?.cancel()
        playlistJob?.cancel()
        episodeMoveJob?.cancel()
        pending?.discard()
        pending = null
        closeActivePlayback()
        if (bound) context.unbindService(serviceConnection)
        bound = false
        service = null
    }

    override fun onCleared() = stopPlayback()

    fun retry() {
        val force = _state.value.plan?.takeIf { it.itemId == itemId }?.transcode ?: repository.shouldForceTranscode()
        reload(forceTranscode = force)
    }
}
