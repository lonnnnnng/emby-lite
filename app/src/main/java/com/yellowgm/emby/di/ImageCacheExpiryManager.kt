package com.yellowgm.emby.di

import android.content.Context
import coil3.SingletonImageLoader
import com.yellowgm.emby.data.EmbyRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val IMAGE_CACHE_EXPIRY_STORE = "image_cache_expiry"
private const val IMAGE_CACHE_LAST_CLEARED = "last_cleared_at_ms"
private const val IMAGE_CACHE_DAY_MS = 24L * 60L * 60L * 1000L
private const val IMAGE_CACHE_CHECK_INTERVAL_MS = 15L * 60L * 1000L

internal fun imageCacheExpired(lastClearedAtMs: Long, nowMs: Long, ttlDays: Int): Boolean {
    if (ttlDays <= 0 || lastClearedAtMs <= 0 || nowMs < lastClearedAtMs) return false
    return nowMs - lastClearedAtMs >= ttlDays.toLong() * IMAGE_CACHE_DAY_MS
}

/** long：按媒体设置中的有效期清理 Coil 内存和磁盘条目，避免仅显示配置却没有到期行为。 */
internal class ImageCacheExpiryManager(
    context: Context,
    private val repository: EmbyRepository,
    scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val storage = appContext.getSharedPreferences(IMAGE_CACHE_EXPIRY_STORE, Context.MODE_PRIVATE)
    private val clearMutex = Mutex()

    init {
        scope.launch {
            // long：等待 DataStore 首次读取完成，避免用默认值误判已保存的有效期。
            repository.ready.first { it }
            var ttlDays = repository.mediaPreferences.value.imageCacheTtlDays.coerceAtLeast(0)
            val lastClearedAt = storage.getLong(IMAGE_CACHE_LAST_CLEARED, 0L)
            if (ttlDays > 0 && (lastClearedAt == 0L || imageCacheExpired(lastClearedAt, System.currentTimeMillis(), ttlDays))) {
                clearCaches()
            } else if (lastClearedAt == 0L) {
                markCacheCleared(appContext)
            }

            val preferenceJob = launch {
                repository.mediaPreferences.map { it.imageCacheTtlDays.coerceAtLeast(0) }
                    .distinctUntilChanged().collect { nextTtlDays ->
                        if (nextTtlDays == ttlDays) return@collect
                        ttlDays = nextTtlDays
                        // long：切换有效期后重置计时基准，确保新的天数从配置生效时开始计算。
                        if (nextTtlDays > 0) clearCaches() else markCacheCleared(appContext)
                    }
            }
            try {
                while (isActive) {
                    delay(IMAGE_CACHE_CHECK_INTERVAL_MS)
                    if (imageCacheExpired(
                            storage.getLong(IMAGE_CACHE_LAST_CLEARED, 0L),
                            System.currentTimeMillis(),
                            ttlDays,
                        )
                    ) clearCaches()
                }
            } finally {
                preferenceJob.cancel()
            }
        }
    }

    private suspend fun clearCaches() = clearMutex.withLock {
        withContext(Dispatchers.IO) {
            val loader = SingletonImageLoader.get(appContext)
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
            markCacheCleared(appContext)
        }
    }

    companion object {
        internal fun markCacheCleared(context: Context, atMs: Long = System.currentTimeMillis()) {
            context.applicationContext.getSharedPreferences(IMAGE_CACHE_EXPIRY_STORE, Context.MODE_PRIVATE)
                .edit().putLong(IMAGE_CACHE_LAST_CLEARED, atMs).apply()
        }
    }
}
