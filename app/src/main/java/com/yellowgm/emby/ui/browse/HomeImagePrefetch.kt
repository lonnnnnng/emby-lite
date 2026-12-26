package com.yellowgm.emby.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.awaitCancellation

/**
 * 首页首屏图片预取请求。
 *
 * long：数据缓存恢复后，轮播和继续观看已经可以立刻绘制，但海报仍可能在之后才开始请求。
 * 只预取首屏少量图片，并复用 Coil 单例，避免把整个媒体库提前下载或阻塞首页首帧。
 */
internal data class HomeImagePrefetchRequest(
    val url: String,
    val width: Int,
    val height: Int,
)

internal fun deduplicateHomeImagePrefetch(
    requests: List<HomeImagePrefetchRequest>,
    maxRequests: Int = 24,
): List<HomeImagePrefetchRequest> = requests
    .asSequence()
    .filter { it.url.isNotBlank() && it.width > 0 && it.height > 0 }
    .distinctBy(HomeImagePrefetchRequest::url)
    .take(maxRequests.coerceAtLeast(0))
    .toList()

@Composable
internal fun HomeImagePrefetch(requests: List<HomeImagePrefetchRequest>) {
    val context = LocalContext.current
    val stableRequests = remember(requests) { deduplicateHomeImagePrefetch(requests) }
    LaunchedEffect(stableRequests) {
        if (stableRequests.isEmpty()) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        val pending = stableRequests.map { entry ->
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(entry.url)
                    .size(entry.width, entry.height)
                    .build(),
            )
        }
        try {
            // long：首页离开或切换账号时取消仍未完成的预取，避免旧账号继续消耗带宽。
            awaitCancellation()
        } finally {
            pending.forEach { it.dispose() }
        }
    }
}
