package com.yellowgm.emby.data.offline

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadSpaceEstimateTest {
    @Test
    fun estimateCountsOnlyPositiveSizesAndKeepsUnknownItemsVisible() {
        assertEquals(
            DownloadSpaceEstimate(knownBytes = 300, unknownItems = 3),
            estimateDownloadSpace(listOf(100, null, 200, 0, -10)),
        )
    }

    @Test
    fun estimateAdditionSaturatesInsteadOfOverflowing() {
        assertEquals(
            DownloadSpaceEstimate(knownBytes = Long.MAX_VALUE, unknownItems = 1),
            DownloadSpaceEstimate(Long.MAX_VALUE - 3, 0) + DownloadSpaceEstimate(4, 1),
        )
    }

    @Test
    fun activeQueueEstimateReservesOnlyRemainingBytes() {
        val queued = download(id = "queued", status = DownloadStatus.QUEUED, expectedBytes = 800)
        val transferring = download(
            id = "transferring",
            status = DownloadStatus.DOWNLOADING,
            expectedBytes = 1_000,
            totalBytes = 900,
            receivedBytes = 300,
        )
        val unknown = download(id = "unknown", status = DownloadStatus.WAITING_WIFI)
        val paused = download(id = "paused", status = DownloadStatus.PAUSED, expectedBytes = 2_000)
        val completed = download(id = "completed", status = DownloadStatus.COMPLETE, expectedBytes = 2_000)

        assertEquals(
            DownloadSpaceEstimate(knownBytes = 1_400, unknownItems = 1),
            activeDownloadSpaceEstimate(listOf(queued, transferring, unknown, paused, completed)),
        )
    }

    private fun download(
        id: String,
        status: DownloadStatus,
        expectedBytes: Long? = null,
        totalBytes: Long? = null,
        receivedBytes: Long = 0,
    ) = OfflineDownload(
        id = id,
        accountId = "account",
        ownerLabel = "account",
        serverId = "server",
        itemId = "item-$id",
        sourceId = "source-$id",
        title = id,
        version = "1080p",
        container = "mkv",
        durationMs = 0,
        expectedBytes = expectedBytes,
        totalBytes = totalBytes,
        receivedBytes = receivedBytes,
        status = status,
    )
}
