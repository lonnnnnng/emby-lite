package com.yellowgm.emby.data

import java.util.Locale

internal val MediaSource.video: MediaStream?
    get() = mediaStreams.firstOrNull { it.type.equals("Video", true) }

internal fun List<MediaSource>.preferredVersion(preference: VersionPreference): MediaSource? {
    // long：缺少尺寸的版本保留服务器顺序，避免优先低分辨率时误选到未知规格的流。
    val known = filter { (it.video?.height ?: 0) > 0 }
    val byQuality = compareBy<MediaSource> { it.video?.height }.thenBy { it.bitrate ?: 0L }
    return when (preference) {
        VersionPreference.SERVER -> firstOrNull()
        VersionPreference.HIGHEST -> known.maxWithOrNull(byQuality) ?: firstOrNull()
        VersionPreference.LOWEST -> known.minWithOrNull(byQuality) ?: firstOrNull()
    }
}

internal fun MediaSource.versionLabel(index: Int): String =
    name?.takeIf(String::isNotBlank)
        ?: listOfNotNull(video?.height?.takeIf { it > 0 }?.let { "${it}p" }, container?.uppercase(Locale.ROOT))
            .joinToString(" · ").ifBlank { "版本 ${index + 1}" }

internal fun EmbyItem.searchQualityLabel(): String? {
    // long：同一张搜索卡只展示服务器首选版本的属性，避免把不同版本的 HDR 和码率混在一起。
    val source = mediaSources.firstOrNull()
    val video = (if (source != null) source.video else mediaStreams.firstOrNull { it.type == "Video" }) ?: return null
    val range = listOfNotNull(video.videoRange, video.videoRangeType, video.extendedVideoType)
        .joinToString(" ").lowercase(Locale.ROOT)
    val codecTag = video.codecTag?.lowercase(Locale.ROOT)
    val dolby = "doviinvalid" !in range &&
        ("dolby" in range || "dovi" in range || codecTag in setOf("dvhe", "dvh1", "dva1", "dvav") ||
            range.split(' ', '_', '/', '+').any { it == "dv" })
    val hdr = when {
        dolby -> "杜比视界"
        "hdr" in range || "hlg" in range || video.colorTransfer in setOf("smpte2084", "arib-std-b67") -> "HDR"
        else -> null
    }
    val resolution = when {
        (video.width ?: 0) >= 7680 || (video.height ?: 0) >= 4320 -> "8K"
        (video.width ?: 0) >= 3840 || (video.height ?: 0) >= 2160 -> "4K"
        else -> video.height?.takeIf { it > 0 }?.let { "${it}p" }
    }
    val bitrate = (video.bitrate?.takeIf { it > 0 } ?: source?.bitrate?.takeIf { it > 0 })?.let {
        if (it >= 1_000_000) String.format(Locale.ROOT, "%.1f Mbps", it / 1_000_000.0) else "${it / 1_000} kbps"
    }
    return listOfNotNull(hdr, resolution, bitrate).joinToString(" · ").ifBlank { null }
}

internal fun List<ChapterInfo>.introBoundsMs(): Pair<Long, Long>? {
    // long：Emby 把片头时间放在章节标记中。起止缺任一项都不推断长度，避免自动跳过正文。
    val startTicks = firstOrNull { it.markerType.equals("IntroStart", true) }?.startPositionTicks ?: return null
    val endTicks = firstOrNull { it.markerType.equals("IntroEnd", true) }?.startPositionTicks ?: return null
    val start = startTicks / 10_000L
    val end = endTicks / 10_000L
    return (start to end).takeIf { startTicks >= 0 && end > start }
}
