package com.yellowgm.emby.data

import com.yellowgm.emby.data.offline.DownloadProblem
import com.yellowgm.emby.data.offline.offlineEligibility
import com.yellowgm.emby.data.offline.completedFileMatches
import com.yellowgm.emby.data.offline.requireStorage
import com.yellowgm.emby.data.offline.transferHeaders
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DownloadTransferTest {
    @Test
    fun acceptsFullDownloadAndMatchingRange() {
        val first = transferHeaders(200, 0, 1000, null, "\"original\"", null, 1000)
        val rest = transferHeaders(206, 256, 744, "bytes 256-999/1000", "\"original\"", first.validator, 1000)
        assertEquals(first, rest)
    }

    @Test
    fun rejectsFullResponseChangedValidatorAndUnexpectedByteRangesBeforeAppending() {
        val failures = listOf(
            assertThrows(DownloadProblem::class.java) {
                transferHeaders(200, 256, 1000, null, "\"new\"", "\"original\"", 1000)
            },
            assertThrows(DownloadProblem::class.java) {
                transferHeaders(206, 256, 744, "bytes 256-999/1000", "\"new\"", "\"original\"", 1000)
            },
            assertThrows(DownloadProblem::class.java) {
                transferHeaders(206, 256, 800, "bytes 200-999/1000", "\"original\"", "\"original\"", 1000)
            },
            assertThrows(DownloadProblem::class.java) {
                transferHeaders(206, 256, 743, "bytes 256-999/1000", "\"original\"", "\"original\"", 1000)
            },
        )
        assertTrue(failures.all { it.restartRequired })
    }

    @Test
    fun validatesLengthAndKeepsWeakValidatorsOutOfResumeRequests() {
        val complete = transferHeaders(200, 0, -1, null, "W/\"weak\"", null, 1000)
        assertEquals(1000L, complete.total)
        assertNull(complete.validator)
        assertTrue(assertThrows(DownloadProblem::class.java) {
            transferHeaders(200, 0, 900, null, null, null, 1000)
        }.restartRequired)
        assertThrows(DownloadProblem::class.java) {
            transferHeaders(200, 0, -1, null, null, null, null)
        }
    }

    @Test
    fun completedFileRecoveryRequiresAnExactKnownLength() {
        val directory = java.nio.file.Files.createTempDirectory("emby-download-complete").toFile()
        try {
            val file = File(directory, "completed.media").apply { writeBytes(ByteArray(16)) }

            assertTrue(completedFileMatches(file, 16))
            assertFalse(completedFileMatches(file, 15))
            assertFalse(completedFileMatches(file, null))
            assertFalse(completedFileMatches(File(directory, "missing.media"), 16))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun usesTheSelectedVersionAndSourceAccountAtTheConfiguredBasePath() {
        val api = EmbyApi(OkHttpClient(), Json)
        val owner = Session("https://emby.example/emby", "user", "测试", "source-token", "device")
        val request = api.originalDownloadRequest(owner, "movie", "secondary")
        assertEquals("/emby/Items/movie/Download", request.url.encodedPath)
        assertEquals("secondary", request.url.queryParameter("mediaSourceId"))
        assertEquals("source-token", request.header("X-Emby-Token"))
        assertEquals("identity", request.header("Accept-Encoding"))
    }

    @Test
    fun rejectsForbiddenRemoteAndInfiniteSourcesAndChecksDiskSpace() {
        val movie = EmbyItem(id = "movie", type = "Movie", canDownload = true)
        val source = MediaSource(id = "source", protocol = "File", container = "mkv")
        assertNull(movie.offlineEligibility(source))
        assertNotNull(movie.copy(canDownload = false).offlineEligibility(source))
        assertNotNull(movie.offlineEligibility(source.copy(isRemote = true)))
        assertNotNull(movie.offlineEligibility(source.copy(isInfiniteStream = true)))
        val disk = object : File("unused") {
            override fun getUsableSpace(): Long = 2L * 1024 * 1024
        }
        requireStorage(disk, 1024L * 1024)
        assertThrows(DownloadProblem::class.java) { requireStorage(disk, 1024L * 1024 + 1) }
    }
}
