package com.yellowgm.emby.ui.detail

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.ExternalUrlInfo
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.MediaStream
import java.net.URI
import java.util.Locale

internal data class DetailExternalLink(val name: String, val url: String)

internal data class DetailMediaField(val label: String, val value: String?)

internal fun buildExternalLinks(
    externalUrls: List<ExternalUrlInfo>,
    providerIds: Map<String, String>,
    itemType: String?,
): List<DetailExternalLink> {
    val result = linkedMapOf<String, DetailExternalLink>()
    fun add(name: String, url: String?) {
        val safeUrl = url?.trim()?.takeIf(::isWebUrl) ?: return
        val cleanName = name.trim().takeIf(String::isNotEmpty) ?: return
        result.putIfAbsent(cleanName.lowercase(Locale.ROOT), DetailExternalLink(cleanName, safeUrl))
    }

    externalUrls.forEach { add(it.name.orEmpty(), it.url) }
    val normalizedIds = providerIds.entries.associate { it.key.lowercase(Locale.ROOT) to it.value }
    // long：只为 Emby 已给出的外部媒体 ID 生成可验证的公开详情链接，不拼接空 ID 或任意协议。
    normalizedIds["imdb"]?.let { add("IMDb", "https://www.imdb.com/title/$it/") }
    val isSeries = itemType == "Series"
    normalizedIds["tmdb"]?.let {
        add("TheMovieDb", "https://www.themoviedb.org/${if (isSeries) "tv" else "movie"}/$it")
    }
    normalizedIds["tvdb"]?.let {
        add("TheTVDB", "https://thetvdb.com/${if (isSeries) "series" else "movies"}/$it")
    }
    normalizedIds["trakt"]?.let {
        add("Trakt", "https://trakt.tv/${if (isSeries) "shows" else "movies"}/$it")
    }
    return result.values.toList()
}

private fun isWebUrl(value: String): Boolean = runCatching {
    val uri = URI(value)
    (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) &&
        !uri.host.isNullOrBlank() &&
        uri.userInfo == null
}.getOrDefault(false)

internal fun mediaResolutionLabel(width: Int?, height: Int?): String? {
    val validWidth = width?.takeIf { it > 0 } ?: return null
    val validHeight = height?.takeIf { it > 0 } ?: return null
    val shortEdge = minOf(validWidth, validHeight)
    val longEdge = maxOf(validWidth, validHeight)

    // long：按常见片源的长边归入标准档位，兼容 960×538 与 720×404 这类压制尺寸。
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

internal fun mediaStreamFields(stream: MediaStream?, source: MediaSource): List<DetailMediaField> = buildList {
    if (stream == null) {
        add(DetailMediaField("轨道", "服务器未返回"))
    } else {
        add(DetailMediaField("类型", stream.type))
        add(DetailMediaField("索引", stream.index.takeIf { it >= 0 }?.toString()))
        add(DetailMediaField("显示标题", stream.displayTitle ?: stream.title))
        add(DetailMediaField("语言", stream.language))
        add(DetailMediaField("编码器", stream.codec))
        add(DetailMediaField("码率", stream.bitrate?.takeIf { it > 0 }?.let(::mediaBitrateLabel)))
        val resolution = mediaResolutionLabel(stream.width, stream.height)?.let { label ->
            "$label · ${stream.width} × ${stream.height}"
        }
        add(DetailMediaField("分辨率", resolution))
        add(DetailMediaField("宽高比", stream.aspectRatio))
        add(DetailMediaField("帧率", stream.averageFrameRate?.takeIf { it > 0 }?.let { "%.2f fps".format(Locale.US, it) }))
        add(DetailMediaField("采样率", stream.sampleRate?.takeIf { it > 0 }?.let { "$it Hz" }))
        add(DetailMediaField("位深", stream.bitDepth?.takeIf { it > 0 }?.let { "$it bit" }))
        add(DetailMediaField("声道", stream.channels?.takeIf { it > 0 }?.toString()))
        add(DetailMediaField("声道布局", stream.channelLayout))
        add(DetailMediaField("色彩空间", stream.colorSpace))
        add(DetailMediaField("色彩原色", stream.colorPrimaries))
        add(DetailMediaField("色彩传递", stream.colorTransfer))
        add(DetailMediaField("像素格式", stream.pixelFormat))
        add(DetailMediaField("Profile", stream.profile))
        add(DetailMediaField("Level", stream.level?.takeIf { it > 0 }?.toString()))
        add(DetailMediaField("隔行扫描", if (stream.isInterlaced) "是" else "否"))
        add(DetailMediaField("默认轨道", if (stream.isDefault) "是" else "否"))
        add(DetailMediaField("外置轨道", if (stream.isExternal) "是" else "否"))
    }
    add(DetailMediaField("容器", source.container?.uppercase(Locale.ROOT)))
    add(DetailMediaField("文件大小", source.size?.takeIf { it > 0 }?.let(::mediaFileSizeLabel)))
    add(DetailMediaField("片源码率", source.bitrate?.takeIf { it > 0 }?.let(::mediaBitrateLabel)))
    add(DetailMediaField("片源时长", source.runTimeTicks?.takeIf { it > 0 }?.let { playbackPositionLabel(it) }))
}.filter { !it.value.isNullOrBlank() }
