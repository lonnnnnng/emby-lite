package com.yellowgm.emby.ui.detail

import com.yellowgm.emby.data.EmbyItem

internal data class DetailSeason(
    val id: String,
    val number: Int?,
    val name: String,
    val count: Int?,
    val episodeIds: Set<String> = emptySet(),
)

internal enum class EpisodeDisplayMode {
    STRIP,
    NUMBER_GRID,
    DETAIL_LIST,
}

// long：三个视图共享同一批分集和待播选择，循环切换避免在季标题行堆叠多个按钮。
internal fun nextEpisodeDisplayMode(current: EpisodeDisplayMode): EpisodeDisplayMode = when (current) {
    EpisodeDisplayMode.STRIP -> EpisodeDisplayMode.NUMBER_GRID
    EpisodeDisplayMode.NUMBER_GRID -> EpisodeDisplayMode.DETAIL_LIST
    EpisodeDisplayMode.DETAIL_LIST -> EpisodeDisplayMode.STRIP
}

internal data class LegacySeasonGroup(val id: String, val number: Int?, val episodes: List<EmbyItem>)

internal fun initialSeriesSeason(
    seasons: List<DetailSeason>,
    matchedSeason: DetailSeason?,
    targetCouldNotBeLocated: Boolean,
): DetailSeason? = matchedSeason ?: if (targetCouldNotBeLocated && seasons.size > 1) null else seasons.firstOrNull()

internal fun detailSeasons(items: List<EmbyItem>): List<DetailSeason> = items
    .filter { it.id.isNotBlank() }
    .distinctBy { it.id }
    .sortedBy { it.indexNumber?.takeIf { number -> number > 0 } ?: Int.MAX_VALUE }
    .map { DetailSeason(it.id, it.indexNumber, it.name, it.recursiveItemCount ?: it.childCount.takeIf { count -> count > 0 }) }

internal fun seasonForEpisode(seasons: List<DetailSeason>, episode: EmbyItem?): DetailSeason? {
    if (episode == null) return null
    // long：旧服务可能漏掉 SeasonId 或 ParentIndexNumber，先用父级季目录 ID 保留分集归属。
    return seasons.firstOrNull { it.id == episode.seasonId || it.id == episode.parentId || episode.id in it.episodeIds }
        ?: episode.parentIndexNumber?.let { number -> seasons.singleOrNull { it.number == number } }
}

internal fun groupLegacySeasons(episodes: List<EmbyItem>): List<LegacySeasonGroup> {
    val groups = linkedMapOf<String, MutableList<EmbyItem>>()
    episodes.forEach { episode ->
        val id = episode.seasonId?.takeIf(String::isNotBlank)
            ?: episode.parentId?.takeIf(String::isNotBlank)
            ?: episode.parentIndexNumber?.let { "legacy-season-number-$it" }
            ?: "legacy-season-unknown"
        groups.getOrPut(id) { mutableListOf() } += episode
    }
    val result = groups.map { (id, items) ->
        LegacySeasonGroup(
            id = id,
            number = items.firstNotNullOfOrNull(EmbyItem::parentIndexNumber),
            episodes = items.sortedBy { it.indexNumber ?: Int.MAX_VALUE },
        )
    }
    // long：缺少季号时保留服务器返回的季顺序，按集号全局排序会把不同季的同号集交错。
    return if (result.all { it.number != null }) result.sortedBy { it.number } else result
}

internal fun groupSeasons(episodes: List<EmbyItem>): Map<Int?, List<EmbyItem>> =
    episodes.groupBy { it.parentIndexNumber }
        .toSortedMap(compareBy<Int?> { it?.takeIf { season -> season > 0 } ?: Int.MAX_VALUE }
            .thenBy { it })
        .mapValues { (_, season) -> season.sortedBy { it.indexNumber ?: Int.MAX_VALUE } }

internal fun selectPlayTarget(items: List<EmbyItem>, preferredEpisodeId: String? = null): EmbyItem? {
    // long：先接着看有进度的集。未开播的剧优先从正片开始，避免第 0 季花絮排在首集前面。
    val playable = items.filter { it.isPlayable }
    val regular = playable.filterNot { it.parentIndexNumber == 0 }.ifEmpty { playable }
    // long：同一部剧可能有多条续播记录。只在当前季命中点选的分集，切季后按新季进度推荐。
    return playable.firstOrNull { it.id == preferredEpisodeId }
        ?: playable.firstOrNull { (it.userData?.playbackPositionTicks ?: 0) > 0 }
        ?: regular.firstOrNull { it.userData?.played != true }
        ?: regular.firstOrNull()
}
