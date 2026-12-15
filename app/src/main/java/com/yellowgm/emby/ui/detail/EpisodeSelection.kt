package com.yellowgm.emby.ui.detail

import com.yellowgm.emby.data.EmbyItem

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
