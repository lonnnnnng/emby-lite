package com.yellowgm.emby.data

import com.yellowgm.emby.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class EmbyRepository(
    private val api: EmbyApi,
    private val store: SessionStore,
    private val scope: CoroutineScope,
) {

    data class Prefill(
        val serverInput: String = BuildConfig.DEFAULT_SERVER,
        val username: String = BuildConfig.DEFAULT_USER,
        val password: String = BuildConfig.DEFAULT_PASSWORD,
    )

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _autoTranscode = MutableStateFlow(false)
    val autoTranscode: StateFlow<Boolean> = _autoTranscode.asStateFlow()

    private val _prefill = MutableStateFlow(Prefill())
    val prefill: StateFlow<Prefill> = _prefill.asStateFlow()

    init {
        scope.launch {
            val stored = runCatching { store.current() }.getOrDefault(StoredConnection())
            _autoTranscode.value = stored.autoTranscode
            _prefill.value = Prefill(
                serverInput = stored.serverInput.ifBlank { BuildConfig.DEFAULT_SERVER },
                username = stored.username.ifBlank { BuildConfig.DEFAULT_USER },
                password = stored.password.ifBlank { BuildConfig.DEFAULT_PASSWORD },
            )
            val deviceId = runCatching { store.deviceId() }.getOrNull()
            if (deviceId != null && stored.token.isNotBlank() && stored.userId.isNotBlank() && stored.serverInput.isNotBlank()) {
                val base = EmbyApi.normalizeBase(stored.serverInput)
                _session.value = Session(
                    serverUrl = base,
                    userId = stored.userId,
                    userName = stored.username,
                    token = stored.token,
                    deviceId = deviceId,
                )
                runCatching { api.publicInfo(base) }.onSuccess { info ->
                    _session.value = _session.value?.copy(serverName = info.serverName)
                }
            }
            _ready.value = true
        }
    }

    suspend fun login(serverInput: String, username: String, password: String): Session {
        val base = EmbyApi.normalizeBase(serverInput)
        require(base.isNotBlank()) { "请填写服务器地址" }
        val info = api.publicInfo(base)
        val deviceId = store.deviceId()
        val auth = api.authenticate(base, username.trim(), password, deviceId)
        val user = auth.user ?: throw EmbyException(200, "登录响应缺少用户信息", base)
        check(auth.accessToken.isNotBlank()) { "登录响应缺少 AccessToken" }
        val session = Session(
            serverUrl = base,
            userId = user.id,
            userName = user.name ?: username.trim(),
            token = auth.accessToken,
            deviceId = deviceId,
            serverName = info.serverName,
        )
        store.saveLogin(base, username.trim(), password, user.id, auth.accessToken)
        _session.value = session
        _prefill.value = Prefill(base, username.trim(), password)
        return session
    }

    suspend fun logout() {
        store.clearLogin()
        _session.value = null
    }

    suspend fun setAutoTranscode(enabled: Boolean) {
        _autoTranscode.value = enabled
        store.setAutoTranscode(enabled)
    }

    suspend fun views(): List<EmbyItem> = api.views(requireSession()).items

    suspend fun latestItems(libraryId: String, limit: Int = 20): List<EmbyItem> =
        api.items(
            session = requireSession(),
            parentId = libraryId,
            startIndex = 0,
            limit = limit,
            sortBy = "DateCreated",
            sortOrder = "Descending",
            recursive = true,
        ).items

    suspend fun items(
        parentId: String?,
        includeItemTypes: String? = null,
        startIndex: Int = 0,
        limit: Int = PAGE_SIZE,
        sortBy: String? = "SortName",
        recursive: Boolean = false,
    ): QueryResult = api.items(
        session = requireSession(),
        parentId = parentId,
        includeItemTypes = includeItemTypes,
        startIndex = startIndex,
        limit = limit,
        sortBy = sortBy,
        recursive = recursive,
    )

    suspend fun item(itemId: String): EmbyItem = api.item(requireSession(), itemId)

    suspend fun search(query: String): List<EmbyItem> =
        api.search(requireSession(), query.trim()).items

    suspend fun favorites(): List<EmbyItem> = api.favorites(requireSession()).items

    suspend fun setFavorite(itemId: String, favorite: Boolean) {
        api.setFavorite(requireSession(), itemId, favorite)
    }

    suspend fun episodes(seriesId: String): List<EmbyItem> =
        api.episodes(requireSession(), seriesId).items

    suspend fun resolvePlayback(
        item: EmbyItem,
        forceTranscode: Boolean,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int? = null,
    ): PlaybackPlan {
        val session = requireSession()
        val response = api.playbackInfo(
            session = session,
            itemId = item.id,
            forceTranscode = forceTranscode,
            audioStreamIndex = audioStreamIndex,
            subtitleStreamIndex = subtitleStreamIndex,
        )
        val source = response.mediaSources.firstOrNull()
            ?: throw EmbyException(200, "服务器没有返回可播放的媒体源", item.id)
        val canDirectPlay = source.supportsDirectPlay && !forceTranscode
        val directUrl = api.directStreamUrl(session, item.id, source.id, response.playSessionId)
        val transcodeUrl = source.transcodingUrl?.let { api.absoluteUrl(session, it) }
        val url = if (canDirectPlay || transcodeUrl == null) directUrl else transcodeUrl
        val video = source.mediaStreams.firstOrNull { it.type.equals("Video", true) }
        val videoLabel = video?.let { stream ->
            buildString {
                stream.codec?.uppercase()?.let { append(it) }
                if (stream.width != null && stream.height != null) {
                    if (isNotEmpty()) append(' ')
                    append("${stream.width}x${stream.height}")
                }
            }.ifBlank { null }
        }
        val audioTracks = source.mediaStreams
            .filter { it.type == "Audio" }
            .mapIndexed { position, stream -> stream.toTrackOption(position + 1) }

        val subtitleStreams = source.mediaStreams.filter { it.type == "Subtitle" }
        val subtitleTracks = subtitleStreams.mapIndexed { position, stream ->
            stream.toTrackOption(position + 1)
        }
        val subtitleUrls = subtitleStreams
            .filter { it.isTextSubtitleStream }
            .associate { stream ->
                val format = if (stream.codec?.lowercase() in setOf("webvtt", "vtt")) "vtt" else "srt"
                stream.index to api.subtitleUrl(session, item.id, source.id, stream.index, format)
            }

        return PlaybackPlan(
            itemId = item.id,
            title = item.name,
            url = url,
            isHls = url.contains(".m3u8", ignoreCase = true),
            transcode = !canDirectPlay,
            mediaSourceId = source.id,
            playSessionId = response.playSessionId,
            startPositionMs = ticksToMs(item.userData?.playbackPositionTicks ?: 0),
            durationMs = ticksToMs(item.runTimeTicks ?: source.runTimeTicks ?: 0),
            videoLabel = videoLabel,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            defaultSubtitleIndex = source.defaultSubtitleStreamIndex,
            subtitleUrls = subtitleUrls,
        )
    }

    fun posterUrl(item: EmbyItem, maxHeight: Int = 480): String? {
        val session = _session.value ?: return null
        val tag = item.primaryImageTag
        val imageItemId = when {
            tag != null -> item.id
            item.seriesId != null -> item.seriesId
            else -> return null
        }
        return buildString {
            append(session.serverUrl)
            append("/Items/")
            append(imageItemId)
            append("/Images/Primary?maxHeight=")
            append(maxHeight)
            append("&quality=90&api_key=")
            append(session.token)
            if (tag != null) {
                append("&tag=")
                append(tag)
            }
        }
    }

    suspend fun reportStart(plan: PlaybackPlan, positionMs: Long) {
        val session = _session.value ?: return
        runCatching { api.reportStart(session, plan, msToTicks(positionMs).toLong()) }
    }

    suspend fun reportProgress(plan: PlaybackPlan, positionMs: Long, paused: Boolean) {
        val session = _session.value ?: return
        runCatching { api.reportProgress(session, plan, msToTicks(positionMs).toLong(), paused) }
    }

    suspend fun reportStop(plan: PlaybackPlan, positionMs: Long) {
        val session = _session.value ?: return
        runCatching { api.reportStop(session, plan, msToTicks(positionMs).toLong()) }
    }

    fun requireSession(): Session = _session.value ?: throw EmbyException(401, "尚未登录", "")

    private fun MediaStream.toTrackOption(position: Int): TrackOption {
        val isSubtitle = type == "Subtitle"
        val prefix = if (isSubtitle) "字幕" else "音轨"
        val descriptor = listOfNotNull(
            codec?.uppercase(),
            channels?.let { if (!isSubtitle) "${it}ch" else null },
            language?.takeIf { it != "und" && it.isNotBlank() },
        ).joinToString(" · ")
        val title = title?.takeIf { it.isNotBlank() }
            ?: displayTitle?.takeIf { it.isNotBlank() }
        val label = when {
            title != null -> title
            descriptor.isNotBlank() -> "$prefix $position · $descriptor"
            else -> "$prefix $position"
        }
        return TrackOption(
            index = index,
            label = label,
            language = language,
            codec = codec,
            isDefault = isDefault,
            isText = isTextSubtitleStream,
        )
    }

    companion object {
        const val PAGE_SIZE = 100

        fun ticksToMs(ticks: Long): Long = ticks / 10_000
        fun msToTicks(ms: Long): Long = ms * 10_000
    }
}
