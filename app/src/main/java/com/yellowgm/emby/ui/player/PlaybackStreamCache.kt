@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.database.StandaloneDatabaseProvider
import com.yellowgm.emby.data.Session
import java.io.File
import java.security.MessageDigest

internal enum class PlaybackCacheClearResult { CLEARED, AFTER_PLAYBACK }

/** long：Exo 网络播放缓存与下一集预取分开管理，容量修改不会影响离线下载或预取队列。 */
internal object PlaybackStreamCache {
    private const val DIRECTORY_NAME = "playback-stream"
    private val lock = Any()
    private var cache: SimpleCache? = null
    private var maxBytes = 0L
    private val activeLeases = mutableSetOf<Lease>()
    private var clearWhenIdle = false

    internal class Lease internal constructor(internal val cache: SimpleCache)

    fun acquire(context: Context, maxSizeGb: Int): Lease? {
        if (maxSizeGb <= 0) return null
        val requestedBytes = maxSizeGb.coerceIn(1, 20).toLong() * 1024 * 1024 * 1024
        return synchronized(lock) {
            val appContext = context.applicationContext
            if (cache != null && maxBytes != requestedBytes && activeLeases.isEmpty()) {
                // long：Media3 的 LRU 上限在构造时固定，空闲时重建索引即可按新上限淘汰旧分段。
                cache?.release()
                cache = null
                maxBytes = 0
            }
            val activeCache = cache ?: SimpleCache(
                File(appContext.cacheDir, DIRECTORY_NAME),
                LeastRecentlyUsedCacheEvictor(requestedBytes),
                StandaloneDatabaseProvider(appContext),
            ).also {
                cache = it
                maxBytes = requestedBytes
            }
            Lease(activeCache).also { activeLeases += it }
        }
    }

    fun factory(lease: Lease, upstream: DataSource.Factory, session: Session): DataSource.Factory =
        CacheDataSource.Factory()
            .setCache(lease.cache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheKeyFactory { spec -> cacheKey(session, spec.uri.toString()) }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    fun release(context: Context, lease: Lease?, clearOnPlaybackEnd: Boolean) {
        if (lease == null) return
        synchronized(lock) {
            if (!activeLeases.remove(lease)) return
            // long：连播会在同一播放会话内重建播放器，自动清理要等用户真正结束播放页。
            if (clearOnPlaybackEnd) clearWhenIdle = true
            if (activeLeases.isEmpty() && clearWhenIdle) clearLocked(context.applicationContext)
        }
    }

    fun clear(context: Context): PlaybackCacheClearResult = synchronized(lock) {
        if (activeLeases.isNotEmpty()) {
            // long：正在播放时不删除可能仍被播放器读取的缓存分段，退出播放后统一清理。
            clearWhenIdle = true
            PlaybackCacheClearResult.AFTER_PLAYBACK
        } else {
            clearLocked(context.applicationContext)
            PlaybackCacheClearResult.CLEARED
        }
    }

    fun cachedBytes(context: Context): Long = synchronized(lock) {
        cache?.cacheSpace ?: cacheDirectory(context).walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun clearLocked(context: Context) {
        cache?.let { activeCache ->
            activeCache.keys.toList().forEach(activeCache::removeResource)
        } ?: run {
            val directory = cacheDirectory(context)
            if (directory.exists()) SimpleCache.delete(directory, StandaloneDatabaseProvider(context))
        }
        clearWhenIdle = false
    }

    private fun cacheDirectory(context: Context) = File(context.applicationContext.cacheDir, DIRECTORY_NAME)

    private fun cacheKey(session: Session, uri: String): String {
        // long：只在本机缓存索引中保存摘要，Emby 流地址内可能包含的 api_key 不会明文写入磁盘索引。
        val identity = "${session.serverUrl}|${session.userId}|$uri".toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(identity).joinToString("") { byte ->
            "%02x".format(byte)
        }
    }
}
