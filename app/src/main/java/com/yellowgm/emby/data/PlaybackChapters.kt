package com.yellowgm.emby.data

import com.yellowgm.emby.data.EmbyRepository.Companion.ticksToMs

internal fun List<ChapterInfo>.playableChapters(
    itemChapters: List<ChapterInfo>,
    imageUrl: (index: Int, tag: String) -> String,
): List<ChapterMarker> = mapIndexedNotNull { ordinal, chapter ->
    // long：片头和片尾标记可能与普通章节共享时间点，只将普通章节显示为可选条目。
    if (!chapter.isRegularChapter) return@mapIndexedNotNull null
    val imageChapter = if (chapter.imageTag.isNullOrBlank()) {
        itemChapters.withIndex().firstOrNull { (_, item) ->
            item.isRegularChapter && item.startPositionTicks == chapter.startPositionTicks && !item.imageTag.isNullOrBlank()
        }
    } else {
        IndexedValue(ordinal, chapter)
    }
    val image = imageChapter?.value?.imageTag?.let { tag ->
        // long：Emby 图像接口使用过滤前的章节序号，跳过标记后不能重新编号。
        imageUrl(imageChapter.value.chapterIndex ?: imageChapter.index, tag)
    }
    ChapterMarker(
        startMs = ticksToMs(chapter.startPositionTicks),
        name = chapter.name.orEmpty(),
        imageUrl = image,
    )
}

private val ChapterInfo.isRegularChapter: Boolean
    get() = markerType.isNullOrBlank() || markerType.equals("Chapter", ignoreCase = true)

internal fun List<ChapterInfo>.introBoundsMs(): Pair<Long, Long>? {
    // long：Emby 把片头时间放在章节标记中。起止缺任一项都不推断长度，避免自动跳过正文。
    val startTicks = firstOrNull { it.markerType.equals("IntroStart", true) }?.startPositionTicks ?: return null
    val endTicks = firstOrNull { it.markerType.equals("IntroEnd", true) }?.startPositionTicks ?: return null
    val start = ticksToMs(startTicks)
    val end = ticksToMs(endTicks)
    return (start to end).takeIf { startTicks >= 0 && end > start }
}
