package com.yellowgm.emby.data.offline

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.MediaStream
import kotlinx.serialization.Serializable
import java.io.IOException

@Serializable
internal enum class DownloadStatus { QUEUED, WAITING_WIFI, DOWNLOADING, PAUSED, FAILED, COMPLETE }

@Serializable
internal data class OfflineDownload(
    val id: String,
    val accountId: String,
    val ownerLabel: String,
    val serverId: String?,
    val itemId: String,
    val sourceId: String,
    val title: String,
    val version: String,
    val container: String?,
    val durationMs: Long,
    val sourceBitrate: Long? = null,
    val streams: List<MediaStream> = emptyList(),
    val expectedBytes: Long? = null,
    val totalBytes: Long? = null,
    val receivedBytes: Long = 0,
    val validator: String? = null,
    val positionMs: Long = 0,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val message: String? = null,
    val restartRequired: Boolean = false,
)

@Serializable
internal data class OfflineIndex(
    val downloads: List<OfflineDownload> = emptyList(),
    val wifiOnly: Boolean = false,
)

internal fun MediaSource.isOfflineFile(): Boolean =
    !id.isNullOrBlank() && protocol.equals("File", ignoreCase = true) && !isRemote && !isInfiniteStream &&
        container?.lowercase() !in setOf("strm", "m3u8", "hls")

internal fun EmbyItem.offlineEligibility(source: MediaSource?): String? = when {
    canDownload == false -> "Emby 未允许下载此内容"
    source == null || !source.isOfflineFile() -> "当前版本没有可下载的原始文件"
    else -> null
}

internal class DownloadProblem(message: String, val restartRequired: Boolean = false) : IOException(message)
