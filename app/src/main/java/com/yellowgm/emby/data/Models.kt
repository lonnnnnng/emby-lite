package com.yellowgm.emby.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class PublicSystemInfo(
    @SerialName("ServerName") val serverName: String? = null,
    @SerialName("Version") val version: String? = null,
    @SerialName("Id") val id: String? = null,
)

@Serializable
data class UserInfo(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String? = null,
    @SerialName("Policy") val policy: UserPolicy? = null,
    @SerialName("PrimaryImageTag") val primaryImageTag: String? = null,
)

@Serializable
data class UserPolicy(@SerialName("IsAdministrator") val isAdministrator: Boolean = false)

@Serializable
data class AuthResult(
    @SerialName("AccessToken") val accessToken: String = "",
    @SerialName("User") val user: UserInfo? = null,
    @SerialName("ServerId") val serverId: String? = null,
)

@Serializable
data class ThumbnailSet(
    @SerialName("AspectRatio") val aspectRatio: Float = 16f / 9f,
    @SerialName("Thumbnails") val thumbnails: List<ThumbnailFrame> = emptyList(),
) {
    fun frameAt(positionMs: Long): ThumbnailFrame? {
        // long：服务器会按时间返回关键帧索引。定位先前一帧，拖动时保留正确的时间戳来取单图。
        val ticks = positionMs.coerceIn(0, Long.MAX_VALUE / 10_000) * 10_000
        val index = thumbnails.binarySearchBy(ticks, selector = ThumbnailFrame::positionTicks)
        return thumbnails.getOrNull(if (index >= 0) index else (-index - 2).coerceAtLeast(0))
    }
}

@Serializable
data class ThumbnailFrame(
    @SerialName("PositionTicks") val positionTicks: Long = 0,
    @SerialName("ImageTag") val imageTag: String? = null,
)

@Serializable
data class DisplayPreferences(
    @SerialName("Id") val id: String = "EmbyLite-home",
    @SerialName("Client") val client: String = "EmbyLite",
    @SerialName("SortBy") val sortBy: String? = null,
    @SerialName("CustomPrefs") val customPrefs: Map<String, String> = emptyMap(),
)

@Serializable
data class PersonInfo(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("Role") val role: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("PrimaryImageTag") val primaryImageTag: String? = null,
)

@Serializable
data class StudioInfo(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("PrimaryImageTag") val primaryImageTag: String? = null,
)

@Serializable
data class ExternalUrlInfo(
    @SerialName("Name") val name: String? = null,
    @SerialName("Url") val url: String? = null,
)

/** Extra material attached to an item: trailers, theme songs, featurettes. */
@Serializable
data class MediaAttachment(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("MediaType") val mediaType: String? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
)

@Serializable
data class UserItemData(
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long = 0,
    @SerialName("Played") val played: Boolean = false,
    @SerialName("IsFavorite") val isFavorite: Boolean = false,
    @SerialName("PlayCount") val playCount: Int = 0,
    @SerialName("LastPlayedDate") val lastPlayedDate: String? = null,
    @SerialName("UnplayedItemCount") val unplayedItemCount: Int? = null,
)

@Serializable
data class EmbyItem(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: String? = null,
    @SerialName("CollectionType") val collectionType: String? = null,
    @SerialName("IsFolder") val isFolder: Boolean = false,
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("ProviderIds") val providerIds: Map<String, String> = emptyMap(),
    @SerialName("UserData") val userData: UserItemData? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("SeriesId") val seriesId: String? = null,
    @SerialName("SeasonId") val seasonId: String? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
    @SerialName("Overview") val overview: String? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("EndDate") val endDate: String? = null,
    @SerialName("PrimaryImageAspectRatio") val primaryImageAspectRatio: Double? = null,
    @SerialName("Trickplay") val trickplay: JsonElement? = null,
    @SerialName("ChildCount") val childCount: Int = 0,
    @SerialName("RecursiveItemCount") val recursiveItemCount: Int? = null,
    @SerialName("People") val people: List<PersonInfo> = emptyList(),
    @SerialName("Studios") val studios: List<StudioInfo> = emptyList(),
    @SerialName("ExternalUrls") val externalUrls: List<ExternalUrlInfo> = emptyList(),
    @SerialName("PremiereDate") val premiereDate: String? = null,
    @SerialName("BirthDate") val birthDate: String? = null,
    @SerialName("BirthPlace") val birthPlace: String? = null,
    @SerialName("ProductionLocations") val productionLocations: List<String> = emptyList(),
    @SerialName("DateCreated") val dateCreated: String? = null,
    @SerialName("OfficialRating") val officialRating: String? = null,
    @SerialName("CommunityRating") val communityRating: Double? = null,
    @SerialName("Taglines") val taglines: List<String> = emptyList(),
    @SerialName("BackdropImageTags") val backdropImageTags: List<String> = emptyList(),
    @SerialName("ParentBackdropItemId") val parentBackdropItemId: String? = null,
    @SerialName("ParentBackdropImageTags") val parentBackdropImageTags: List<String> = emptyList(),
    @SerialName("Genres") val genres: List<String> = emptyList(),
    @SerialName("Status") val status: String? = null,
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryImageTag: String? = null,
    @SerialName("MediaSources") val mediaSources: List<MediaSource> = emptyList(),
    @SerialName("MediaStreams") val mediaStreams: List<MediaStream> = emptyList(),
    @SerialName("Chapters") val chapters: List<ChapterInfo> = emptyList(),
    @SerialName("CanDownload") val canDownload: Boolean? = null,
    @SerialName("CanDelete") val canDelete: Boolean? = null,
    @SerialName("Path") val path: String? = null,
    @SerialName("ParentId") val parentId: String? = null,
) {
    val isPlayable: Boolean
        get() = type in PLAYABLE_TYPES

    val primaryImageTag: String? get() = imageTags["Primary"]

    /** "S01E02" style label for episodes. */
    val episodeLabel: String?
        get() {
            if (type != "Episode") return null
            val season = parentIndexNumber ?: return null
            val episode = indexNumber ?: return null
            return "S%dE%d".format(season, episode)
        }

    companion object {
        private val PLAYABLE_TYPES = setOf(
            "Movie", "Episode", "Video", "MusicVideo", "Audio", "TvChannel", "LiveTvProgram",
        )
    }
}

// long：混合库可能缺少 CollectionType，平铺浏览按作品取数，避免目录和分集占满网格。
internal fun libraryItemTypes(collectionType: String?): String = when (collectionType?.lowercase()) {
    "tvshows" -> "Series"
    "movies" -> "Movie,Video"
    "music" -> "MusicAlbum,Audio"
    "musicvideos" -> "MusicVideo"
    "boxsets" -> "BoxSet"
    "homevideos" -> "Video"
    "livetv" -> "TvChannel,LiveTvProgram"
    "photos" -> "PhotoAlbum,Photo,Video"
    else -> "Movie,Series,Video,MusicVideo,MusicAlbum,BoxSet,Audio"
}

@Serializable
data class QueryResult(
    @SerialName("Items") val items: List<EmbyItem> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int = 0,
)

@Serializable
internal data class LibraryCounts(
    @SerialName("MovieCount") val movies: Int = 0,
    @SerialName("SeriesCount") val series: Int = 0,
    @SerialName("EpisodeCount") val episodes: Int = 0,
)

@Serializable
data class PlaybackInfoResponse(
    @SerialName("MediaSources") val mediaSources: List<MediaSource> = emptyList(),
    @SerialName("PlaySessionId") val playSessionId: String? = null,
)

@Serializable
data class MediaSource(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("Size") val size: Long? = null,
    @SerialName("Bitrate") val bitrate: Long? = null,
    @SerialName("SupportsDirectPlay") val supportsDirectPlay: Boolean = false,
    @SerialName("SupportsDirectStream") val supportsDirectStream: Boolean = false,
    @SerialName("SupportsTranscoding") val supportsTranscoding: Boolean = false,
    @SerialName("DirectStreamUrl") val directStreamUrl: String? = null,
    @SerialName("TranscodingUrl") val transcodingUrl: String? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("DefaultAudioStreamIndex") val defaultAudioStreamIndex: Int? = null,
    @SerialName("DefaultSubtitleStreamIndex") val defaultSubtitleStreamIndex: Int? = null,
    @SerialName("Chapters") val chapters: List<ChapterInfo> = emptyList(),
    @SerialName("MediaStreams") val mediaStreams: List<MediaStream> = emptyList(),
    @SerialName("ETag") val etag: String? = null,
    @SerialName("Path") val path: String? = null,
    @SerialName("Protocol") val protocol: String? = null,
    @SerialName("IsRemote") val isRemote: Boolean = false,
    @SerialName("IsInfiniteStream") val isInfiniteStream: Boolean = false,
)

@Serializable
data class MediaStream(
    @SerialName("Type") val type: String? = null,
    @SerialName("Codec") val codec: String? = null,
    @SerialName("CodecTag") val codecTag: String? = null,
    @SerialName("VideoRange") val videoRange: String? = null,
    @SerialName("VideoRangeType") val videoRangeType: String? = null,
    @SerialName("ExtendedVideoType") val extendedVideoType: String? = null,
    @SerialName("ExtendedVideoSubTypeDescription") val extendedVideoSubTypeDescription: String? = null,
    @SerialName("Width") val width: Int? = null,
    @SerialName("Height") val height: Int? = null,
    @SerialName("Channels") val channels: Int? = null,
    @SerialName("ChannelLayout") val channelLayout: String? = null,
    @SerialName("BitRate") val bitrate: Long? = null,
    @SerialName("BitDepth") val bitDepth: Int? = null,
    @SerialName("SampleRate") val sampleRate: Int? = null,
    @SerialName("AspectRatio") val aspectRatio: String? = null,
    @SerialName("AverageFrameRate") val averageFrameRate: Float? = null,
    @SerialName("Profile") val profile: String? = null,
    @SerialName("ColorSpace") val colorSpace: String? = null,
    @SerialName("ColorTransfer") val colorTransfer: String? = null,
    @SerialName("ColorPrimaries") val colorPrimaries: String? = null,
    @SerialName("PixelFormat") val pixelFormat: String? = null,
    @SerialName("Level") val level: Int? = null,
    @SerialName("IsInterlaced") val isInterlaced: Boolean = false,
    @SerialName("IsDefault") val isDefault: Boolean = false,
    @SerialName("IsTextSubtitleStream") val isTextSubtitleStream: Boolean = false,
    @SerialName("IsExternal") val isExternal: Boolean = false,
    @SerialName("Language") val language: String? = null,
    @SerialName("Title") val title: String? = null,
    @SerialName("DisplayTitle") val displayTitle: String? = null,
    @SerialName("Index") val index: Int = 0,
)

/** A chapter marker returned by Emby for the media source. */
@Serializable
data class ChapterInfo(
    @SerialName("StartPositionTicks") val startPositionTicks: Long = 0,
    @SerialName("Name") val name: String? = null,
    @SerialName("ImageTag") val imageTag: String? = null,
    @SerialName("ChapterIndex") val chapterIndex: Int? = null,
    @SerialName("MarkerType") val markerType: String? = null,
)

/** A selectable audio or subtitle track, mapped from an Emby media stream. */
data class TrackOption(
    val index: Int,
    val label: String,
    val language: String? = null,
    val codec: String? = null,
    val isDefault: Boolean = false,
    val isText: Boolean = true,
    val isExternal: Boolean = false,
    val title: String? = null,
)

internal fun MediaStream.toTrackOption(position: Int): TrackOption {
    val isSubtitle = type == "Subtitle"
    val prefix = if (isSubtitle) "字幕" else "音轨"
    val descriptor = listOfNotNull(
        codec?.uppercase(),
        channels?.let { if (!isSubtitle) "${it}ch" else null },
        language?.takeIf { it != "und" && it.isNotBlank() },
    ).joinToString(" · ")
    val title = title?.takeIf { it.isNotBlank() }
        ?: displayTitle?.takeIf { it.isNotBlank() }
    val base = when {
        title != null -> title
        descriptor.isNotBlank() -> "$prefix $position · $descriptor"
        else -> "$prefix $position"
    }
    // long：同语言字幕可能重名，保留流索引便于用户区分同名轨道。
    val label = if (isSubtitle) "$base [$index]" else base
    return TrackOption(
        index = index,
        label = label,
        language = language,
        codec = codec,
        isDefault = isDefault,
        isText = isTextSubtitleStream,
        title = this.title,
        isExternal = isExternal,
    )
}


internal val pgsCodecs = setOf("pgs", "pgssub", "hdmv_pgs_subtitle")

internal val TrackOption.isPgs: Boolean get() = codec?.lowercase() in pgsCodecs

internal fun TrackOption.isEmbeddedPgs(container: String?, transcode: Boolean, isHls: Boolean): Boolean =
    isPgs && !isExternal && !transcode && !isHls && container?.lowercase() in setOf("mkv", "matroska")

/** A resolved playback target: either a static direct stream or a server transcode. */
data class PlaybackPlan(
    val itemId: String,
    val seriesId: String? = null,
    val title: String,
    val url: String,
    val isHls: Boolean,
    val transcode: Boolean,
    val mediaSourceId: String?,
    val playSessionId: String?,
    val startPositionMs: Long,
    val durationMs: Long,
    val videoLabel: String?,
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val initialAudioIndex: Int? = null,
    val defaultSubtitleIndex: Int? = null,
    val subtitleUrls: Map<Int, String> = emptyMap(),
    val chapters: List<ChapterMarker> = emptyList(),
    val container: String? = null,
    // long：统计面板要区分服务端返回的原始媒体源元数据与播放器当前解码格式，避免混淆转码前后参数。
    val sourceContainer: String? = null,
    val sourceSizeBytes: Long? = null,
    val sourceBitrate: Long? = null,
    val sourceVideo: MediaStream? = null,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    // long：标记服务器返回的独立音频流，退出后台时据此重新协商并恢复原视频播放。
    val audioOnly: Boolean = false,
    /** Server-provided intro marker in ms, when the library has one. */
    val introStartMs: Long? = null,
    val introEndMs: Long? = null,
    /** Server-provided credits marker in ms. */
    val creditsStartMs: Long? = null,
    val isOffline: Boolean = false,
)

@Serializable
data class ThemeMediaResult(
    @SerialName("ThemeVideosResult") val themeVideosRaw: AttachmentContainer? = null,
    @SerialName("ThemeSongsResult") val themeSongsRaw: AttachmentContainer? = null,
) {
    val themeVideos: List<MediaAttachment> get() = themeVideosRaw?.items.orEmpty()
    val themeSongs: List<MediaAttachment> get() = themeSongsRaw?.items.orEmpty()
}

@Serializable
data class AttachmentContainer(
    @SerialName("Items") val items: List<MediaAttachment> = emptyList(),
)

/** A chapter marker in playback-friendly units. */
data class ChapterMarker(val startMs: Long, val name: String, val imageUrl: String? = null)

class EmbyException(
    val code: Int,
    val body: String,
    val url: String,
) : Exception("HTTP $code @ $url")
