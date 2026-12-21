package com.yellowgm.emby.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

private const val MEDIA_DATA_CACHE_LIMIT_BYTES = 128L * 1024L * 1024L

@Serializable
internal data class CachedMediaQuery(
    val key: ItemsCacheKey,
    val savedAtMs: Long,
    val result: QueryResult,
)

internal data class MediaDataCacheHit(
    val result: QueryResult,
    val savedAtMs: Long,
    val fresh: Boolean,
)

/** long：媒体库响应以带账号与筛选条件的查询键分文件保存，避免重启后重复拉取并串用其他账号数据。 */
class MediaLibraryDataCache internal constructor(
    private val directory: File,
    private val json: Json,
) {
    private val mutex = Mutex()
    private val invalidatedBeforeFile = File(directory, "invalidated-before-ms")

    internal suspend fun read(
        key: ItemsCacheKey,
        ttlDays: Int,
        allowExpired: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): MediaDataCacheHit? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val file = fileFor(key)
                if (!file.isFile) return@withLock null
                val cached = runCatching { json.decodeFromString<CachedMediaQuery>(file.readText()) }.getOrNull()
                if (cached == null || cached.key != key) {
                    file.delete()
                    return@withLock null
                }
                file.setLastModified(nowMs)
                if (cached.savedAtMs < invalidatedBeforeMs()) return@withLock null
                val fresh = !mediaCacheEntryExpired(cached.savedAtMs, nowMs, ttlDays)
                if (!fresh && !allowExpired) {
                    file.delete()
                    return@withLock null
                }
                MediaDataCacheHit(cached.result, cached.savedAtMs, fresh)
            }
        }

    internal suspend fun write(
        key: ItemsCacheKey,
        result: QueryResult,
        nowMs: Long = System.currentTimeMillis(),
        shouldWrite: () -> Boolean = { true },
    ) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (!shouldWrite()) return@withLock
                if (!directory.exists() && !directory.mkdirs()) return@withLock
                val destination = fileFor(key)
                val temporary = File(directory, "${destination.name}.tmp")
                val encoded = json.encodeToString(CachedMediaQuery(key, nowMs, result))
                runCatching {
                    temporary.writeText(encoded)
                    try {
                        Files.move(
                            temporary.toPath(), destination.toPath(),
                            StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE,
                        )
                    } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                        Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                    trimToLimit()
                }.onFailure { temporary.delete() }
            }
        }

    internal suspend fun invalidateLaterPages(firstPage: ItemsCacheKey) = withContext(Dispatchers.IO) {
        mutex.withLock {
            directory.listFiles { file -> file.extension == "json" }.orEmpty().forEach { file ->
                val cached = runCatching { json.decodeFromString<CachedMediaQuery>(file.readText()) }.getOrNull()
                if (cached != null && isLaterPageOfItemsQuery(cached.key, firstPage)) file.delete()
            }
        }
    }

    internal suspend fun touch(key: ItemsCacheKey, nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        mutex.withLock { fileFor(key).takeIf(File::isFile)?.setLastModified(nowMs) }
    }

    internal suspend fun removeExpired(ttlDays: Int, nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        mutex.withLock {
            directory.listFiles { file -> file.extension == "json" }.orEmpty().forEach { file ->
                val cached = runCatching { json.decodeFromString<CachedMediaQuery>(file.readText()) }.getOrNull()
                if (cached == null || mediaCacheEntryExpired(cached.savedAtMs, nowMs, ttlDays)) file.delete()
            }
        }
    }

    internal suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            directory.listFiles().orEmpty().forEach(File::delete)
            invalidatedBeforeFile.delete()
        }
    }

    internal suspend fun markInvalidated(nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (directory.exists() || directory.mkdirs()) invalidatedBeforeFile.writeText(nowMs.toString())
        }
    }

    internal suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) {
        mutex.withLock { directory.listFiles { file -> file.extension == "json" }.orEmpty().sumOf(File::length) }
    }

    private fun fileFor(key: ItemsCacheKey): File {
        // long：查询键可能包含播放令牌或筛选文本，文件名只存 SHA-256，避免账号信息泄露到目录列表。
        val canonical = key.copy(
            facets = key.facets.copy(
                genreIds = key.facets.genreIds.toSortedSet(),
                years = key.facets.years.toSortedSet(),
                ratings = key.facets.ratings.toSortedSet(),
                studioIds = key.facets.studioIds.toSortedSet(),
                tags = key.facets.tags.toSortedSet(),
            ),
        )
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(json.encodeToString(ItemsCacheKey.serializer(), canonical).toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$digest.json")
    }

    private fun trimToLimit() {
        val files = directory.listFiles { file -> file.extension == "json" }.orEmpty()
            .sortedBy(File::lastModified)
        var totalBytes = files.sumOf(File::length)
        for (file in files) {
            if (totalBytes <= MEDIA_DATA_CACHE_LIMIT_BYTES) break
            val size = file.length()
            if (file.delete()) totalBytes -= size
        }
    }

    private fun invalidatedBeforeMs(): Long = invalidatedBeforeFile.takeIf(File::isFile)
        ?.readText()?.toLongOrNull() ?: Long.MIN_VALUE
}
