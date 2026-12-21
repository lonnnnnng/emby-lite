package com.yellowgm.emby.ui.browse

import com.yellowgm.emby.data.HomeCarouselSource

internal data class HomeCarouselRequestKey(
    val sessionGeneration: Int,
    val source: HomeCarouselSource,
    val retry: Int,
)

internal data class HomeRequestKey(val refresh: Int, val sessionGeneration: Int)

internal enum class HomeStartupPart { CAROUSEL, LIBRARIES, RESUME, NEXT_UP, LAYOUT }

// long：首屏分区各自从缓存或网络完成时登记，等可见数据齐备后再一次性撤掉占位。
internal class HomeStartupGate {
    private var generation: Int? = null
    private var requiredParts: Set<HomeStartupPart> = emptySet()
    private val completedParts = mutableSetOf<HomeStartupPart>()
    var isReady: Boolean = false
        private set

    fun begin(sessionGeneration: Int, required: Set<HomeStartupPart>) {
        if (generation != sessionGeneration) {
            generation = sessionGeneration
            completedParts.clear()
            isReady = false
        }
        requiredParts = required
        updateReadiness()
    }

    fun complete(sessionGeneration: Int, part: HomeStartupPart) {
        if (generation != sessionGeneration) return
        completedParts += part
        updateReadiness()
    }

    fun fail(sessionGeneration: Int) {
        if (generation == sessionGeneration) isReady = true
    }

    private fun updateReadiness() {
        isReady = completedParts.containsAll(requiredParts)
    }
}

// long：冷启动后台加载不占据首页画面，阻塞式 loading 只用于用户主动下拉且当前没有可展示内容的情况。
internal fun shouldShowHomeBlockingLoading(
    isPullRefreshing: Boolean,
    isLoading: Boolean,
    hasContent: Boolean,
): Boolean = isPullRefreshing && isLoading && !hasContent

internal fun shouldShowHomePullIndicator(isPullRefreshing: Boolean, hasContent: Boolean): Boolean =
    isPullRefreshing && hasContent

internal fun shouldShowHomeStartupSkeleton(
    alreadyPresented: Boolean,
    isPullRefreshing: Boolean,
    initialContentReady: Boolean,
): Boolean = !alreadyPresented && !isPullRefreshing && !initialContentReady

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
