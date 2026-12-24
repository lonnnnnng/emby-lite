@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.database.StandaloneDatabaseProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val MIN_EPISODE_PRELOAD_MB = 2
internal const val MAX_EPISODE_PRELOAD_MB = 64
private const val EPISODE_PRELOAD_CACHE_LIMIT_BYTES = 128L * 1024 * 1024

internal fun episodePreloadLimitBytes(sizeMb: Int): Long =
    sizeMb.coerceIn(MIN_EPISODE_PRELOAD_MB, MAX_EPISODE_PRELOAD_MB).toLong() * 1024L * 1024L

internal class PrefetchedEpisode internal constructor(
    private val cache: Cache,
    private val url: String,
    private val cacheKey: String,
) {
    fun playbackFactory(upstream: DataSource.Factory, diagnostics: PlaybackDiagnostics): DataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheWriteDataSinkFactory(null)
            .setCacheKeyFactory { spec -> if (spec.uri.toString() == url) cacheKey else "uncached" }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .setEventListener(object : CacheDataSource.EventListener {
                override fun onCacheIgnored(reason: Int) = Unit

                override fun onCachedBytesRead(cacheSizeBytes: Long, cachedBytesRead: Long) {
                    diagnostics.record("下一集缓存命中 ${cachedBytesRead}B")
                }
            })

    fun discard() {
        NextEpisodeCache.ioScope.launch { cache.removeResource(cacheKey) }
    }
}


internal object NextEpisodeCache {
    val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var cache: SimpleCache? = null

    @Synchronized
    private fun cache(context: Context): Cache = cache ?: SimpleCache(
        File(context.cacheDir, "next-episode"),
        LeastRecentlyUsedCacheEvictor(EPISODE_PRELOAD_CACHE_LIMIT_BYTES),
        StandaloneDatabaseProvider(context),
    ).also { cache = it }

    fun supports(handle: PlaybackHandle): Boolean {
        val plan = handle.plan
        val stream = plan.url.toHttpUrlOrNull() ?: return false
        val server = handle.session?.serverUrl?.toHttpUrlOrNull() ?: return false
        // long：分段或临时转码流没有稳定的文件字节范围，外站直链也不参与带 Emby 凭据的预加载。
        return !plan.transcode && !plan.isHls && plan.container?.lowercase() in setOf("mp4", "mkv", "matroska", "mov", "webm", "avi") &&
            stream.scheme == server.scheme && stream.host == server.host && stream.port == server.port
    }

    suspend fun write(
        context: Context,
        handle: PlaybackHandle,
        client: OkHttpClient,
        diagnostics: PlaybackDiagnostics,
        maxSizeMb: Int,
    ): PrefetchedEpisode? {
        val cacheKey = UUID.randomUUID().toString()
        val preloadBytes = episodePreloadLimitBytes(maxSizeMb)
        val entry = AtomicReference<PrefetchedEpisode?>()
        val writer = AtomicReference<CacheWriter?>()
        val dataSource = AtomicReference<DataSource?>()
        return try {
            suspendCancellableCoroutine { continuation ->
                val worker = ioScope.launch {
                    try {
                        val result = runInterruptible(Dispatchers.IO) {
                            val localCache = cache(context)
                            val url = handle.plan.url
                            val artifact = PrefetchedEpisode(localCache, url, cacheKey)
                            entry.set(artifact)
                            val range = DataSpec.Builder().setUri(url).setKey(cacheKey).setLength(preloadBytes).build()
                            // long：用户选择的上限只用于同源直连片段，避免预读把流量消耗扩散到转码和外部源。
                            val limitedClient = client.newBuilder().callTimeout(5, TimeUnit.SECONDS)
                                .followRedirects(false).followSslRedirects(false)
                                .retryOnConnectionFailure(false).build()
                            val upstream = CacheDataSource.Factory().setCache(localCache)
                                .setUpstreamDataSourceFactory(
                                    streamDataSource(limitedClient, requireNotNull(handle.session)),
                                ).createDataSource()
                            dataSource.set(upstream)
                            val cacheWriter = CacheWriter(upstream, range, null, null)
                            writer.set(cacheWriter)
                            try {
                                cacheWriter.cache()
                                val bytes = localCache.getCachedBytes(cacheKey, 0, preloadBytes)
                                diagnostics.record("下一集预加载完成 item=${handle.plan.itemId} bytes=$bytes")
                                artifact.takeIf { bytes > 0 }
                            } finally {
                                writer.compareAndSet(cacheWriter, null)
                                dataSource.compareAndSet(upstream, null)
                                runCatching { upstream.close() }
                            }
                        }
                        if (continuation.isActive) continuation.resume(result)
                        else result?.discard()
                    } catch (failure: Throwable) {
                        if (continuation.isActive) continuation.resumeWithException(failure)
                        else entry.get()?.discard()
                    }
                }
                continuation.invokeOnCancellation {
                    // long：切集或退出时同时取消 CacheWriter 和数据源，避免预加载继续占用带宽并阻塞下一集。
                    writer.getAndSet(null)?.cancel()
                    runCatching { dataSource.getAndSet(null)?.close() }
                    entry.get()?.discard()
                    worker.cancel()
                }
            }.also { if (it == null) entry.get()?.discard() }
        } catch (failure: Exception) {
            entry.get()?.discard()
            throw failure
        }
    }
}
