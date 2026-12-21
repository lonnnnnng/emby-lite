package com.yellowgm.emby.ui.browse

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.HomeCarouselSource
import com.yellowgm.emby.data.HomeLibraryLayout
import com.yellowgm.emby.data.StoredAccount
import com.yellowgm.emby.data.iconImageUrl
import com.yellowgm.emby.ui.common.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private data class BrowseUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val resume: List<EmbyItem> = emptyList(),
    val resumeLoading: Boolean = false,
    val resumeError: String? = null,
    val recommendations: List<EmbyItem> = emptyList(),
    val recommendationsSource: HomeCarouselSource? = null,
    val recommendationsError: String? = null,
    val nextUp: List<EmbyItem> = emptyList(),
    val nextUpLoading: Boolean = false,
    val nextUpError: String? = null,
    val layout: EmbyRepository.HomeLayout = EmbyRepository.HomeLayout(),
    val libraries: List<EmbyItem> = emptyList(),
)

// long：首页轮播用虚拟页号映射真实作品，保证手势从两端都能连续切换。
internal fun carouselItemIndex(page: Int, itemCount: Int): Int =
    if (itemCount <= 0) 0 else Math.floorMod(page, itemCount)

internal fun initialCarouselPage(itemCount: Int): Int {
    if (itemCount <= 1) return 0
    val center = Int.MAX_VALUE / 2
    return center - carouselItemIndex(center, itemCount)
}

private class BrowseViewModel : ViewModel() {
    // long：返回首页时先按原高度排版，避免只有加载提示的短列表把纵向位置和各库横排进度重置。
    var state by mutableStateOf(BrowseUiState())
    var refresh by mutableIntStateOf(0)
    var pullRefreshing by mutableStateOf(false)
    var recommendationRetry by mutableIntStateOf(0)
    private val requestTracker = BrowseRequestTracker()
    private val startupGate = HomeStartupGate()
    private var activePullRefresh: HomeRequestKey? = null
    private var homeLayoutLoaded = false
    var initialStartupDataReady by mutableStateOf(false)
        private set
    private var resumeRetryJob: Job? = null
    private var nextUpRetryJob: Job? = null
    private val previews = mutableStateMapOf<String, Preview>()
    private val previewLocks = mutableMapOf<String, Mutex>()
    // long：从详情返回时列表可能已经滚过头图，保留本账号已取过的颜色供原位置使用。
    val artworkTones = mutableStateMapOf<String, Color?>()

    fun shouldLoadHome(key: HomeRequestKey): Boolean = requestTracker.shouldLoadHome(key)

    fun markHomeAttempted(key: HomeRequestKey) = requestTracker.markHomeAttempted(key)

    fun beginStartupData(sessionGeneration: Int, required: Set<HomeStartupPart>) {
        startupGate.begin(sessionGeneration, required)
        initialStartupDataReady = startupGate.isReady
    }

    fun completeStartupData(sessionGeneration: Int, part: HomeStartupPart) {
        startupGate.complete(sessionGeneration, part)
        initialStartupDataReady = startupGate.isReady
    }

    fun failStartupData(sessionGeneration: Int) {
        startupGate.fail(sessionGeneration)
        initialStartupDataReady = startupGate.isReady
    }

    fun refreshFromPull(sessionGeneration: Int) {
        refresh++
        activePullRefresh = HomeRequestKey(refresh, sessionGeneration)
        pullRefreshing = true
    }

    fun finishPullRefresh(key: HomeRequestKey) {
        if (activePullRefresh == key) {
            activePullRefresh = null
            pullRefreshing = false
        }
    }

    fun shouldLoadHomeLayout(): Boolean = !homeLayoutLoaded

    fun markHomeLayoutLoaded() {
        homeLayoutLoaded = true
    }

    fun shouldLoadCarousel(key: HomeCarouselRequestKey): Boolean = requestTracker.shouldLoadCarousel(key)

    fun markCarouselAttempted(key: HomeCarouselRequestKey) = requestTracker.markCarouselAttempted(key)

    fun retryRecommendations() {
        recommendationRetry++
    }

    private data class Preview(
        val items: List<EmbyItem>?,
        val error: String?,
        val revision: Int,
    )

    private var previewPreloadJob: Job? = null

    fun previewItems(id: String): List<EmbyItem>? = previews[id]?.items

    fun previewFailed(id: String): Boolean = previews[id]?.error != null

    suspend fun loadPreview(repository: EmbyRepository, library: EmbyItem, revision: Int, retry: Boolean) {
        previewLocks.getOrPut(library.id) { Mutex() }.withLock {
            val cached = previews[library.id]
            // long：首页预览只在首次进入、手动下拉或用户重试时请求，切回首页不按时间自动过期重拉。
            if (!retry && cached != null && cached.revision == revision) return@withLock
            try {
                val items = repository.libraryPreview(library.id) { cachedItems ->
                    // long：首页拿到媒体库清单后立即展示该库的持久化预览，不等首页其他请求汇合。
                    previews[library.id] = Preview(cachedItems, null, revision)
                }
                currentCoroutineContext().ensureActive()
                previews[library.id] = Preview(items, null, revision)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // long：预取和可见行共享错误结果，避免同一库失败后两个入口连续重复请求。
                previews[library.id] = Preview(
                    items = previews[library.id]?.items ?: cached?.items,
                    error = failure.userMessage(),
                    revision = revision,
                )
            }
        }
    }

    fun preloadPreviews(repository: EmbyRepository, libraries: List<EmbyItem>, revision: Int) {
        previewPreloadJob?.cancel()
        // long：首页首屏的核心区块不等待海报，但各媒体库最新内容在同一轮并发预取。
        previewPreloadJob = viewModelScope.launch {
            coroutineScope {
                libraries.forEach { library ->
                    launch { loadPreview(repository, library, revision, retry = false) }
                }
            }
        }
    }

    fun cancelPreviewPreload() {
        previewPreloadJob?.cancel()
        previewPreloadJob = null
    }

    fun updateHome(home: BrowseUiState) {
        state = home
        // long：服务端撤掉的媒体库不再保留预览，避免同一账号的旧海报继续占用内存。
        val libraryIds = home.libraries.map { it.id }.toSet()
        previews.keys.retainAll(libraryIds)
        previewLocks.keys.retainAll(libraryIds)
    }

    fun cancelFeedRetries() {
        resumeRetryJob?.cancel()
        nextUpRetryJob?.cancel()
        resumeRetryJob = null
        nextUpRetryJob = null
        state = state.copy(resumeLoading = false, nextUpLoading = false)
    }

    fun retryResume(repository: EmbyRepository) {
        resumeRetryJob?.cancel()
        state = state.copy(resumeLoading = true, resumeError = null)
        resumeRetryJob = viewModelScope.launch {
            try {
                val items = repository.resume(limit = 50).items
                val current = state
                val resumedSeries = if (current.layout.showResume) items.mapNotNull { it.seriesId }.toSet() else emptySet()
                state = current.copy(
                    resume = items,
                    resumeLoading = false,
                    resumeError = null,
                    nextUp = current.nextUp.filterNot { it.seriesId in resumedSeries },
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state = state.copy(resumeLoading = false, resumeError = error.userMessage())
            }
        }
    }

    fun retryNextUp(repository: EmbyRepository) {
        nextUpRetryJob?.cancel()
        state = state.copy(nextUpLoading = true, nextUpError = null)
        nextUpRetryJob = viewModelScope.launch {
            try {
                val items = repository.nextUp(limit = 30).items
                val current = state
                val resumedSeries = if (current.layout.showResume) {
                    current.resume.mapNotNull { it.seriesId }.toSet()
                } else {
                    emptySet()
                }
                state = state.copy(
                    nextUp = items.filterNot { it.seriesId in resumedSeries },
                    nextUpLoading = false,
                    nextUpError = null,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                state = state.copy(nextUpLoading = false, nextUpError = error.userMessage())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    repository: EmbyRepository,
    sessionGeneration: Int,
    onOpenLibrary: (id: String, title: String, type: String) -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
    onOpenServers: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenFavorites: () -> Unit,
) {
    val session by repository.session.collectAsStateWithLifecycle()
    val accounts by repository.accounts.collectAsStateWithLifecycle()
    val media by repository.mediaPreferences.collectAsStateWithLifecycle()
    val server = session
    key(server?.serverId, server?.serverUrl, server?.userId) {
        val vm = viewModel<BrowseViewModel>(
            key = "browse-${server?.serverId}-${server?.serverUrl}-${server?.userId}",
        ) { BrowseViewModel() }
        val state = vm.state
        val accountId = repository.currentAccountId()
        val activeAccount = accounts.firstOrNull { it.id == accountId }
        val accountBusy by repository.busy.collectAsStateWithLifecycle()
        val accountSnackbar = remember { SnackbarHostState() }
        val accountScope = rememberCoroutineScope()
        var switchingAccountId by remember { mutableStateOf<String?>(null) }
        val layoutFlow = remember(accountId) {
            accountId?.let(repository::homeLibraryLayout) ?: flowOf(HomeLibraryLayout())
        }
        val libraryLayout by layoutFlow.collectAsStateWithLifecycle(initialValue = HomeLibraryLayout())
        // long：首页快捷卡和分库预览应用同一份顺序与显隐，其他入口仍可访问全部媒体库。
        val homeLibraries = libraryLayout.arrange(state.libraries).filterNot { it.id in libraryLayout.hidden }
        val refresh = vm.refresh
        val recommendationRetry = vm.recommendationRetry
        val previewLibraryIds = homeLibraries.map { it.id }
        LaunchedEffect(refresh, sessionGeneration, state.layout.showLatest, previewLibraryIds) {
            if (homeLibraries.isEmpty() || !state.layout.showLatest) {
                vm.cancelPreviewPreload()
                return@LaunchedEffect
            }
            vm.preloadPreviews(repository, homeLibraries, refresh)
        }
        val listState = rememberLazyListState()
        val hasResume = state.layout.showResume && state.resume.isNotEmpty()
        val hasNext = state.layout.showNextUp && state.nextUp.isNotEmpty()
        val showResumeSection = state.layout.showResume &&
            (hasResume || state.resumeLoading || state.resumeError != null)
        val carouselSource = media.homeCarouselSource
        val startupRequiredParts = buildSet {
            add(HomeStartupPart.LIBRARIES)
            add(HomeStartupPart.RESUME)
            add(HomeStartupPart.NEXT_UP)
            add(HomeStartupPart.LAYOUT)
            if (media.showHomeArtwork) add(HomeStartupPart.CAROUSEL)
        }
        val showCarousel = media.showHomeArtwork && state.recommendationsSource == carouselSource
        val showRecommendationError = showCarousel && state.recommendationsError != null
        val showNextSection = state.layout.showNextUp &&
            (hasNext || state.nextUpLoading || state.nextUpError != null)
        val featured = if (showCarousel) state.recommendations else emptyList()
        val configuration = LocalConfiguration.current
        val wide = configuration.screenWidthDp > configuration.screenHeightDp
        val featuredArt = featured.map { item ->
            when {
                wide -> repository.previewImageUrl(item, maxHeight = 800)
                media.homeLandscapeArtInPortrait -> repository.backdropImageUrl(item, maxHeight = 1000)
                    ?: repository.featuredImageUrl(item)
                else -> repository.featuredImageUrl(item)
            }
        }
        val pager = key(carouselSource, featured.size) {
            rememberPagerState(
                // long：从中点对齐到首项，用户仍从第一张开始，也能向前滑到最后一张。
                initialPage = initialCarouselPage(featured.size),
                pageCount = { if (featured.size > 1) Int.MAX_VALUE else featured.size },
            )
        }
        LaunchedEffect(featuredArt) {
            vm.artworkTones.keys.retainAll(featuredArt.filterNotNull().toSet())
        }
        val selectedArtwork = featuredArt.getOrNull(carouselItemIndex(pager.currentPage, featuredArt.size))
        val backdrop = artworkBackdrop(selectedArtwork?.let { vm.artworkTones[it] })
        var initialHomePresented by remember(sessionGeneration) { mutableStateOf(false) }
        var initialHeroArtworkReady by remember(sessionGeneration) { mutableStateOf<String?>(null) }
        val initialArtwork = featuredArt.firstOrNull()
        val carouselReady = !media.showHomeArtwork || state.recommendationsSource == carouselSource
        val initialHeroReady = !media.showHomeArtwork || featured.isEmpty() || initialArtwork == null ||
            initialHeroArtworkReady == initialArtwork
        val initialContentReady = vm.initialStartupDataReady && carouselReady && initialHeroReady
        LaunchedEffect(initialContentReady) {
            if (initialContentReady) initialHomePresented = true
        }
        val showStartupSkeleton = shouldShowHomeStartupSkeleton(
            alreadyPresented = initialHomePresented,
            isPullRefreshing = vm.pullRefreshing,
            initialContentReady = initialContentReady,
        )

        val carouselRequest = HomeCarouselRequestKey(sessionGeneration, carouselSource, recommendationRetry)
        LaunchedEffect(server, carouselRequest, media.showHomeArtwork) {
            if (server == null) return@LaunchedEffect
            vm.beginStartupData(sessionGeneration, startupRequiredParts)
            if (!media.showHomeArtwork) return@LaunchedEffect
            if (!vm.shouldLoadCarousel(carouselRequest)) return@LaunchedEffect
            // long：轮播和分库/续播独立请求，任何一侧失败时首页仍可展示另一侧。
            val result = optionalMedia {
                repository.homeCarousel(
                    session = server,
                    source = carouselSource,
                    forceRefresh = recommendationRetry > 0,
                ) { cachedItems ->
                    vm.state = vm.state.copy(
                        recommendations = cachedItems,
                        recommendationsSource = carouselSource,
                        recommendationsError = null,
                    )
                    vm.completeStartupData(sessionGeneration, HomeStartupPart.CAROUSEL)
                }
            }
            currentCoroutineContext().ensureActive()
            // long：失败状态留在当前页等待用户重试，切换底栏回来不会重复打同一轮失败请求。
            vm.markCarouselAttempted(carouselRequest)
            val current = vm.state
            vm.state = current.copy(
                recommendations = if (result.error != null && current.recommendationsSource == carouselSource) {
                    current.recommendations
                } else {
                    result.items
                },
                recommendationsSource = carouselSource,
                recommendationsError = result.error,
            )
            vm.completeStartupData(sessionGeneration, HomeStartupPart.CAROUSEL)
            // long：来源变更后回到新轮播，避免列表按续播区的旧位置锚定而把轮播滚出屏幕。
            if (current.recommendationsSource != null && current.recommendationsSource != carouselSource) {
                listState.requestScrollToItem(0)
            }
        }

        val homeRequest = HomeRequestKey(refresh, sessionGeneration)
        LaunchedEffect(homeRequest) {
            if (server == null || !vm.shouldLoadHome(homeRequest)) {
                vm.finishPullRefresh(homeRequest)
                return@LaunchedEffect
            }
            vm.beginStartupData(sessionGeneration, startupRequiredParts)
            vm.cancelFeedRetries()
            vm.state = vm.state.copy(loading = true, error = null)
            try {
                val home = coroutineScope {
                    // long：首页布局是服务器请求，不能阻塞续播、媒体库和预览缓存的首屏恢复。
                    val layout = if (vm.shouldLoadHomeLayout()) {
                        async { repository.homeLayout() }
                    } else {
                        null
                    }
                    val libraries = async {
                        repository.views(server) { cachedItems ->
                            // long：首页媒体库条目在总刷新结束前可以先承担入口布局与预览预取。
                            vm.state = vm.state.copy(libraries = cachedItems)
                            vm.completeStartupData(sessionGeneration, HomeStartupPart.LIBRARIES)
                        }
                    }
                    val resume = async {
                        optionalMedia {
                            repository.resume(limit = 50, session = server) { cached ->
                                val current = vm.state
                                val resumedSeries = if (current.layout.showResume) {
                                    cached.items.mapNotNull { it.seriesId }.toSet()
                                } else {
                                    emptySet()
                                }
                                vm.state = current.copy(
                                    resume = cached.items,
                                    resumeError = null,
                                    nextUp = current.nextUp.filterNot { it.seriesId in resumedSeries },
                                )
                                vm.completeStartupData(sessionGeneration, HomeStartupPart.RESUME)
                            }.items
                        }
                    }
                    val nextUp = async {
                        optionalMedia {
                            repository.nextUp(limit = 30, session = server) { cached ->
                                val current = vm.state
                                val resumedSeries = if (current.layout.showResume) {
                                    current.resume.mapNotNull { it.seriesId }.toSet()
                                } else {
                                    emptySet()
                                }
                                vm.state = current.copy(
                                    nextUp = cached.items.filterNot { it.seriesId in resumedSeries },
                                    nextUpError = null,
                                )
                                vm.completeStartupData(sessionGeneration, HomeStartupPart.NEXT_UP)
                            }.items
                        }
                    }
                    val libraryItems = libraries.await()
                    vm.completeStartupData(sessionGeneration, HomeStartupPart.LIBRARIES)
                    val resumeResult = resume.await()
                    vm.completeStartupData(sessionGeneration, HomeStartupPart.RESUME)
                    val nextUpResult = nextUp.await()
                    vm.completeStartupData(sessionGeneration, HomeStartupPart.NEXT_UP)
                    // long：布局偏好只在本账号首次进入时读取，下拉刷新只更新 Hills 首页内容分区。
                    val homeLayout = layout?.await()?.also { vm.markHomeLayoutLoaded() } ?: vm.state.layout
                    vm.completeStartupData(sessionGeneration, HomeStartupPart.LAYOUT)
                    vm.state = vm.state.copy(layout = homeLayout)
                    val current = vm.state
                    val resumable = if (resumeResult.error == null) resumeResult.items else current.resume
                    val resumedSeries = if (homeLayout.showResume) {
                        resumable.mapNotNull { it.seriesId }.toSet()
                    } else {
                        emptySet()
                    }
                    val upcoming = if (nextUpResult.error == null) nextUpResult.items else current.nextUp
                    current.copy(
                        loading = false,
                        libraries = libraryItems,
                        resume = resumable,
                        resumeError = resumeResult.error,
                        nextUp = upcoming.filterNot { it.seriesId in resumedSeries },
                        nextUpError = nextUpResult.error,
                        layout = homeLayout,
                    )
                }
                vm.updateHome(home)
                vm.markHomeAttempted(homeRequest)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                vm.state = vm.state.copy(loading = false, error = error.userMessage())
                vm.failStartupData(sessionGeneration)
                // long：首页失败后保留显式错误与重试入口，底栏往返不应自动重复同一轮请求。
                vm.markHomeAttempted(homeRequest)
            } finally {
                vm.finishPullRefresh(homeRequest)
            }
        }

        val immersive = featured.isNotEmpty()
        val hasVisibleHomeContent = state.libraries.isNotEmpty() || featured.isNotEmpty() ||
            (state.layout.showResume && state.resume.isNotEmpty()) ||
            (state.layout.showNextUp && state.nextUp.isNotEmpty())
        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Box(Modifier.fillMaxSize().background(backdrop.brush)) {
            ArtworkPageBackground(selectedArtwork)
            PullToRefreshBox(
                isRefreshing = shouldShowHomePullIndicator(vm.pullRefreshing, hasVisibleHomeContent),
                onRefresh = { vm.refreshFromPull(sessionGeneration) },
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(Modifier.fillMaxSize()) {
                    // long：首页分库轨道按需进入组合，库很多时只为临近屏幕的轨道请求数据。
                    LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    // long：轮播铺进状态栏，空态和纯列表则为悬浮工具栏留出完整触控区域。
                    contentPadding = PaddingValues(
                        top = if (immersive) 0.dp else topInset + 58.dp,
                        bottom = bottomInset + 84.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val loadingFirstPage = shouldShowHomeBlockingLoading(
                        isPullRefreshing = vm.pullRefreshing,
                        isLoading = state.loading,
                        hasContent = hasVisibleHomeContent,
                    )
                    val error = state.error
                    if (loadingFirstPage) {
                        item { LoadingState(Modifier.fillParentMaxSize()) }
                    } else {
                        if (featured.isNotEmpty()) {
                            item(key = "featured") {
                                FeaturedCarousel(
                                    items = featured,
                                    artwork = featuredArt,
                                    pager = pager,
                                    repository = repository,
                                    onTone = { url, tone -> vm.artworkTones[url] = tone },
                                    onOpenDetail = onOpenDetail,
                                    onCurrentArtworkReady = { readyUrl ->
                                        if (readyUrl == initialArtwork) initialHeroArtworkReady = readyUrl
                                    },
                                )
                            }
                        }
                        if (showRecommendationError) {
                            item(key = "recommendation-error") {
                                FeedStatus(
                                    loading = false,
                                    error = state.recommendationsError,
                                    onRetry = { vm.retryRecommendations() },
                                )
                            }
                        }
                        if (error != null) item { ErrorState(error, onRetry = { vm.refresh++ }) }
                        if (showResumeSection) {
                            item(key = "resume") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    HomeHeading("继续观看")
                                    if (state.resumeError != null || state.resumeLoading) {
                                        FeedStatus(
                                            loading = state.resumeLoading,
                                            error = state.resumeError,
                                            onRetry = { vm.retryResume(repository) },
                                        )
                                    }
                                    if (hasResume) WatchRow(state.resume, repository, onOpenDetail)
                                }
                            }
                        }
                        // long：首页缓存区块可能先恢复，媒体库请求未完成时先隐藏媒体库空态，避免冷启动误报账号没有媒体库。
                        if (state.layout.showLibraries &&
                            (error == null || state.libraries.isNotEmpty()) &&
                            (state.libraries.isNotEmpty() || !state.loading)
                        ) {
                            item(key = "libraries") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    HomeHeading("媒体库")
                                    // long：首页其他区块可能先从缓存恢复，媒体库请求仍在进行时不能把暂时为空误报成账号没有媒体库。
                                    if (state.libraries.isEmpty() && error == null && !state.loading) {
                                        EmptyState("这个账号下还没有媒体库")
                                    } else if (state.libraries.isNotEmpty() && homeLibraries.isEmpty()) {
                                        EmptyState("所有媒体库已在首页隐藏")
                                    } else {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            items(homeLibraries, key = { it.id }) { library ->
                                                val cover = repository.posterUrl(library, maxHeight = 300)
                                                val preview = vm.previewItems(library.id)
                                                if (cover == null) {
                                                    LaunchedEffect(library.id, refresh) {
                                                        try {
                                                            vm.loadPreview(repository, library, refresh, retry = false)
                                                        } catch (cancelled: CancellationException) {
                                                            throw cancelled
                                                        } catch (_: Exception) {
                                                            // long：没有拼图时仍能打开媒体库，失败反馈留给下方的分库预览。
                                                        }
                                                    }
                                                }
                                                LibraryShortcut(library, repository, preview = preview.orEmpty()) {
                                                    onOpenLibrary(library.id, library.name, library.collectionType.orEmpty())
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (state.layout.showLatest) {
                            items(homeLibraries, key = { "preview-${it.id}" }) { library ->
                                LibraryPreview(
                                    library, repository, vm,
                                    onOpenLibrary = {
                                        onOpenLibrary(library.id, library.name, library.collectionType.orEmpty())
                                    },
                                    onOpenDetail = onOpenDetail,
                                )
                            }
                        }
                        if (error == null && featured.isEmpty() && !hasResume && !hasNext && !state.layout.showLibraries &&
                            (!state.layout.showLatest || homeLibraries.all { vm.previewItems(it.id)?.isEmpty() == true })
                        ) {
                            item { EmptyState("首页暂无可显示的内容") }
                        }
                        if (showNextSection) {
                            item(key = "next-up") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    HomeHeading("接下来看")
                                    if (state.nextUpError != null || state.nextUpLoading) {
                                        FeedStatus(
                                            loading = state.nextUpLoading,
                                            error = state.nextUpError,
                                            onRetry = { vm.retryNextUp(repository) },
                                        )
                                    }
                                    if (hasNext) WatchRow(state.nextUp, repository, onOpenDetail)
                                }
                            }
                        }
                    }
                    }
                    if (showStartupSkeleton) {
                        HomeStartupSkeleton(
                            Modifier.fillMaxSize().clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {},
                            ),
                        )
                    }
                }
            }
            HomeToolbar(
                title = activeAccount?.alias?.takeIf(String::isNotBlank)
                    ?: activeAccount?.serverName?.takeIf(String::isNotBlank)
                    ?: server?.serverName?.takeIf(String::isNotBlank)
                    ?: "首页",
                iconUrl = activeAccount?.iconImageUrl(),
                accounts = accounts,
                activeAccountId = accountId,
                switching = accountBusy || switchingAccountId != null,
                listState = listState,
                immersive = immersive,
                backdropColor = backdrop.top,
                onSelectAccount = { selectedId ->
                    if (selectedId != accountId && !accountBusy && switchingAccountId == null) {
                        accountScope.launch {
                            switchingAccountId = selectedId
                            val selected = accounts.firstOrNull { it.id == selectedId }
                            if (!repository.activateForOpen(selectedId)) {
                                accountSnackbar.showSnackbar("无法连接到 ${selected?.serverName ?: "所选服务器"}")
                            }
                            switchingAccountId = null
                        }
                    }
                },
                onOpenServers = onOpenServers,
                onOpenSearch = onOpenSearch,
                onOpenFavorites = onOpenFavorites,
            )
            SnackbarHost(
                hostState = accountSnackbar,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset + 84.dp),
            )
        }
    }
}

@Composable
private fun HomeToolbar(
    title: String,
    iconUrl: String?,
    accounts: List<StoredAccount>,
    activeAccountId: String?,
    switching: Boolean,
    listState: LazyListState,
    immersive: Boolean,
    backdropColor: Color,
    onSelectAccount: (String) -> Unit,
    onOpenServers: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenFavorites: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surface = colors.surface.copy(alpha = .88f)
    Row(
        Modifier.fillMaxWidth()
            .drawBehind {
                // long：滚出海报后用页面底色托住工具栏，在绘制阶段读取位置，避免逐帧重组整个首页。
                val alpha = when {
                    !immersive || listState.firstVisibleItemIndex > 0 -> 1f
                    else -> (listState.firstVisibleItemScrollOffset / 160.dp.toPx()).coerceIn(0f, 1f)
                }
                drawRect(backdropColor.copy(alpha = alpha))
            }
            .statusBarsPadding().padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            var expanded by remember { mutableStateOf(false) }
            Row(
                Modifier.heightIn(min = 48.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "切换服务器", onClick = { expanded = true })
                    .padding(vertical = 5.dp).background(surface, CircleShape)
                    .padding(start = 9.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HomeServerIcon(iconUrl, Modifier.size(22.dp))
                Spacer(Modifier.width(7.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, color = colors.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                if (accounts.isEmpty()) {
                    DropdownMenuItem(text = { Text("尚未添加服务器") }, enabled = false, onClick = {})
                } else {
                    val duplicateServers = accounts.groupingBy(::serverIdentity).eachCount()
                    accounts.forEach { account ->
                        val serverName = account.serverName?.takeIf(String::isNotBlank) ?: account.serverUrl
                        val subtitle = if ((duplicateServers[serverIdentity(account)] ?: 0) > 1) {
                            account.alias.ifBlank { account.displayName }
                        } else null
                        DropdownMenuItem(
                            enabled = !switching,
                            leadingIcon = { HomeServerIcon(account.iconImageUrl(), Modifier.size(36.dp)) },
                            text = {
                                Column {
                                    Text(serverName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    subtitle?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            },
                            trailingIcon = {
                                when {
                                    switching && account.id != activeAccountId -> LoadingIndicator(size = 16.dp)
                                    account.id == activeAccountId -> Icon(Icons.Filled.Check, "当前服务器")
                                }
                            },
                            onClick = {
                                expanded = false
                                onSelectAccount(account.id)
                            },
                        )
                    }
                }
                HorizontalDivider()
                DropdownMenuItem(
                    leadingIcon = { Icon(Icons.Filled.Settings, null) },
                    text = { Text("管理服务器") },
                    enabled = !switching,
                    onClick = { expanded = false; onOpenServers() },
                )
            }
        }
        listOf(
            Triple(Icons.Filled.Search, "搜索", onOpenSearch),
            Triple(Icons.Filled.Favorite, "收藏", onOpenFavorites),
        ).forEach { (icon, label, action) ->
            IconButton(onClick = action) {
                Box(Modifier.size(39.dp).background(surface, CircleShape), contentAlignment = Alignment.Center) {
                    // long：收藏入口沿用收藏语义的红色图标，搜索等导航操作保持 Hills 中性色。
                    Icon(
                        icon, label, Modifier.size(20.dp),
                        tint = if (label == "收藏") Color(0xFFEF4444) else colors.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeServerIcon(iconUrl: String?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.clip(RoundedCornerShape(7.dp)).background(colors.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        ServerIcon(iconUrl, Modifier.fillMaxSize().padding(3.dp))
    }
}

// long：首页切换器按 Emby Server ID 识别同一服务器，缺少 ID 时再用规范化地址区分账号。
private fun serverIdentity(account: StoredAccount): String =
    account.serverId?.takeIf(String::isNotBlank)?.let { "id:$it" }
        ?: "url:${account.serverUrl.trim().trimEnd('/').lowercase()}"

private data class OptionalMediaResult(val items: List<EmbyItem>, val error: String? = null)

private suspend fun optionalMedia(request: suspend () -> List<EmbyItem>): OptionalMediaResult =
    try {
        OptionalMediaResult(request())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        OptionalMediaResult(emptyList(), error.userMessage())
    }

@Composable
private fun FeedStatus(
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
) {
    when {
        error != null -> Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "暂时无法加载 · $error",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(onClick = onRetry) { Text("重试") }
        }
        loading -> LoadingIndicator(Modifier.fillMaxWidth().height(56.dp))
        else -> Unit
    }
}

@Composable
private fun HomeHeading(title: String, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .padding(horizontal = 16.dp, vertical = if (onClick == null) 2.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (onClick != null) {
            Text("查看全部 ›", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun HomeStartupSkeleton(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val config = LocalConfiguration.current
    val heroHeight = (config.screenHeightDp.dp * 0.63f).coerceIn(300.dp, 680.dp)
    Column(modifier.fillMaxSize().background(colors.background)) {
        Box(Modifier.fillMaxWidth().height(heroHeight)) {
            ImageSkeleton(Modifier.fillMaxSize(), animated = false)
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 28.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                HomeStartupBlock(Modifier.width(180.dp).height(28.dp))
                HomeStartupBlock(Modifier.fillMaxWidth(0.66f).height(8.dp))
                HomeStartupBlock(Modifier.fillMaxWidth(0.88f).height(8.dp))
                HomeStartupBlock(Modifier.fillMaxWidth(0.76f).height(8.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            repeat(5) { index ->
                HomeStartupBlock(
                    Modifier.padding(horizontal = 2.dp).size(if (index == 0) 14.dp else 5.dp, 5.dp)
                        .clip(CircleShape),
                )
            }
        }
        Text(
            "继续观看",
            Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(3) {
                Column(Modifier.width(160.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HomeStartupBlock(Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(9.dp)))
                    HomeStartupBlock(Modifier.fillMaxWidth(0.84f).height(10.dp))
                    HomeStartupBlock(Modifier.fillMaxWidth(0.48f).height(8.dp))
                }
            }
        }
        Text(
            "媒体库",
            Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(4) {
                HomeStartupBlock(Modifier.width(112.dp).height(142.dp).clip(RoundedCornerShape(10.dp)))
            }
        }
    }
}

@Composable
private fun HomeStartupBlock(modifier: Modifier = Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), RoundedCornerShape(5.dp)))
}

@Composable
private fun FeaturedCarousel(
    items: List<EmbyItem>,
    artwork: List<String?>,
    pager: PagerState,
    repository: EmbyRepository,
    onTone: (String, Color?) -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
    onCurrentArtworkReady: (String?) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val presses = remember { MutableInteractionSource() }
    val pressed by presses.collectIsPressedAsState()
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    val accessibility = LocalAccessibilityManager.current
    var readyArtwork by remember { mutableStateOf<String?>(null) }
    // long：手指停留、拖动或切到后台时暂停计时，防止点击时轮播自动换片。
    if (items.size > 1 && !dragging && !pressed) {
        LaunchedEffect(pager, lifecycle, items.size, accessibility) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    // long：轮播同时包含文字和可点击区域，按系统建议延长停留时间。
                    val interval = accessibility?.calculateRecommendedTimeoutMillis(
                        originalTimeoutMillis = 5_000L,
                        containsIcons = true,
                        containsText = true,
                        containsControls = true,
                    ) ?: 5_000L
                    delay(interval)
                    if (pager.isScrollInProgress) continue
                    pager.animateScrollToPage(pager.currentPage + 1)
                }
            }
        }
    }

    val config = LocalConfiguration.current
    val height = (config.screenHeightDp.dp * 0.63f).coerceIn(300.dp, 680.dp)
    Column {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth(),
            key = { page -> page },
        ) { page ->
            val itemIndex = carouselItemIndex(page, items.size)
            val item = items[itemIndex]
            val activePage = pager.currentPage == page
            var seriesDetails by remember(item.id) { mutableStateOf<EmbyItem?>(null) }
            LaunchedEffect(item.id, item.seriesId, activePage) {
                // long：系列作品的评分和简介属于整剧，只为当前轮播页取一次，避免把单集信息当作作品资料。
                val seriesId = item.seriesId?.takeIf { activePage && item.type == "Episode" }
                if (!seriesId.isNullOrBlank()) {
                    seriesDetails = try {
                        repository.item(seriesId)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            val hero = seriesDetails ?: item.takeIf { it.type != "Episode" }
            val heroTitle = seriesDetails?.name?.takeIf { it.isNotBlank() }
                ?: item.seriesName?.takeIf { it.isNotBlank() }
                ?: item.name
            val url = artwork[itemIndex]
            val artworkReady = url == null || readyArtwork == url
            Box(
                Modifier.fillMaxWidth().height(height).clickable(
                    interactionSource = presses,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = "查看详情",
                ) { onOpenDetail(item) },
            ) {
                ArtworkHero(
                    item = item,
                    url = url,
                    modifier = Modifier.matchParentSize(),
                    onTone = { tone -> if (url != null) onTone(url, tone) },
                    onImageReady = {
                        readyArtwork = url
                        // long：预取页也可能在自动轮播换页后才完成，必须把完成事件交给父层按首图 URL 过滤，避免首屏闸门永久等待。
                        onCurrentArtworkReady(url)
                    },
                )
                if (artworkReady) Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 18.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ArtworkTitle(
                        heroTitle, hero?.let(repository::logoUrl),
                        logoHeight = if (config.screenWidthDp > config.screenHeightDp) 64.dp else 108.dp,
                    )
                    val info = hero?.let { metadata ->
                        listOfNotNull(
                            metadata.communityRating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) },
                            metadata.productionYear?.toString(),
                            metadata.genres.take(3).joinToString(" / ").ifBlank { null },
                            metadata.officialRating?.takeIf { it.isNotBlank() },
                        ).joinToString("  ·  ")
                    }.orEmpty()
                    if (info.isNotEmpty()) {
                        Text(
                            info, Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    (hero?.overview?.takeIf { it.isNotBlank() } ?: item.overview)?.let {
                        Text(
                            it, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (items.size > 1) {
            val selectedIndex = carouselItemIndex(pager.currentPage, items.size)
            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(items.size) { index ->
                    val selected = index == selectedIndex
                    val width by animateDpAsState(if (selected) 15.dp else 5.dp, label = "resume-page")
                    Box(
                        Modifier.width(width).height(5.dp).clip(CircleShape).background(
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchRow(items: List<EmbyItem>, repository: EmbyRepository, onOpenDetail: (EmbyItem) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items, key = { it.id }) { item ->
            WatchCard(item, repository.previewImageUrl(item)) { onOpenDetail(item) }
        }
    }
}

@Composable
internal fun LibraryShortcut(
    library: EmbyItem,
    repository: EmbyRepository,
    accountId: String? = null,
    preview: List<EmbyItem> = emptyList(),
    onClick: () -> Unit,
) {
    val cover = repository.posterUrl(library, maxHeight = 300, accountId = accountId)
    // long：分库列表保留同名版本，快捷卡每部作品只取一张图，避免多版本占满拼图。
    val posters = if (cover == null) preview.asSequence()
        .mapNotNull { item ->
            repository.posterUrl(item, maxHeight = 200, accountId = accountId)?.let { url ->
                val title = item.name.trim().lowercase().ifEmpty { item.id }
                (title to item.productionYear) to url
            }
        }
        .distinctBy { (title, _) -> title }
        .map { (_, url) -> url }
        .distinct()
        .take(4)
        .toList() else emptyList()
    Column(
        Modifier.width(166.dp)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(9.dp))) {
            if (cover == null && posters.size >= 2) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    posters.forEach { url ->
                        LoadingArtwork(url, null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                    }
                }
                Box(Modifier.matchParentSize().drawWithCache {
                    val shade = Brush.verticalGradient(.42f to Color.Transparent, 1f to Color.Black.copy(alpha = .32f))
                    onDrawBehind { drawRect(shade) }
                })
            } else {
                MediaCover(library, cover ?: posters.firstOrNull(), Modifier.fillMaxSize())
            }
        }
        Text(
            library.name,
            modifier = Modifier.padding(top = 5.dp),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LibraryPreview(
    library: EmbyItem,
    repository: EmbyRepository,
    vm: BrowseViewModel,
    onOpenLibrary: () -> Unit,
    onOpenDetail: (EmbyItem) -> Unit,
) {
    val media by repository.mediaPreferences.collectAsStateWithLifecycle()
    val refresh = vm.refresh
    var retry by remember(library.id) { mutableIntStateOf(0) }
    LaunchedEffect(library.id, refresh, retry) {
        vm.loadPreview(repository, library, refresh, retry > 0)
    }
    val items = vm.previewItems(library.id)
    val failed = vm.previewFailed(library.id)
    // long：成功返回的空库继续保留入口卡片，省略没有可浏览内容的最新入库横排。
    if (items?.isEmpty() == true && !failed) return
    val posterWidth = 116.dp * media.posterSizeMultiplier
    val density = LocalDensity.current
    val titleLineHeight = with(density) { MaterialTheme.typography.bodyMedium.lineHeight.toDp() }
    val subtitleLineHeight = with(density) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }
    // long：首页首屏先展示媒体库再取预览，按最终两行标题和副标题的高度预留卡片轨道，避免海报返回后把下方内容推走。
    val previewTrackMinHeight = posterWidth / .68f + 7.dp + titleLineHeight * 2 + subtitleLineHeight
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        HomeHeading(library.name, onClick = onOpenLibrary)
        if (!items.isNullOrEmpty()) {
            LazyRow(
                modifier = Modifier.heightIn(min = previewTrackMinHeight),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(items, key = { it.id }) { item ->
                    PosterCard(
                        item, repository.posterUrl(item), { onOpenDetail(item) },
                        width = 116.dp * media.posterSizeMultiplier, catalog = true,
                        showRating = media.showPosterRating, hideUnplayedCount = media.hideUnplayedCount,
                    )
                }
            }
        } else if (!failed) {
            LibraryPreviewSkeleton(posterWidth, previewTrackMinHeight, titleLineHeight)
        } else {
            Box(
                Modifier.fillMaxWidth().heightIn(min = previewTrackMinHeight).padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "预览加载失败",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { retry++ }) { Text("重试") }
                }
            }
        }
    }
}

@Composable
private fun LibraryPreviewSkeleton(
    posterWidth: androidx.compose.ui.unit.Dp,
    trackMinHeight: androidx.compose.ui.unit.Dp,
    titleLineHeight: androidx.compose.ui.unit.Dp,
) {
    LazyRow(
        modifier = Modifier.heightIn(min = trackMinHeight),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(4) { index ->
            Column(Modifier.width(posterWidth).heightIn(min = trackMinHeight)) {
                ImageSkeleton(
                    Modifier.fillMaxWidth().aspectRatio(.68f).clip(RoundedCornerShape(12.dp)),
                )
                Spacer(Modifier.height(7.dp))
                Box(Modifier.fillMaxWidth().height(titleLineHeight * 2)) {
                    Column(
                        Modifier.align(Alignment.CenterStart),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        ImageSkeleton(
                            Modifier.fillMaxWidth(if (index % 2 == 0) .84f else .72f)
                                .height(11.dp).clip(CircleShape),
                        )
                        ImageSkeleton(
                            Modifier.fillMaxWidth(if (index % 2 == 0) .58f else .66f)
                                .height(11.dp).clip(CircleShape),
                        )
                    }
                }
                ImageSkeleton(
                    Modifier.fillMaxWidth(.48f).height(9.dp).clip(CircleShape),
                )
            }
        }
    }
}
