package com.yellowgm.emby.ui.browse

import com.yellowgm.emby.data.HomeCarouselSource

internal data class HomeCarouselRequestKey(
    val sessionGeneration: Int,
    val source: HomeCarouselSource,
    val retry: Int,
)

internal data class HomeRequestKey(val refresh: Int, val sessionGeneration: Int)

// long：冷启动后台加载不占据首页画面，阻塞式 loading 只用于用户主动下拉且当前没有可展示内容的情况。
internal fun shouldShowHomeBlockingLoading(
    isPullRefreshing: Boolean,
    isLoading: Boolean,
    hasContent: Boolean,
): Boolean = isPullRefreshing && isLoading && !hasContent

internal fun shouldShowHomePullIndicator(isPullRefreshing: Boolean, hasContent: Boolean): Boolean =
    isPullRefreshing && hasContent

/** long：首页内容与轮播分开记录，避免底栏往返把页面恢复误当成用户刷新。 */
internal class BrowseRequestTracker {
    private var attemptedHomeRequest: HomeRequestKey? = null
    private val carouselAttempts = mutableMapOf<HomeCarouselSource, HomeCarouselRequestKey>()

    fun shouldLoadHome(key: HomeRequestKey): Boolean = attemptedHomeRequest != key

    fun markHomeAttempted(key: HomeRequestKey) {
        attemptedHomeRequest = key
    }

    fun shouldLoadCarousel(key: HomeCarouselRequestKey): Boolean = carouselAttempts[key.source] != key

    fun markCarouselAttempted(key: HomeCarouselRequestKey) {
        carouselAttempts[key.source] = key
    }
}
