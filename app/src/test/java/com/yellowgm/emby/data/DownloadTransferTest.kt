package com.yellowgm.emby.data

import com.yellowgm.emby.data.offline.DownloadProblem
import com.yellowgm.emby.data.offline.DownloadStatus
import com.yellowgm.emby.data.offline.OfflineDownload
import com.yellowgm.emby.data.offline.offlineEligibility
import com.yellowgm.emby.data.offline.completedFileMatches
import com.yellowgm.emby.data.offline.requireStorage
import com.yellowgm.emby.data.offline.transferHeaders
import com.yellowgm.emby.data.offline.downloadFile
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
    fun acceptsSegmentedResumeAndContinuesFromTheReceivedRange() {
        // long：部分代理会把开放 Range 拆段返回，后续继续请求应接上实际收到的最后字节。
        val server = MockWebServer()
        val firstSegment = ByteArray(256) { (it % 127).toByte() }
        val finalSegment = ByteArray(488) { ((it + 256) % 127).toByte() }
        server.enqueue(MockResponse().setResponseCode(206)
            .setHeader("Content-Range", "bytes 256-511/1000")
            .setHeader("ETag", "\"source-v1\"")
            .setBody(okio.Buffer().write(firstSegment)))
        server.enqueue(MockResponse().setResponseCode(206)
            .setHeader("Content-Range", "bytes 512-999/1000")
            .setHeader("ETag", "\"source-v1\"")
            .setBody(okio.Buffer().write(finalSegment)))
        server.start()
        val directory = java.nio.file.Files.createTempDirectory("emby-download-segments").toFile()
        val partial = File(directory, "partial.media").apply { writeBytes(ByteArray(256) { 7 }) }
        val completed = File(directory, "completed.media")
        val task = downloadTask(validator = "\"source-v1\"", totalBytes = 1_000)
        val request = Request.Builder().url(server.url("/media")).build()

        try {
            val firstFailure = runBlocking {
                try {
                    downloadFile(OkHttpClient(), request, partial, completed, task, {}, {}, elapsedRealtime = { 1_000L })
                    null
                } catch (problem: DownloadProblem) {
                    problem
                }
            }
            assertNotNull(firstFailure)
            assertFalse(firstFailure!!.restartRequired)
            assertEquals(512L, partial.length())

            runBlocking {
                downloadFile(OkHttpClient(), request, partial, completed, task, {}, {}, elapsedRealtime = { 2_000L })
            }
            val firstRequest = server.takeRequest()
            val secondRequest = server.takeRequest()

            assertEquals("bytes=256-", firstRequest.getHeader("Range"))
            assertEquals("bytes=512-", secondRequest.getHeader("Range"))
            assertEquals("\"source-v1\"", secondRequest.getHeader("If-Range"))
            assertEquals(1_000L, completed.length())
            assertFalse(partial.exists())
        } finally {
            server.shutdown()
            directory.deleteRecursively()
        }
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

    @Test
    fun proxyIgnoringRangeRequiresRestartAndDoesNotAppendTheFullResponse() {
        val server = MockWebServer()
        val fullBody = ByteArray(1_000) { (it % 127).toByte() }
        server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(fullBody)))
        server.start()
        val directory = java.nio.file.Files.createTempDirectory("emby-download-range").toFile()
        val partial = File(directory, "partial.media").apply { writeBytes(ByteArray(256) { 7 }) }
        val completed = File(directory, "completed.media")
        val task = downloadTask(validator = "\"source-v1\"", totalBytes = 1_000)

        try {
            val failure = runBlocking {
                try {
                    downloadFile(
                        client = OkHttpClient(),
                        request = Request.Builder().url(server.url("/media")).build(),
                        file = partial,
                        completedFile = completed,
                        task = task,
                        onHeaders = {},
                        onProgress = {},
                    )
                    null
                } catch (problem: DownloadProblem) {
                    problem
                }
            }
            val request = server.takeRequest()

            assertNotNull(failure)
            assertTrue(failure!!.restartRequired)
            assertEquals("bytes=256-", request.getHeader("Range"))
            assertEquals("\"source-v1\"", request.getHeader("If-Range"))
            assertArrayEquals(ByteArray(256) { 7 }, partial.readBytes())
            assertFalse(completed.exists())
        } finally {
            server.shutdown()
            directory.deleteRecursively()
        }
    }

    @Test
    fun unauthorizedDownloadResponseSurfacesPermissionGuidance() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(403).setBody("forbidden"))
        server.start()
        val directory = java.nio.file.Files.createTempDirectory("emby-download-permission").toFile()
        val partial = File(directory, "partial.media")

        try {
            val failure = runBlocking {
                try {
                    downloadFile(
                        client = OkHttpClient(),
                        request = Request.Builder().url(server.url("/media")).build(),
                        file = partial,
                        completedFile = File(directory, "completed.media"),
                        task = downloadTask(),
                        onHeaders = {},
                        onProgress = {},
                    )
                    null
                } catch (problem: DownloadProblem) {
                    problem
                }
            }

            assertEquals("下载被拒绝，请检查 Emby 账号和下载权限", failure?.message)
        } finally {
            server.shutdown()
            directory.deleteRecursively()
        }
    }

    private fun downloadTask(validator: String? = null, totalBytes: Long? = null) = OfflineDownload(
        id = "download-1",
        accountId = "account-1",
        ownerLabel = "test",
        serverId = "server-1",
        itemId = "item-1",
        sourceId = "source-1",
        title = "test item",
        version = "1080p",
        container = "mkv",
        durationMs = 0,
        validator = validator,
        totalBytes = totalBytes,
        status = DownloadStatus.DOWNLOADING,
    )
}
