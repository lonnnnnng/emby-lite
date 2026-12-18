package com.yellowgm.emby.ui.detail

import com.yellowgm.emby.data.EmbyItem

internal data class DetailSeason(val id: String, val number: Int?, val name: String, val count: Int?)

internal fun detailSeasons(items: List<EmbyItem>): List<DetailSeason> = items
    .filter { it.id.isNotBlank() }
    .distinctBy { it.id }
    .sortedBy { it.indexNumber?.takeIf { number -> number > 0 } ?: Int.MAX_VALUE }
    .map { DetailSeason(it.id, it.indexNumber, it.name, it.recursiveItemCount ?: it.childCount.takeIf { count -> count > 0 }) }

internal fun seasonForEpisode(seasons: List<DetailSeason>, episode: EmbyItem?): DetailSeason? {
    if (episode == null) return null
    // long：有重复季号或无季号的目录时，服务端季 ID 才能定位到准确的续播集。
    return seasons.firstOrNull { it.id == episode.seasonId }
        ?: episode.parentIndexNumber?.let { number -> seasons.singleOrNull { it.number == number } }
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
