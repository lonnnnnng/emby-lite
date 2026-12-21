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
    // long：默认展示播放选择摘要，用户能在启动播放前直接核对当前片源与轨道。
    val showCurrentVersionAndTracks: Boolean = true,
    val hideDetailGallery: Boolean = false,
    val imageQuality: ImageQuality = ImageQuality.HIGH,
    // long：媒体库与首页列表按登录账号落盘，开关仅控制请求返回前是否先展示缓存快照。
    val dataCacheEnabled: Boolean = true,
    /** 数据列表缓存保留天数，0 表示不按时间自动过期。 */
    val dataCacheTtlDays: Int = 7,
    /** long：图片磁盘与内存缓存按整库有效期清理，0 表示不自动清理。 */
    val imageCacheTtlDays: Int = 7,
    val searchHistoryEnabled: Boolean = false,
    val episodeDestination: EpisodeDestination = EpisodeDestination.SERIES,
    val episodeArtwork: EpisodeArtwork = EpisodeArtwork.EPISODE,
    val showSearchQuality: Boolean = false,
) {
    val posterSizeMultiplier: Float get() = posterScale.coerceIn(0.7f, 1.5f)
}

internal val mediaCacheTtlOptions = listOf(1 to "1 天", 7 to "7 天", 30 to "30 天", 0 to "永不过期")

internal fun mediaCacheEntryExpired(storedAtMs: Long, nowMs: Long, ttlDays: Int): Boolean {
    if (ttlDays <= 0 || storedAtMs <= 0 || nowMs < storedAtMs) return false
    return nowMs - storedAtMs >= ttlDays.toLong() * 24L * 60L * 60L * 1000L
}

@Serializable
data class LibraryViewPreference(
    val sortBy: String?,
    val sortOrder: String,
    val filter: String?,
    val folders: Boolean = false,
    val favoriteOnly: Boolean = false,
    val facets: LibraryFacets = LibraryFacets(),
)

enum class LibraryFacet(val title: String, internal val path: String) {
    GENRE("类型", "/Genres"), YEAR("年份", "/Years"), RATING("官方分级", "/OfficialRatings"),
    STUDIO("工作室", "/Studios"), TAG("标签", "/Tags"),
}

@Serializable
data class LibraryFacets(
    val genreIds: Set<String> = emptySet(),
    val years: Set<String> = emptySet(),
    val ratings: Set<String> = emptySet(),
    val studioIds: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
) {
    val count: Int get() = genreIds.size + years.size + ratings.size + studioIds.size + tags.size

    operator fun get(facet: LibraryFacet): Set<String> = when (facet) {
        LibraryFacet.GENRE -> genreIds
        LibraryFacet.YEAR -> years
        LibraryFacet.RATING -> ratings
        LibraryFacet.STUDIO -> studioIds
        LibraryFacet.TAG -> tags
    }

    fun with(facet: LibraryFacet, values: Set<String>): LibraryFacets = when (facet) {
        LibraryFacet.GENRE -> copy(genreIds = values)
        LibraryFacet.YEAR -> copy(years = values)
        LibraryFacet.RATING -> copy(ratings = values)
        LibraryFacet.STUDIO -> copy(studioIds = values)
        LibraryFacet.TAG -> copy(tags = values)
    }

    // long：Emby 的年份参数按逗号解析，分级按竖线解析。排序后同一组条件生成稳定的请求。
    internal fun queryParameters(): List<Pair<String, String?>> = listOf(
        "GenreIds" to genreIds.encodedValues(","),
        "Years" to years.encodedValues(","),
        "OfficialRatings" to ratings.encodedValues("|"),
        "StudioIds" to studioIds.encodedValues("|"),
        "Tags" to tags.encodedValues("|"),
    )

    private fun Set<String>.encodedValues(separator: String): String? =
        sorted().joinToString(separator).takeIf { it.isNotEmpty() }
}
