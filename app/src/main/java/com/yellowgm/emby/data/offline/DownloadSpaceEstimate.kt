package com.yellowgm.emby.data.offline

internal data class DownloadSpaceEstimate(
    val knownBytes: Long = 0,
    val unknownItems: Int = 0,
) {
    operator fun plus(other: DownloadSpaceEstimate): DownloadSpaceEstimate = DownloadSpaceEstimate(
        knownBytes = saturatingAdd(knownBytes, other.knownBytes),
        unknownItems = unknownItems + other.unknownItems,
    )
}

// long：服务器可能缺少可靠文件长度，未知项单独计数，避免零字节让整批容量看起来足够。
internal fun estimateDownloadSpace(sizes: Iterable<Long?>): DownloadSpaceEstimate =
    sizes.fold(DownloadSpaceEstimate()) { estimate, size ->
        val known = size?.takeIf { it > 0 }
        if (known == null) estimate.copy(unknownItems = estimate.unknownItems + 1)
        else estimate.copy(knownBytes = saturatingAdd(estimate.knownBytes, known))
    }

internal fun activeDownloadSpaceEstimate(tasks: Iterable<OfflineDownload>): DownloadSpaceEstimate =
    estimateDownloadSpace(tasks.filter { task ->
        task.status in setOf(DownloadStatus.QUEUED, DownloadStatus.WAITING_WIFI, DownloadStatus.DOWNLOADING)
    }.map { task ->
        // long：传输中已写入的字节已反映在可用空间里，只预留当前任务仍可能落盘的部分。
        (task.totalBytes ?: task.expectedBytes)?.let { total -> (total - task.receivedBytes).coerceAtLeast(0) }
    })

// long：整季多个大文件汇总时防止 Long 溢出后错误放行空间不足的批次。
private fun saturatingAdd(left: Long, right: Long): Long =
    if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right
