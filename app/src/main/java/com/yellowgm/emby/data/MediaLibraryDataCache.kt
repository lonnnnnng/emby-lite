package com.yellowgm.emby.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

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
    // long：首屏会同时读取媒体库、续播和多个预览快照；读锁允许独立文件并行恢复，写锁继续保护清理与原子替换。
    private val cacheLock = ReentrantReadWriteLock(true)
    private val invalidatedBeforeFile = File(directory, "invalidated-before-ms")
    private val invalidatedBeforeMemoryMs = AtomicLong(readInvalidationMarker())
    private data class IndexedHomeFile(val file: File, val savedAtMs: Long)
    private val homeCacheIndex = mutableMapOf<ItemsCacheKey, IndexedHomeFile>()
    private var homeCacheIndexReady = false

    internal suspend fun read(
        key: ItemsCacheKey,
        ttlDays: Int,
        allowExpired: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): MediaDataCacheHit? =
        withContext(Dispatchers.IO) {
            var pruneStaleFile = false
            val hit = cacheLock.read {
                val file = fileFor(key)
                if (!file.isFile) return@read null
                val cached = runCatching { json.decodeFromString<CachedMediaQuery>(file.readText()) }.getOrNull()
                if (cached == null || cached.key != key) {
                    pruneStaleFile = true
                    return@read null
                }
                file.setLastModified(nowMs)
                if (cached.savedAtMs < invalidatedBeforeMs()) return@read null
                val fresh = !mediaCacheEntryExpired(cached.savedAtMs, nowMs, ttlDays)
                if (!fresh && !allowExpired) {
                    pruneStaleFile = true
                    return@read null
                }
                MediaDataCacheHit(cached.result, cached.savedAtMs, fresh)
            }
            if (pruneStaleFile) {
                cacheLock.write {
                    val file = fileFor(key)
                    val current = file.takeIf(File::isFile)
                        ?.let { runCatching { json.decodeFromString<CachedMediaQuery>(it.readText()) }.getOrNull() }
                    if (current == null || current.key != key ||
                        (!allowExpired && mediaCacheEntryExpired(current.savedAtMs, nowMs, ttlDays))
                    ) file.delete()
                }
            }
            hit
        }

    internal suspend fun readHome(
        key: ItemsCacheKey,
        ttlDays: Int,
        allowExpired: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): MediaDataCacheHit? = withContext(Dispatchers.IO) {
        val canonicalKey = key.copy(tokenFingerprint = "account")
        ensureHomeCacheIndex()
        cacheLock.read {
            val indexed = homeCacheIndex[canonicalKey] ?: return@read null
            val cached = runCatching { json.decodeFromString<CachedMediaQuery>(indexed.file.readText()) }.getOrNull()
                ?: return@read null
            // long：首页响应按服务器账号归属缓存。令牌轮换后仍可复用旧快照，同时保持媒体库分页的严格令牌隔离。
            if (cached.key.copy(tokenFingerprint = "account") != canonicalKey) return@read null
            if (cached.savedAtMs < invalidatedBeforeMs()) return@read null
            val fresh = !mediaCacheEntryExpired(cached.savedAtMs, nowMs, ttlDays)
            if (!fresh && !allowExpired) return@read null
            indexed.file.setLastModified(nowMs)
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
            cacheLock.write {
                if (!shouldWrite()) return@write
                if (!directory.exists() && !directory.mkdirs()) return@write
                val destination = fileFor(key)
                val temporary = File(directory, "${destination.name}.tmp")
                // long：刷新完成与失效标记可能同毫秒，成功的新响应时间必须越过失效边界才能继续冷启动复用。
                val savedAtMs = maxOf(nowMs, invalidatedBeforeMemoryMs.get() + 1L)
                val encoded = json.encodeToString(CachedMediaQuery(key, savedAtMs, result))
                val wrote = runCatching {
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
                    true
                }.getOrElse {
                    temporary.delete()
                    false
                }
                if (wrote && homeCacheIndexReady && isHomeCacheKey(key)) {
                    homeCacheIndex[key.copy(tokenFingerprint = "account")] = IndexedHomeFile(destination, savedAtMs)
                }
            }
        }

    internal suspend fun invalidateLaterPages(firstPage: ItemsCacheKey) = withContext(Dispatchers.IO) {
        cacheLock.write {
            directory.listFiles { file -> file.extension == "json" }.orEmpty().forEach { file ->
                val cached = runCatching { json.decodeFromString<CachedMediaQuery>(file.readText()) }.getOrNull()
                if (cached != null && isLaterPageOfItemsQuery(cached.key, firstPage)) file.delete()
            }
        }
    }

    internal suspend fun touch(key: ItemsCacheKey, nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        cacheLock.read { fileFor(key).takeIf(File::isFile)?.setLastModified(nowMs) }
    }

    internal suspend fun removeExpired(ttlDays: Int, nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        cacheLock.write {
            directory.listFiles { file -> file.extension == "json" }.orEmpty().forEach { file ->
                val cached = runCatching { json.decodeFromString<CachedMediaQuery>(file.readText()) }.getOrNull()
                if (cached == null || mediaCacheEntryExpired(cached.savedAtMs, nowMs, ttlDays)) file.delete()
            }
            homeCacheIndex.clear()
            homeCacheIndexReady = false
        }
    }

    internal suspend fun clear() = withContext(Dispatchers.IO) {
        cacheLock.write {
            directory.listFiles().orEmpty().forEach(File::delete)
            invalidatedBeforeFile.delete()
            invalidatedBeforeMemoryMs.set(Long.MIN_VALUE)
            homeCacheIndex.clear()
            homeCacheIndexReady = false
        }
    }

    internal suspend fun markInvalidated(nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        val boundary = noteInvalidated(nowMs)
        cacheLock.write {
            if (directory.exists() || directory.mkdirs()) invalidatedBeforeFile.writeText(boundary.toString())
        }
    }

    internal fun noteInvalidated(nowMs: Long): Long =
        invalidatedBeforeMemoryMs.updateAndGet { previous -> maxOf(previous, nowMs) }

    internal suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) {
        cacheLock.read { directory.listFiles { file -> file.extension == "json" }.orEmpty().sumOf(File::length) }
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

    private fun readInvalidationMarker(): Long = invalidatedBeforeFile.takeIf(File::isFile)
        ?.readText()?.toLongOrNull() ?: Long.MIN_VALUE

    private fun invalidatedBeforeMs(): Long = maxOf(invalidatedBeforeMemoryMs.get(), readInvalidationMarker())

    private fun ensureHomeCacheIndex() {
        cacheLock.write {
            if (homeCacheIndexReady) return@write
            directory.listFiles { file -> file.extension == "json" }.orEmpty().forEach { file ->
                val cached = runCatching { json.decodeFromString<CachedMediaQuery>(file.readText()) }.getOrNull() ?: return@forEach
                if (!isHomeCacheKey(cached.key)) return@forEach
                val canonical = cached.key.copy(tokenFingerprint = "account")
                val existing = homeCacheIndex[canonical]
                if (existing == null || cached.savedAtMs > existing.savedAtMs) {
                    homeCacheIndex[canonical] = IndexedHomeFile(file, cached.savedAtMs)
                }
            }
            homeCacheIndexReady = true
        }
    }

    private fun isHomeCacheKey(key: ItemsCacheKey): Boolean =
        key.includeItemTypes?.startsWith("__HomeData__:") == true
}
