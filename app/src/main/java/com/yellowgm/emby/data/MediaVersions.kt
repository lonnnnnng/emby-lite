package com.yellowgm.emby.data

import java.util.Locale

internal val MediaSource.video: MediaStream?
    get() = mediaStreams.firstOrNull { it.type.equals("Video", true) }

internal fun mediaResolutionLabel(width: Int?, height: Int?): String? {
    val validHeight = height?.takeIf { it > 0 }
    val validWidth = width?.takeIf { it > 0 }
    // long：旧 Emby 服务器常只返回视频高度，保留这些标准档位；只有宽度时无法安全区分长短边。
    if (validWidth == null) return validHeight?.let { reportedHeight ->
        when {
            reportedHeight >= 4320 -> "8K"
            reportedHeight >= 2160 -> "4K"
            reportedHeight >= 1440 -> "2K"
            reportedHeight >= 1080 -> "1080p"
            reportedHeight >= 720 -> "720p"
            reportedHeight >= 480 -> "480p"
            else -> "${reportedHeight}p"
        }
    }
    if (validHeight == null) return null
    val shortEdge = minOf(validWidth, validHeight)
    val longEdge = maxOf(validWidth, validHeight)

    // long：列表标签和详情规格共用标准分辨率档位，避免宽屏压制片被误报成非标准高度。
    return when {
        longEdge >= 7680 || shortEdge >= 4320 -> "8K"
        longEdge >= 3840 || shortEdge >= 2160 -> "4K"
        longEdge >= 2880 -> "3K"
        longEdge >= 2000 || shortEdge >= 1440 -> "2K"
        longEdge >= 1800 || shortEdge >= 1080 -> "1080p"
        longEdge >= 960 || shortEdge >= 720 -> "720p"
        longEdge >= 720 -> "480p"
        else -> "${shortEdge}p"
    }
}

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
    val resolution = mediaResolutionLabel(video.width, video.height)
    val bitrate = (video.bitrate?.takeIf { it > 0 } ?: source?.bitrate?.takeIf { it > 0 })?.let {
        if (it >= 1_000_000) String.format(Locale.ROOT, "%.1f Mbps", it / 1_000_000.0) else "${it / 1_000} kbps"
    }
    return listOfNotNull(hdr, resolution, bitrate).joinToString(" · ").ifBlank { null }
}
