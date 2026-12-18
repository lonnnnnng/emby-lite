package com.yellowgm.emby.data

import kotlinx.serialization.Serializable

enum class StartupPage(val title: String) {
    HOME("首页"), AGGREGATE("聚合视界"), SERVERS("服务器列表"),
}

enum class HomeCarouselSource(val title: String) {
    RANDOM_UNWATCHED("随机未看"),
    LATEST("最新入库"),
    TOP_RATED_UNWATCHED("高分未看"),
    RECENT_SERIES("剧集最近更新"),
}

enum class ImageQuality(val title: String, val serverValue: Int) {
    LOW("低", 65), MEDIUM("中", 80), HIGH("高", 90),
}

enum class EpisodeDestination(val title: String) {
    SERIES("整剧详情"), EPISODE("单集详情"),
}

enum class EpisodeArtwork(val title: String) {
    SERIES("整剧"), SEASON("当前季"), EPISODE("当前集"),
}

enum class VersionPreference(val title: String) {
    SERVER("服务器默认"), HIGHEST("优先高分辨率"), LOWEST("优先低分辨率"),
}

enum class ChapterVisibility(val title: String) {
    ALWAYS("总是显示"), WITH_IMAGES("仅有缩略图时显示"), HIDDEN("隐藏"),
}

@Serializable
data class MediaPreferences(
    val startupPage: StartupPage = StartupPage.HOME,
    val rememberLibraryView: Boolean = false,
    val showHomeArtwork: Boolean = true,
    val homeCarouselSource: HomeCarouselSource = HomeCarouselSource.RANDOM_UNWATCHED,
    val homeLandscapeArtInPortrait: Boolean = false,
    val showPosterRating: Boolean = false,
    val hideUnplayedCount: Boolean = false,
    val posterScale: Float = 1f,
    val preferTitleLogo: Boolean = false,
    val detailUsePoster: Boolean = false,
    val hideDetailGallery: Boolean = false,
    val imageQuality: ImageQuality = ImageQuality.HIGH,
    val searchHistoryEnabled: Boolean = false,
    val episodeDestination: EpisodeDestination = EpisodeDestination.SERIES,
    val episodeArtwork: EpisodeArtwork = EpisodeArtwork.EPISODE,
    val showSearchQuality: Boolean = false,
) {
    val posterSizeMultiplier: Float get() = posterScale.coerceIn(0.7f, 1.5f)
}

@Serializable
data class LibraryViewPreference(
    val sortBy: String?,
    val sortOrder: String,
    val filter: String?,
    val folders: Boolean = false,
)
