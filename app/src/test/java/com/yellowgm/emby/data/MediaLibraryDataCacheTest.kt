package com.yellowgm.emby.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaLibraryDataCacheTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private fun key(startIndex: Int = 0, tokenFingerprint: String = "user-token") = ItemsCacheKey(
        serverUrl = "http://emby.local:8096",
        userId = "user-1",
        tokenFingerprint = tokenFingerprint,
        parentId = "library-1",
        includeItemTypes = "Movie",
        startIndex = startIndex,
        limit = 100,
        sortBy = "SortName",
        sortOrder = "Ascending",
        recursive = true,
        filters = null,
    )

    @Test
    fun persistedListsAreServedFreshUntilTheirSelectedExpiry() = runBlocking {
        val cache = MediaLibraryDataCache(temporaryFolder.newFolder("data-cache"), json)
        val result = QueryResult(items = listOf(EmbyItem(id = "movie-1", name = "电影")), totalRecordCount = 1)
        val savedAt = 1_000_000L
        cache.write(key(), result, nowMs = savedAt)

        val fresh = cache.read(key(), ttlDays = 7, allowExpired = true, nowMs = savedAt + 6L * DAY_MS)
        val stale = cache.read(key(), ttlDays = 7, allowExpired = true, nowMs = savedAt + 7L * DAY_MS)

        assertEquals(result, fresh?.result)
        assertTrue(fresh?.fresh == true)
        assertEquals(result, stale?.result)
        assertFalse(stale?.fresh == true)
        assertTrue(cache.sizeBytes() > 0L)
    }

    @Test
    fun disabledExpiryKeepsStoredListsAndAccountsRemainIsolated() = runBlocking {
        val cache = MediaLibraryDataCache(temporaryFolder.newFolder("data-cache"), json)
        val result = QueryResult(items = listOf(EmbyItem(id = "movie-1")))
        cache.write(key(), result, nowMs = 10L)

        assertTrue(cache.read(key(), ttlDays = 0, allowExpired = false, nowMs = 90L * DAY_MS)?.fresh == true)
        assertNull(cache.read(key(tokenFingerprint = "another-token"), ttlDays = 30, allowExpired = true, nowMs = 20L))
    }

    @Test
    fun refreshingFirstPageRemovesPersistedLaterPagesAndClearReportsZeroBytes() = runBlocking {
        val root = temporaryFolder.newFolder("data-cache")
        val cache = MediaLibraryDataCache(root, json)
        val result = QueryResult(items = listOf(EmbyItem(id = "movie-1")))
        cache.write(key(), result)
        cache.write(key(startIndex = 100), result)

        cache.invalidateLaterPages(key())
        assertNull(cache.read(key(startIndex = 100), ttlDays = 7, allowExpired = true))
        assertTrue(cache.sizeBytes() > 0L)

        cache.clear()
        assertEquals(0L, cache.sizeBytes())
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun responseCompletedBeforeInvalidationMarkerPersistenceRemainsReusable() = runBlocking {
        val root = temporaryFolder.newFolder("cache-invalidation-race")
        val cache = MediaLibraryDataCache(root, json)
        val result = QueryResult(items = listOf(EmbyItem(id = "fresh-after-toggle")))

        // long：逻辑失效先同步对新响应可见，磁盘标记随后落盘也不能让同毫秒的新快照变旧。
        cache.noteInvalidated(1_000L)
        cache.write(key(), result, nowMs = 1_000L)
        cache.markInvalidated(1_000L)

        val restarted = MediaLibraryDataCache(root, json)
        assertEquals(result, restarted.read(key(), ttlDays = 7, allowExpired = false, nowMs = 1_001L)?.result)
    }

    @Test
    fun homeSnapshotsSurviveProcessRestartAndUseSeparateKeys() = runBlocking {
        val root = temporaryFolder.newFolder("home-cache")
        val cache = MediaLibraryDataCache(root, json)
        val session = Session(
            serverUrl = "http://emby.local:8096",
            userId = "user-1",
            userName = "emby",
            token = "user-token",
            deviceId = "device-1",
        )
        val viewsKey = homeDataCacheKey(session, "views", limit = 0)
        val resumeKey = homeDataCacheKey(session, "resume", limit = 50)
        val result = QueryResult(items = listOf(EmbyItem(id = "library-1", name = "电影")), totalRecordCount = 1)
        cache.write(viewsKey, result, nowMs = 1_000L)

        // long：重新构造缓存对象模拟冷启动，首页各区块必须能从持久化文件恢复且互不串用。
        val restartedCache = MediaLibraryDataCache(root, json)
        assertEquals(result, restartedCache.read(viewsKey, ttlDays = 7, allowExpired = false, nowMs = 2_000L)?.result)
        assertNull(restartedCache.read(resumeKey, ttlDays = 7, allowExpired = false, nowMs = 2_000L))
    }

    @Test
    fun homeSnapshotSurvivesTokenRotation() = runBlocking {
        val root = temporaryFolder.newFolder("rotated-home-cache")
        val cache = MediaLibraryDataCache(root, json)
        val session = Session(
            serverUrl = "http://emby.local:8096",
            userId = "user-1",
            userName = "emby",
            token = "new-token",
            deviceId = "device-1",
        )
        val oldTokenKey = homeDataCacheKey(session, "views", limit = 0).copy(tokenFingerprint = "old-token")
        val result = QueryResult(items = listOf(EmbyItem(id = "library-1")), totalRecordCount = 1)
        cache.write(oldTokenKey, result, nowMs = 1_000L)

        // long：首页缓存属于服务器账号，后台续期令牌后仍应恢复旧响应。
        assertEquals(result, cache.readHome(homeDataCacheKey(session, "views", 0), 7, false, 2_000L)?.result)
    }

    @Test
    fun independentSnapshotsCanBeReadConcurrently() = runBlocking {
        val cache = MediaLibraryDataCache(temporaryFolder.newFolder("parallel-cache"), json)
        val firstKey = key(tokenFingerprint = "first-token")
        val secondKey = key(tokenFingerprint = "second-token")
        val firstResult = QueryResult(items = listOf(EmbyItem(id = "movie-1")))
        val secondResult = QueryResult(items = listOf(EmbyItem(id = "movie-2")))
        cache.write(firstKey, firstResult)
        cache.write(secondKey, secondResult)

        val results = coroutineScope {
            val firstRead = async { cache.read(firstKey, ttlDays = 7, allowExpired = false) }
            val secondRead = async { cache.read(secondKey, ttlDays = 7, allowExpired = false) }
            firstRead.await()?.result to secondRead.await()?.result
        }

        assertEquals(firstResult to secondResult, results)
    }

    @Test
    fun expiredSnapshotIsRemovedAfterParallelReadCompletes() = runBlocking {
        val root = temporaryFolder.newFolder("expired-cache")
        val cache = MediaLibraryDataCache(root, json)
        cache.write(key(), QueryResult(items = listOf(EmbyItem(id = "movie-1"))), nowMs = 1_000L)

        assertNull(cache.read(key(), ttlDays = 1, allowExpired = false, nowMs = 2L * DAY_MS))
        assertEquals(0L, cache.sizeBytes())
    }

    private companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L
    }
}
