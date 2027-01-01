package com.yellowgm.emby.data

import com.yellowgm.emby.data.ServerRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

internal fun selectNextEpisode(currentItemId: String, episodes: List<EmbyItem>): EmbyItem? {
    val currentIndex = episodes.indexOfFirst { it.id == currentItemId }
    if (currentIndex >= 0) return episodes.getOrNull(currentIndex + 1)
    return episodes
        .filter { it.id != currentItemId }
        .sortedWith(compareBy<EmbyItem> { it.parentIndexNumber ?: Int.MAX_VALUE }.thenBy { it.indexNumber ?: Int.MAX_VALUE })
        .firstOrNull()
}

@Serializable
internal data class ItemsCacheKey(
    val serverUrl: String,
    val userId: String,
    val tokenFingerprint: String,
    val parentId: String?,
    val includeItemTypes: String?,
    val startIndex: Int,
    val limit: Int,
    val sortBy: String?,
    val sortOrder: String,
    val recursive: Boolean,
    val filters: String?,
    val facets: LibraryFacets = LibraryFacets(),
)

// long：首页独立接口与媒体库分页共用磁盘缓存容器，但必须按接口类别和账号隔离快照。
internal fun homeDataCacheKey(session: Session, name: String, limit: Int): ItemsCacheKey = ItemsCacheKey(
    serverUrl = session.serverUrl,
    userId = session.userId,
    // long：访问令牌可能在后台续期，首页响应仍属于同一服务器账号，不能因为令牌轮换丢失本地首屏缓存。
    tokenFingerprint = "account",
    parentId = null,
    includeItemTypes = "__HomeData__:$name",
    startIndex = 0,
    limit = limit,
    sortBy = null,
    sortOrder = "Ascending",
    recursive = false,
    filters = "__HomeData__:$name",
)

internal fun isLaterPageOfItemsQuery(candidate: ItemsCacheKey, refreshedFirstPage: ItemsCacheKey): Boolean =
    candidate.startIndex > 0 && refreshedFirstPage.startIndex == 0 && candidate.copy(startIndex = 0) == refreshedFirstPage

internal fun isCurrentItemsCacheGeneration(requestGeneration: Long, currentGeneration: Long): Boolean =
    requestGeneration == currentGeneration

internal fun String.sha256Fingerprint(): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(toByteArray()).joinToString("") { "%02x".format(it) }

// long：退出后没有活动账号时必须保持空会话，不能用保存列表中的第一项偷偷恢复登录。
internal fun startupAccount(accounts: List<StoredAccount>, activeId: String?): StoredAccount? =
    activeId?.let { id -> accounts.firstOrNull { it.id == id } }

internal fun isExpiredAccountToken(error: Throwable): Boolean =
    error is EmbyException && error.code in setOf(401, 403)

internal suspend fun verifyStoredRouteIdentity(
    api: EmbyApi,
    account: StoredAccount,
    route: ServerRoute?,
    info: PublicSystemInfo,
): String {
    val observed = checkNotNull(info.id?.takeIf(String::isNotBlank)) { "无法确认此地址的 Emby Server ID" }
    val expected = account.routeServerId ?: if (route == null) observed
    else checkNotNull(api.publicInfo(account.serverUrl, forRoute = true).id?.takeIf(String::isNotBlank)) {
        "无法确认主线路身份，请先连接主线路"
    }
    check(expected == observed) { "此地址对应另一台 Emby，请通过新增服务器连接" }
    return expected
}

internal suspend fun validateStoredRoute(
    api: EmbyApi,
    account: StoredAccount,
    routeId: String?,
    probed: PublicSystemInfo? = null,
): StoredAccount {
    val route = routeId?.let { id -> account.routes.first { it.id == id } }
    val address = route?.url ?: account.serverUrl
    val info = probed ?: api.publicInfo(address, forRoute = true)
    val serverId = verifyStoredRouteIdentity(api, account, route, info)
    val target = account.toSession().copy(serverUrl = address, serverId = serverId)
    // long：线路身份先确认属于原服务器，再验证 token 或发送保存密码，避免线路地址被改向其他 Emby 后泄漏凭据。
    val user = if (target.token.isEmpty()) null else try {
        api.currentUser(target, forRoute = true)
    } catch (error: EmbyException) {
        if (!isExpiredAccountToken(error)) throw error
        null
    }
    val (verifiedUser, token) = if (user != null) user to target.token else {
        check(account.password.isNotBlank()) { "线路可达，但该账号无法在此线路认证" }
        val auth = api.authenticate(address, account.userName, account.password, account.deviceId, forRoute = true)
        check(auth.accessToken.isNotBlank() && (auth.serverId == null || auth.serverId == serverId)) { "线路认证响应无效" }
        checkNotNull(auth.user) { "线路认证响应缺少用户信息" } to auth.accessToken
    }
    check(verifiedUser.id == account.userId) { "此线路返回了不同的账号身份" }
    return account.copy(
        activeRouteId = routeId,
        routes = account.routes.map { if (it.id == routeId) it.copy(verifiedServerId = serverId) else it },
        routeServerId = serverId,
        token = token,
        userName = verifiedUser.name ?: account.userName,
        serverName = info.serverName ?: account.serverName,
        serverVersion = info.version ?: account.serverVersion,
        serverId = serverId,
        avatarTag = verifiedUser.primaryImageTag?.takeIf(String::isNotBlank),
        lastUsedAt = System.currentTimeMillis(),
    )
}

internal fun imageSessionFor(accountId: String?, active: Session?, accounts: List<StoredAccount>): Session? {
    if (accountId == null) return active
    // long：聚合页的媒体 ID 只在来源服务器内有效。来源账号移除后显示占位图，不能借当前账号去查。
    return accounts.firstOrNull { it.id == accountId && it.token.isNotBlank() }?.toSession()
}

data class PersonWorkCategoryResult(
    val items: List<EmbyItem> = emptyList(),
    val failure: Exception? = null,
)

data class PersonWorks(
    val movies: PersonWorkCategoryResult,
    val series: PersonWorkCategoryResult,
    val episodes: PersonWorkCategoryResult,
)

class EmbyRepository(
    private val api: EmbyApi,
    private val store: SessionStore,
    private val scope: CoroutineScope,
    private val httpClient: okhttp3.OkHttpClient,
    private val sessionHolder: java.util.concurrent.atomic.AtomicReference<Session?>? = null,
    private val mediaDataCache: MediaLibraryDataCache,
) {
    private val aggregateFeedCache = AggregateFeedCache()
    internal val aggregateFeedRevision = aggregateFeedCache.revision
    private val releaseChecker = GitHubReleaseChecker(httpClient)
    private val homeLayouts = HomeLayoutPreferences(
        scope = scope,
        writeLocal = store::saveHomeLayout,
        readRemote = { api.displayPreferences(it) },
        writeRemote = { session, preferences -> api.saveDisplayPreferences(session, preferences) },
    )

    /** Shared OkHttp client so media downloads reuse the API connection pool. */
    fun streamClient(): okhttp3.OkHttpClient = httpClient.newBuilder()
        .addInterceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)
            if (request.url.encodedPath.contains("/videos/")) {
                // long：播放 URL 含 api_key，日志只保留结果码，避免令牌进入 logcat。
                android.util.Log.d("StreamHttp", safeHttpLog(request, response.code))
            }
            response
        }
        .build()

    internal suspend fun latestAppRelease(): GitHubRelease = releaseChecker.latest()

    /** Reserved for future first-run hints; the login form now starts empty on purpose. */
    data class Prefill(
        val serverInput: String = "",
        val username: String = "",
        val password: String = "",
    )

    private val _accounts = MutableStateFlow<List<StoredAccount>>(emptyList())
    val accounts: StateFlow<List<StoredAccount>> = _accounts.asStateFlow()

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session.asStateFlow()

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _startupFallbackAccount = MutableStateFlow<String?>(null)
    val startupFallbackAccount: StateFlow<String?> = _startupFallbackAccount.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _accountRecoveryAvailable = MutableStateFlow(false)
    val accountRecoveryAvailable: StateFlow<Boolean> = _accountRecoveryAvailable.asStateFlow()

    private val _autoTranscode = MutableStateFlow(false)
    val autoTranscode: StateFlow<Boolean> = _autoTranscode.asStateFlow()

    private val _prefill = MutableStateFlow(Prefill())
    val prefill: StateFlow<Prefill> = _prefill.asStateFlow()

    private val _playbackPrefs = MutableStateFlow(PlaybackPrefs())
    val playbackPrefs: StateFlow<PlaybackPrefs> = _playbackPrefs.asStateFlow()
    private val _mediaPreferences = MutableStateFlow(MediaPreferences())
    val mediaPreferences: StateFlow<MediaPreferences> = _mediaPreferences.asStateFlow()
    private val _favoritesRevision = MutableStateFlow(0L)
    val favoritesRevision: StateFlow<Long> = _favoritesRevision.asStateFlow()
    private val preferenceWrites = Mutex()
    private val accountWrites = Mutex()

    init {
        scope.launch {
            _mediaPreferences.value = runCatching { store.mediaPreferences() }.getOrDefault(MediaPreferences())
            // long：单条缓存读取会自行校验有效期，启动时不扫描整个缓存目录，避免账号恢复和首页首帧被磁盘维护阻塞。
            val stored = try {
                store.read()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _authError.value = error.message ?: "本地账号数据无法读取；原数据已保留，请重试"
                _accountRecoveryAvailable.value = error is AccountCipherException
                _ready.value = true
                return@launch
            }
            _autoTranscode.value = stored.autoTranscode
            _playbackPrefs.value = runCatching { store.playbackPrefs() }.getOrDefault(PlaybackPrefs())
            // Login form stays blank: no credentials are prefilled anywhere.
            _prefill.value = Prefill()
            _accounts.value = stored.accounts
            homeLayouts.restore(store.homeLayouts())
            val active = startupAccount(stored.accounts, stored.activeId)
            if (active != null) {
                if (active.routes.isNotEmpty() || active.routeFailoverEnabled) {
                    // long：有备用线路时先选出可用地址，避免首页在回退完成前向旧地址发出一批请求。
                    try {
                        val restored = restoreRouteAccount(active)
                        upsert(restored, active = true)
                        val restoredSession = restored.toSession()
                        publish(restoredSession)
                        warmHomeCacheBeforeReady(restoredSession)
                        if (restored.routeFailoverEnabled && restored.activeRouteId != null) {
                            _startupFallbackAccount.value = restored.id
                        }
                        scope.launch { ensureCapabilities(restored.toSession()) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        _authError.value = failure.message ?: "启动时无法连接服务器，请重试或手动选择线路"
                    }
                } else {
                    val restoredSession = active.toSession()
                    publish(restoredSession)
                    warmHomeCacheBeforeReady(restoredSession)
                    scope.launch { restoreSession(active) }
                }
            }
            _ready.value = true
        }
    }

    /** Validates a restored token and silently re-authenticates when it expired. */
    private suspend fun restoreSession(account: StoredAccount) {
        if (account.token.isBlank()) {
            signOutIfCurrent(account.id)
            return
        }
        val session = account.toSession()
        runCatching { api.currentUser(session) }
            .onSuccess { user ->
                val info = runCatching { api.publicInfo(session.serverUrl) }.getOrNull()
                if (_session.value != session) return@onSuccess
                val restored = accountWrites.withLock {
                    // long：启动验证可能晚于手动选线。提交时锁定账号快照，防止慢响应切回旧地址。
                    if (_session.value != session) return@withLock null
                    val latest = _accounts.value.firstOrNull { it.id == account.id } ?: return@withLock null
                    val refreshed = latest.copy(
                        userName = user.name ?: latest.userName,
                        avatarTag = user.primaryImageTag?.takeIf(String::isNotBlank),
                        serverName = info?.serverName ?: latest.serverName,
                        serverVersion = info?.version ?: latest.serverVersion,
                        serverId = latest.routeServerId ?: info?.id ?: latest.serverId,
                        lastUsedAt = System.currentTimeMillis(),
                    )
                    saveAccountSnapshot(refreshed, active = true)
                    refreshed.toSession().also(::publish)
                }
                restored?.let { ensureCapabilities(it) }
            }
            .onFailure { error ->
                // A slow request from an older session must not tear down a newer one that
                // the user just established (e.g. after re-login or switching accounts).
                if (error is CancellationException) throw error
                if (_session.value != session) return@onFailure
                if (error is EmbyException && (error.code == 401 || error.code == 403)) {
                    if (account.password.isNotBlank()) {
                        runCatching { api.authenticate(account.serverUrl, account.userName, account.password, account.deviceId) }
                            .onSuccess { auth ->
                                accountWrites.withLock {
                                    if (_session.value != session) return@withLock
                                    val latest = _accounts.value.firstOrNull { it.id == account.id } ?: return@withLock
                                    if (auth.accessToken.isBlank() || auth.user?.id != latest.userId) {
                                        signOutIfCurrent(account.id, "登录响应缺少有效的账号信息")
                                    } else {
                                        val refreshed = latest.copy(token = auth.accessToken,
                                            userName = auth.user.name ?: latest.userName,
                                            avatarTag = auth.user.primaryImageTag?.takeIf(String::isNotBlank),
                                            lastUsedAt = System.currentTimeMillis())
                                        saveAccountSnapshot(refreshed, active = true)
                                        publish(refreshed.toSession())
                                    }
                                }
                            }
                            .onFailure {
                                if (it is CancellationException) throw it
                                if (_session.value == session) signOutIfCurrent(account.id, "登录已过期，请重新输入密码")
                            }
                    } else {
                        signOutIfCurrent(account.id, "登录已过期，请重新输入密码")
                    }
                }
            }
    }

    private suspend fun signOutIfCurrent(accountId: String, message: String? = null) {
        if (currentAccountId() == accountId) {
            publish(null)
        }
        if (message != null) _authError.value = message
    }

    /** LAN discovery over Emby's UDP probe; empty list means nothing answered. */
    suspend fun discoverServers(): List<ServerDiscovery.DiscoveredServer> =
        ServerDiscovery.find()

    /** Layered connection report used by the login screen when a server is unreachable. */
    suspend fun diagnose(serverInput: String): String = api.diagnose(serverInput)

    /** Manual login: validates the server, authenticates and remembers the account. */
    suspend fun login(serverInput: String, username: String, password: String): Session =
        saveLogin(username, password) { probeServer(serverInput) }

    internal data class ServerProbe(val url: String, val info: PublicSystemInfo)

    internal suspend fun probeServer(serverInput: String): ServerProbe {
        val base = EmbyApi.normalizeBase(serverInput)
        require(base.isNotBlank()) { "请填写服务器地址" }
        val (url, info) = publicInfoWithLegacyFallback(base)
        return ServerProbe(url, info)
    }

    internal suspend fun saveLogin(
        probe: ServerProbe,
        username: String,
        password: String,
        alias: String? = null,
        editAccountId: String? = null,
    ): Session = saveLogin(username, password, alias, editAccountId) { probe }

    private suspend fun saveLogin(
        username: String,
        password: String,
        alias: String? = null,
        editAccountId: String? = null,
        probe: suspend () -> ServerProbe,
    ): Session {
        _busy.value = true
        _authError.value = null
        try {
            val (base, info) = probe()
            val editing = editAccountId?.let(::savedAccount)
            val savedServerId = editing?.routeServerId ?: editing?.serverId
            if (savedServerId != null && info.id != null) {
                require(savedServerId == info.id) { "该地址对应另一台服务器，请通过新增服务器连接" }
            }
            val deviceId = editing?.deviceId?.takeIf(String::isNotBlank) ?: store.deviceId()
            val auth = api.authenticate(base, username.trim(), password, deviceId)
            val user = auth.user ?: throw EmbyException(200, "登录响应缺少用户信息", base)
            check(auth.accessToken.isNotBlank()) { "登录响应缺少 AccessToken" }

            // long：重新连接保留入口、线路和偏好。不同用户有独立的聚合内容和历史，不能覆盖旧账号。
            val existing = editAccountId?.let(::savedAccount) ?: _accounts.value.firstOrNull {
                it.serverUrl == base && it.userId == user.id
            }
            require(existing == null || existing.userId == user.id) { "该用户名对应另一账号，请通过新增服务器连接" }
            val activate = editAccountId == null || currentAccountId() == editAccountId
            val account = StoredAccount(
                id = existing?.id ?: StoredAccount.idOf(base, user.id),
                serverUrl = base,
                serverName = info.serverName,
                serverVersion = info.version,
                serverId = info.id ?: existing?.serverId,
                userId = user.id,
                userName = user.name ?: username.trim(),
                password = password,
                token = auth.accessToken,
                deviceId = deviceId,
                lastUsedAt = if (activate) System.currentTimeMillis() else existing?.lastUsedAt ?: 0L,
            )
            val merged = account.copy(
                alias = alias?.trim() ?: existing?.alias.orEmpty(),
                routes = existing?.routes.orEmpty().filterNot { it.url == base },
                iconUrl = existing?.iconUrl,
                avatarTag = user.primaryImageTag?.takeIf(String::isNotBlank),
                hiddenFromAggregate = existing?.hiddenFromAggregate == true,
                allowStrmDirectLink = existing?.allowStrmDirectLink != false,
                disableEpisodePreload = existing?.disableEpisodePreload == true,
                routeServerId = info.id?.takeIf(String::isNotBlank) ?: existing?.routeServerId,
                routeFailoverEnabled = existing?.routeFailoverEnabled == true,
            )
            upsert(merged, active = activate)
            val session = merged.toSession()
            if (activate) publish(session)
            if (merged.avatarTag == null) scope.launch { refreshAccountAvatar(merged.id, session) }
            _accountRecoveryAvailable.value = false
            return session
        } catch (t: Throwable) {
            _authError.value = t.message
            throw t
        } finally {
            _busy.value = false
        }
    }

    private fun savedAccount(accountId: String): StoredAccount =
        checkNotNull(_accounts.value.firstOrNull { it.id == accountId }) { "此账号已移除" }

    internal suspend fun updateServerPreferences(accountId: String, transform: (StoredAccount) -> StoredAccount) {
        accountWrites.withLock { saveAccountSnapshot(transform(savedAccount(accountId)), active = false) }
    }

    internal suspend fun serverLibraryCounts(accountId: String): LibraryCounts =
        api.libraryCounts(savedAccount(accountId).toSession())

    internal suspend fun serverVersionCounts(accountId: String, seriesCount: Int): LibraryCounts {
        val session = savedAccount(accountId).toSession()
        val seen = hashSetOf<String>()
        var movies = 0
        var episodes = 0
        var offset = 0
        // long：列表中的 MediaSources 可能只含主版本。按需查详情，每批最多四个请求，给其他页面留出连接。
        do {
            val page = api.items(session, includeItemTypes = "Movie,Episode", recursive = true,
                startIndex = offset, limit = 100, fields = "", enableImages = false)
            if (page.items.isEmpty()) break
            val fresh = page.items.filter { seen.add(it.id) }
            if (fresh.isEmpty()) error("服务器没有返回下一页，无法统计全部版本")
            for (batch in fresh.chunked(4)) {
                val details = coroutineScope { batch.map { item ->
                    async { api.item(session, item.id, fields = "MediaSources") }
                }.awaitAll() }
                for (item in details) {
                    val count = item.mediaSources.size.coerceAtLeast(1)
                    if (item.type == "Movie") movies += count else if (item.type == "Episode") episodes += count
                }
            }
            offset += page.items.size
        } while (offset < page.totalRecordCount)
        return LibraryCounts(movies, seriesCount, episodes)
    }

    internal suspend fun serverWatchHistory(accountId: String, startIndex: Int): QueryResult =
        api.items(
            savedAccount(accountId).toSession(),
            includeItemTypes = "Movie,Episode,Video",
            startIndex = startIndex,
            limit = 30,
            sortBy = "DatePlayed",
            sortOrder = "Descending",
            recursive = true,
            filters = "IsPlayed",
            fields = "SeriesInfo,UserDataLastPlayedDate",
        )

    internal suspend fun changeServerPassword(accountId: String, current: String, replacement: String) {
        val account = savedAccount(accountId)
        val session = account.toSession()
        // long：部分 Emby 版本忽略 CurrentPw，先实际认证旧密码，再提交修改并同步本机加密凭据。
        val verified = api.authenticate(session.serverUrl, account.userName, current, account.deviceId)
        require(verified.user?.id == account.userId && verified.accessToken.isNotBlank()) { "旧密码验证失败" }
        api.updatePassword(session.copy(token = verified.accessToken), current, replacement)
        withContext(NonCancellable) {
            val latest = savedAccount(accountId)
            // long：有的服务器会在改密时废弃旧令牌，新凭据写盘后仍可走现有的自动重登。
            val refreshed = runCatching { api.authenticate(session.serverUrl, account.userName, replacement, account.deviceId) }
                .getOrNull()?.takeIf { it.user?.id == account.userId && it.accessToken.isNotBlank() }
            val updated = latest.copy(password = replacement, token = refreshed?.accessToken ?: verified.accessToken)
            val active = currentAccountId() == accountId
            upsert(updated, active = active)
            if (active) publish(updated.toSession())
        }
    }

    internal fun allowsEpisodePreload(session: Session): Boolean =
        _accounts.value.firstOrNull { it.id == accountIdForSession(session) }?.disableEpisodePreload != true

    /** Switches to another saved account, re-authenticating when its token is stale. */
    suspend fun switchTo(accountId: String) {
        val account = _accounts.value.firstOrNull { it.id == accountId } ?: return
        _busy.value = true
        _authError.value = null
        try {
            if (account.routes.isNotEmpty() || account.routeFailoverEnabled) {
                val restored = restoreRouteAccount(account)
                upsert(restored, active = true)
                publish(restored.toSession())
                return
            }
            var current = account
            if (current.token.isNotBlank()) {
                val session = current.toSession()
                val user = try {
                    api.currentUser(session)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // long：只有服务器明确拒绝令牌时才重登。超时、断网和 5xx 应原样反馈，不能额外发送密码。
                    if (!isExpiredAccountToken(error)) throw error
                    null
                }
                if (user != null) {
                    check(user.id == current.userId) { "服务器返回了不同的账号身份" }
                    upsert(current.copy(
                        avatarTag = user.primaryImageTag?.takeIf(String::isNotBlank),
                        lastUsedAt = System.currentTimeMillis(),
                    ), active = true)
                    publish(session)
                    return
                }
            }
            check(current.password.isNotBlank()) { "该账号没有保存密码，请重新输入" }
            val deviceId = current.deviceId.ifBlank { store.deviceId() }
            val info = runCatching { api.publicInfo(current.serverUrl) }.getOrNull()
            val auth = api.authenticate(current.serverUrl, current.userName, current.password, deviceId)
            val user = auth.user ?: throw EmbyException(200, "登录响应缺少用户信息", current.serverUrl)
            check(auth.accessToken.isNotBlank()) { "登录响应缺少 AccessToken" }
            check(user.id == current.userId) { "登录响应对应另一账号，请通过新增服务器连接" }
            current = current.copy(
                token = auth.accessToken,
                deviceId = deviceId,
                serverName = info?.serverName ?: current.serverName,
                serverVersion = info?.version ?: current.serverVersion,
                serverId = info?.id ?: current.serverId,
                userName = user.name ?: current.userName,
                avatarTag = user.primaryImageTag?.takeIf(String::isNotBlank),
                lastUsedAt = System.currentTimeMillis(),
            )
            upsert(current, active = true)
            publish(current.toSession())
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            _authError.value = t.message
        } finally {
            _busy.value = false
        }
    }

    /** Signs out of the current account but keeps it saved for later switching. */
    suspend fun signOut() {
        publish(null)
        // long：退出是会话边界，等待活动账号清除落盘后再返回，避免进程立刻结束时下次启动又恢复旧账号。
        store.setActiveId(null)
    }

    suspend fun recoverLocalAccounts() {
        store.clearAccountsForRecovery()
        _accounts.value = emptyList()
        publish(null)
        _authError.value = null
        _accountRecoveryAvailable.value = false
    }

    /** Renames the account with a custom label; blank clears it back to the user name. */
    suspend fun renameAccount(accountId: String, alias: String) {
        val list = _accounts.value.map {
            if (it.id == accountId) it.copy(alias = alias.trim()) else it
        }
        store.saveAccounts(list, activeAccountId())
        _accounts.value = list
    }

    private fun accountIdForSession(session: Session): String =
        _accounts.value.firstOrNull { account ->
            account.userId == session.userId &&
                (account.serverUrl == session.serverUrl || account.routes.any { it.url == session.serverUrl })
        }?.id ?: StoredAccount.idOf(session.serverUrl, session.userId)

    fun currentAccountId(): String? = _session.value?.let(::accountIdForSession)

    internal fun homeLibraryLayout(accountId: String) = store.homeLibraryLayout(accountId)

    internal suspend fun saveHomeLibraryLayout(accountId: String, layout: HomeLibraryLayout) =
        store.saveHomeLibraryLayout(accountId, layout)

    /** Mirrors the active session into the API layer so identity headers can be injected. */
    private fun publish(session: Session?) {
        _session.value = session
        sessionHolder?.set(session)
    }

    private fun activeAccountId(): String? = currentAccountId()

    suspend fun removeAccount(accountId: String) {
        val remaining = _accounts.value.filterNot { it.id == accountId }
        val currentId = currentAccountId()
        val activeId = if (currentId == accountId) null else currentId
        store.saveAccounts(remaining, activeId)
        _accounts.value = remaining
        aggregateFeedCache.removeAccount(accountId)
        if (currentId == accountId) publish(null)
    }

    // long：账号切换交给当前页面的协程，用户离开聚合页后，迟到的响应不能再打开详情。
    internal suspend fun activateForOpen(accountId: String): Boolean {
        if (currentAccountId() != accountId) switchTo(accountId)
        return currentAccountId() == accountId
    }

    internal suspend fun restoreDetailAccount(accountId: String): Boolean {
        if (currentAccountId() == accountId) return true
        val account = _accounts.value.firstOrNull { it.id == accountId && it.token.isNotBlank() } ?: return false
        // long：返回原详情只恢复原账号的已保存会话，即使原服务器暂时断线也不能沿用另一服的身份。
        store.setActiveId(accountId)
        publish(account.toSession())
        return true
    }

    internal suspend fun crossServerMovies(originId: String, sourceId: String, item: EmbyItem): List<CrossServerMovie> {
        val origin = savedAccount(originId)
        val source = savedAccount(sourceId)
        if (!source.isCrossServerSource(origin)) return emptyList()
        check(source.token.isNotBlank()) { "请重新登录此服务器" }
        val sourceSession = source.toSession()
        val isEpisode = item.type == "Episode"
        val titleItem = if (isEpisode) {
            val seriesId = item.seriesId?.takeIf(String::isNotBlank) ?: return emptyList()
            api.item(origin.toSession(), seriesId, fields = "ProviderIds,ProductionYear", bounded = true)
        } else item
        val itemType = if (isEpisode) "Series" else "Movie"
        val ids = movieProviderIds(titleItem)
        val exact = if (ids.isEmpty()) emptyList() else {
            api.matchingTitles(sourceSession, providerIds = ids, itemType = itemType)
        }
        val matches = resolveCrossServerCandidates(titleItem, exact) {
            titleItem.name.trim().takeIf(String::isNotEmpty)
                ?.let { api.matchingTitles(sourceSession, title = it, itemType = itemType) }.orEmpty()
        }
        return coroutineScope {
            matches.map { (movie, verified) ->
                async {
                    val playable = if (isEpisode) {
                        findMatchingEpisode(sourceSession, movie.id, item) ?: return@async null
                    } else movie
                    val detailed = try {
                        // long：条目列表可能只带一个版本，用详情里的媒体源补齐同一条目的可用分辨率。
                        api.item(sourceSession, playable.id, "MediaSources,MediaStreams", bounded = true)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        playable
                    }
                    val streams = detailed.mediaSources.mapNotNull { it.video }
                        .ifEmpty { detailed.mediaStreams.filter { it.type == "Video" } }
                    CrossServerMovie(playable, verified, crossServerQualityLabels(streams))
                }
            }.awaitAll().filterNotNull()
        }
    }

    private suspend fun findMatchingEpisode(session: Session, seriesId: String, origin: EmbyItem): EmbyItem? {
        val seasonNumber = origin.parentIndexNumber ?: return null
        val episodeNumber = origin.indexNumber ?: return null
        // long：跨服 ID 不共享。先确认剧，再按季集号定位，不能用单集标题匹配。
        val season = api.seasons(session, seriesId, bounded = true).firstOrNull { it.indexNumber == seasonNumber } ?: return null
        var offset = 0
        while (true) {
            val page = api.episodes(session, seriesId, offset, limit = 100, seasonId = season.id, bounded = true)
            page.items.firstOrNull {
                it.type == "Episode" && it.parentIndexNumber == seasonNumber && it.indexNumber == episodeNumber
            }?.let { return it }
            offset += page.items.size
            if (page.items.isEmpty() || page.totalRecordCount <= offset) return null
        }
    }

    /** Adds an alternative route only after reachability and authentication have both succeeded. */
    suspend fun addRoute(accountId: String, name: String, url: String) {
        val input = EmbyApi.normalizeBase(url).toHttpUrlOrNull()
        require(input != null && input.username.isEmpty() && input.password.isEmpty() &&
            input.query == null && input.fragment == null) { "请填写有效的线路地址" }
        val account = savedAccount(accountId)
        _busy.value = true
        try {
            val (effectiveUrl, info) = publicInfoWithLegacyFallback(input.toString().trimEnd('/'), forRoute = true)
            require(effectiveUrl != account.serverUrl && account.routes.none { it.url == effectiveUrl }) { "此线路地址已保存" }
            val route = ServerRoute(
                id = UUID.randomUUID().toString(),
                name = name.ifBlank { "线路 ${account.routes.size + 1}" },
                url = effectiveUrl,
            )
            val validated = validateRoute(account.copy(routes = account.routes + route), route.id, info)
            upsert(validated, active = true)
            publish(validated.toSession())
        } finally {
            _busy.value = false
        }
    }

    suspend fun removeRoute(accountId: String, routeId: String) {
        val account = _accounts.value.firstOrNull { it.id == accountId } ?: return
        val isCurrentAccount = currentAccountId() == account.id
        val current = if (isCurrentAccount && account.effectiveUrl == account.routes.firstOrNull { it.id == routeId }?.url) {
            validateRoute(account, null)
        } else account
        val updated = current.copy(
            routes = current.routes.filterNot { it.id == routeId },
            activeRouteId = account.activeRouteId?.takeIf { it != routeId },
        )
        upsert(updated, active = isCurrentAccount)
        if (isCurrentAccount) {
            publish(updated.toSession())
        }
    }

    /** Switches the active account between its configured routes and re-authenticates. */
    suspend fun selectRoute(accountId: String, routeId: String?) {
        val account = _accounts.value.firstOrNull { it.id == accountId } ?: return
        _busy.value = true
        _authError.value = null
        try {
            val validated = validateRoute(account, routeId)
            upsert(validated, active = true)
            publish(validated.toSession())
            _startupFallbackAccount.value = null
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            _authError.value = error.message ?: "线路验证失败"
        } finally {
            _busy.value = false
        }
    }

    suspend fun setRouteFailover(accountId: String, enabled: Boolean) {
        updateServerPreferences(accountId) { it.copy(routeFailoverEnabled = enabled) }
    }

    suspend fun moveRoute(accountId: String, routeId: String, step: Int) {
        updateServerPreferences(accountId) { account ->
            val routes = account.routes.toMutableList()
            val from = routes.indexOfFirst { it.id == routeId }
            val to = from + step
            if (from >= 0 && to in routes.indices) routes.add(to, routes.removeAt(from))
            account.copy(routes = routes)
        }
    }

    data class RouteProbe(val latencyMs: Long? = null, val message: String? = null)

    suspend fun testRoute(accountId: String, routeId: String?): RouteProbe {
        val started = System.nanoTime()
        return try {
            val account = savedAccount(accountId)
            val route = routeId?.let { id -> account.routes.first { it.id == id } }
            val info = api.publicInfo(route?.url ?: account.serverUrl, forRoute = true)
            val latency = (System.nanoTime() - started) / 1_000_000L
            verifyStoredRouteIdentity(api, account, route, info)
            RouteProbe(latency)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: InterruptedIOException) {
            RouteProbe(message = "连接超时")
        } catch (failure: IllegalStateException) {
            RouteProbe(message = failure.message ?: "无法确认线路身份")
        } catch (_: Exception) {
            RouteProbe(message = "线路不可达")
        }
    }

    private suspend fun restoreRouteAccount(account: StoredAccount): StoredAccount {
        val routeIds = if (account.routeFailoverEnabled) listOf(null) + account.routes.map { it.id }
            else listOf(account.activeRouteId)
        var current = account
        return when (val result = firstSuccessfulRoute(routeIds) { routeId ->
                val route = routeId?.let { id -> current.routes.first { it.id == id } }
                val info = api.publicInfo(route?.url ?: current.serverUrl, forRoute = true)
                if (route == null) {
                    // long：旧账号的备用线路可能覆盖过 serverId。只有主地址的公开身份能建立迁移基线。
                    val id = verifyStoredRouteIdentity(api, current, null, info)
                    current = current.copy(routeServerId = id)
                }
                validateRoute(current, routeId, info)
            }) {
            is RouteAttemptResult.Connected -> result.value
            is RouteAttemptResult.Exhausted -> {
                val message = if (account.routeFailoverEnabled) "没有可用线路，请重试或手动选择线路"
                    else "无法连接当前线路，请重试或手动选择线路"
                error(if (result.lastFailure is IllegalStateException) "$message · ${result.lastFailure.message}" else message)
            }
        }
    }

    private suspend fun validateRoute(account: StoredAccount, routeId: String?, probed: PublicSystemInfo? = null): StoredAccount {
        return validateStoredRoute(api, account, routeId, probed)
    }

    private suspend fun refreshAccountAvatar(accountId: String, session: Session) {
        val user = try {
            api.currentUser(session)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return
        }
        if (user.id != session.userId) return
        accountWrites.withLock {
            val latest = _accounts.value.firstOrNull { it.id == accountId } ?: return@withLock
            if (latest.token != session.token) return@withLock
            // long：登录接口可能省略头像 tag，补取用户详情时只更新同一令牌对应的账号快照。
            saveAccountSnapshot(latest.copy(avatarTag = user.primaryImageTag?.takeIf(String::isNotBlank)), active = false)
        }
    }

    private suspend fun publicInfoWithLegacyFallback(base: String, forRoute: Boolean = false): Pair<String, PublicSystemInfo> {
        return try {
            base to api.publicInfo(base, forRoute)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val prefixed = legacyEndpointFallback(base, error) ?: throw error
            prefixed to api.publicInfo(prefixed, forRoute)
        }
    }

    /** Applies a preference change and persists every field. */
    suspend fun updatePlaybackPrefs(transform: (PlaybackPrefs) -> PlaybackPrefs) {
        preferenceWrites.withLock {
            val next = transform(_playbackPrefs.value)
            store.savePlaybackPrefs(next)
            _playbackPrefs.value = next
        }
    }

    fun updateMediaPreferences(transform: (MediaPreferences) -> MediaPreferences) {
        scope.launch {
            preferenceWrites.withLock {
                val previous = _mediaPreferences.value
                val next = transform(_mediaPreferences.value)
                store.saveMediaPreferences(next)
                _mediaPreferences.value = next
                if (previous.dataCacheTtlDays != next.dataCacheTtlDays) {
                    mediaDataCache.removeExpired(next.dataCacheTtlDays)
                }
            }
        }
    }

    suspend fun libraryView(accountId: String, libraryId: String): LibraryViewPreference? =
        if (_mediaPreferences.value.rememberLibraryView) store.libraryView(accountId, libraryId) else null

    fun saveLibraryView(accountId: String, libraryId: String, value: LibraryViewPreference) {
        scope.launch {
            preferenceWrites.withLock {
                if (_mediaPreferences.value.rememberLibraryView) store.saveLibraryView(accountId, libraryId, value)
            }
        }
    }

    fun searchHistory(accountId: String) = store.searchHistory(accountId)

    fun recordSearch(accountId: String, query: String) {
        scope.launch { preferenceWrites.withLock { store.recordSearch(accountId, query) } }
    }

    fun clearSearchHistory(accountId: String) {
        scope.launch { preferenceWrites.withLock { store.clearSearchHistory(accountId) } }
    }

    suspend fun setAutoTranscode(enabled: Boolean) {
        _autoTranscode.value = enabled
        store.setAutoTranscode(enabled)
    }

    fun clearAuthError() {
        _authError.value = null
    }

    private suspend fun upsert(account: StoredAccount, active: Boolean) {
        accountWrites.withLock { saveAccountSnapshot(account, active) }
    }

    private suspend fun saveAccountSnapshot(account: StoredAccount, active: Boolean) {
        // 更新非当前账号线路时仍保留当前会话对应的 ID，避免重启后恢复到错误账号。
        val currentId = currentAccountId()
        val list = _accounts.value.filterNot { it.id == account.id } + account
        val sorted = list.sortedByDescending { it.lastUsedAt }
        store.saveAccounts(sorted, if (active) account.id else currentId)
        // long：磁盘事务成功后再发布新账号列表，解密/加密失败时界面保留原状态。
        _accounts.value = sorted
    }

    suspend fun views(
        session: Session = requireSession(),
        onCachedResult: (List<EmbyItem>) -> Unit = {},
    ): List<EmbyItem> = cachedHomeQuery(session, "views", limit = 0, onCachedResult = { onCachedResult(it.items) }) {
        api.views(session)
    }.items

    private val dailyRecommendationCache = DailyRecommendationCache()

    suspend fun homeCarousel(
        session: Session,
        source: HomeCarouselSource,
        forceRefresh: Boolean = false,
        onCachedResult: (List<EmbyItem>) -> Unit = {},
    ): List<EmbyItem> = cachedHomeQuery(
        session,
        name = "carousel:${source.name}",
        limit = 5,
        forceRefresh = forceRefresh,
        returnCachedResult = true,
        onCachedResult = { onCachedResult(it.items) },
    ) {
        val items = if (source == HomeCarouselSource.RANDOM_UNWATCHED) {
            dailyRecommendationCache.load(session) { api.carouselPool(session, source).items }
        } else {
            selectHomeRecommendations(api.carouselPool(session, source).items, source)
        }
        QueryResult(items = items, totalRecordCount = items.size)
    }.items

    private suspend fun warmHomeCacheBeforeReady(session: Session) {
        val mediaPrefs = _mediaPreferences.value
        if (!mediaPrefs.dataCacheEnabled) return
        // long：首页首帧前只恢复本地核心响应，不发起网络请求。导航树创建后可直接回调续播、媒体库、接下来看和轮播缓存。
        withTimeoutOrNull(700L) {
            val core = listOf(
                "views" to 0,
                "resume" to 50,
                "next-up" to 30,
                "carousel:${mediaPrefs.homeCarouselSource.name}" to 5,
            )
            coroutineScope {
                core.map { (name, limit) ->
                    async { warmCachedHomeQuery(session, name, limit) }
                }.awaitAll()
            }
        }
    }

    private suspend fun warmCachedHomeQuery(session: Session, name: String, limit: Int): QueryResult? {
        val key = homeDataCacheKey(session, name, limit)
        val requestGeneration = itemsCacheGeneration.get()
        val cached = runCatching {
            mediaDataCache.read(key, _mediaPreferences.value.dataCacheTtlDays, allowExpired = false)
                ?: mediaDataCache.readHome(key, _mediaPreferences.value.dataCacheTtlDays, allowExpired = false)
        }.getOrNull() ?: return null
        // long：首页首帧预热也要服从收藏、观看状态变更的失效世代，不能把在途旧磁盘读取重新放回内存。
        if (!isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get()) ||
            cached.savedAtMs <= itemsCacheInvalidatedAtMs.get()
        ) return null
        cacheItemsResult(key, cached.result, cached.savedAtMs, System.currentTimeMillis(), requestGeneration)
        return cached.result
    }

    suspend fun libraryPreview(
        libraryId: String,
        session: Session = requireSession(),
        onCachedResult: (List<EmbyItem>) -> Unit = {},
    ): List<EmbyItem> = cachedHomeQuery(
        session,
        name = "latest:$libraryId",
        limit = 20,
        onCachedResult = { onCachedResult(it.items) },
    ) {
        val items = api.latest(session, libraryId).distinctBy { it.id }
        QueryResult(items = items, totalRecordCount = items.size)
    }.items

    private class ItemsCacheEntry(
        val result: QueryResult,
        val createdAtMs: Long = System.currentTimeMillis(),
        @Volatile var lastAccessedAtMs: Long = createdAtMs,
    )

    /** Short-lived list cache so browsing back and forth does not re-query the server. */
    private val itemsCache = ConcurrentHashMap<ItemsCacheKey, ItemsCacheEntry>()
    private val itemsCacheLock = Any()
    private val itemsCacheGeneration = AtomicLong()
    private val itemsCacheInvalidatedAtMs = AtomicLong(Long.MIN_VALUE)

    // long：首页和聚合摘要接口不经过 items() 分页入口，仍按同一开关和有效期先回调快照，再请求服务器更新。
    private suspend fun cachedHomeQuery(
        session: Session,
        name: String,
        limit: Int,
        onCachedResult: (QueryResult) -> Unit = {},
        forceRefresh: Boolean = false,
        returnCachedResult: Boolean = false,
        fetch: suspend () -> QueryResult,
    ): QueryResult {
        val key = homeDataCacheKey(session, name, limit)
        val requestGeneration = itemsCacheGeneration.get()
        val mediaPrefs = _mediaPreferences.value
        if (mediaPrefs.dataCacheEnabled && !forceRefresh) {
            val nowMs = System.currentTimeMillis()
            val memoryCached = itemsCache[key]
            val memoryIsFresh = memoryCached != null &&
                !mediaCacheEntryExpired(memoryCached.createdAtMs, nowMs, mediaPrefs.dataCacheTtlDays)
            if (memoryCached != null && memoryIsFresh &&
                isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())
            ) {
                memoryCached.lastAccessedAtMs = nowMs
                onCachedResult(memoryCached.result)
                // long：先把内存快照交给首页绘制，再异步完成访问时间更新，避免磁盘写入拖慢缓存首帧。
                mediaDataCache.touch(key, nowMs)
                // long：热轮播池按 Hills 的响应缓存策略直接复用，避免每次冷启动都重新随机请求。
                if (returnCachedResult &&
                    isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())
                ) return memoryCached.result
            } else {
                if (memoryCached != null) itemsCache.remove(key, memoryCached)
                val diskCached = mediaDataCache.read(key, mediaPrefs.dataCacheTtlDays, allowExpired = false)
                    ?: mediaDataCache.readHome(key, mediaPrefs.dataCacheTtlDays, allowExpired = false)
                if (diskCached != null &&
                    isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get()) &&
                    diskCached.savedAtMs > itemsCacheInvalidatedAtMs.get()
                ) {
                    cacheItemsResult(key, diskCached.result, diskCached.savedAtMs, nowMs, requestGeneration)
                    onCachedResult(diskCached.result)
                    if (returnCachedResult &&
                        isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())
                    ) return diskCached.result
                }
            }
        }

        val result = fetch()
        if (isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())) {
            cacheItemsResult(key, result, requestGeneration = requestGeneration)
            mediaDataCache.write(key, result) {
                isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())
            }
        }
        return result
    }

    suspend fun items(
        parentId: String?,
        includeItemTypes: String? = null,
        startIndex: Int = 0,
        limit: Int = PAGE_SIZE,
        sortBy: String? = "SortName",
        sortOrder: String = "Ascending",
        recursive: Boolean = false,
        forceRefresh: Boolean = false,
        filters: String? = null,
        facets: LibraryFacets = LibraryFacets(),
        session: Session = requireSession(),
        onCachedResult: (QueryResult) -> Unit = {},
    ): QueryResult {
        // long：不同账号可能拥有相同媒体库 ID；分页、排序、筛选不同的结果也不能共用缓存。
        val key = ItemsCacheKey(
            serverUrl = session.serverUrl,
            userId = session.userId,
            tokenFingerprint = session.token.sha256Fingerprint(),
            parentId = parentId,
            includeItemTypes = includeItemTypes,
            startIndex = startIndex,
            limit = limit,
            sortBy = sortBy,
            sortOrder = sortOrder,
            recursive = recursive,
            filters = filters,
            facets = facets,
        )
        val requestGeneration = if (forceRefresh && startIndex == 0) {
            // long：刷新首屏时淘汰旧尾页，并阻止此前仍在途的分页响应重新写回旧缓存。
            synchronized(itemsCacheLock) {
                itemsCacheGeneration.incrementAndGet().also {
                    itemsCache.keys.filter { cached -> isLaterPageOfItemsQuery(cached, key) }.forEach(itemsCache::remove)
                }
            }
        } else {
            itemsCacheGeneration.get()
        }
        val mediaPrefs = _mediaPreferences.value
        if (forceRefresh && startIndex == 0) {
            mediaDataCache.invalidateLaterPages(key)
        }
        if (mediaPrefs.dataCacheEnabled) {
            val nowMs = System.currentTimeMillis()
            val memoryCached = itemsCache[key]
            val memoryIsFresh = memoryCached != null &&
                !mediaCacheEntryExpired(memoryCached.createdAtMs, nowMs, mediaPrefs.dataCacheTtlDays)
            if (memoryCached != null && memoryIsFresh &&
                isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())
            ) {
                val cached = memoryCached
                cached.lastAccessedAtMs = nowMs
                if (startIndex > 0 && !forceRefresh &&
                    isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())
                ) return cached.result
                // long：首屏命中缓存后仍继续向服务器复核，缓存只负责先填充界面以减少等待感。
                onCachedResult(cached.result)
                // long：访问时间维护放在首屏回调之后，避免缓存文件操作阻塞网格首帧。
                mediaDataCache.touch(key, nowMs)
            } else {
                if (memoryCached != null) itemsCache.remove(key, memoryCached)
                val cached = mediaDataCache.read(key, mediaPrefs.dataCacheTtlDays, allowExpired = false)
                if (cached != null &&
                    isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get()) &&
                    cached.savedAtMs > itemsCacheInvalidatedAtMs.get()
                ) {
                    cacheItemsResult(key, cached.result, cached.savedAtMs, nowMs, requestGeneration)
                    if (startIndex > 0 && !forceRefresh &&
                        isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())
                    ) return cached.result
                    onCachedResult(cached.result)
                }
            }
        }
        val result = api.items(
            session = session,
            parentId = parentId,
            includeItemTypes = includeItemTypes,
            startIndex = startIndex,
            limit = limit,
            sortBy = sortBy,
            sortOrder = sortOrder,
            recursive = recursive,
            filters = filters,
            facets = facets,
        )
        if (isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())) {
            cacheItemsResult(key, result, requestGeneration = requestGeneration)
            mediaDataCache.write(key, result) {
                isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())
            }
        }
        return result
    }

    private fun cacheItemsResult(
        key: ItemsCacheKey,
        result: QueryResult,
        createdAtMs: Long = System.currentTimeMillis(),
        lastAccessedAtMs: Long = System.currentTimeMillis(),
        requestGeneration: Long? = null,
    ) {
        synchronized(itemsCacheLock) {
            if (requestGeneration != null &&
                !isCurrentItemsCacheGeneration(requestGeneration, itemsCacheGeneration.get())
            ) return
            // long：收藏或观看状态更新后，同毫秒完成的新请求也必须越过失效边界才能进入内存缓存。
            val validCreatedAt = maxOf(createdAtMs, itemsCacheInvalidatedAtMs.get() + 1L)
            itemsCache[key] = ItemsCacheEntry(result, validCreatedAt, maxOf(lastAccessedAtMs, validCreatedAt))
            // long：网格分页与筛选会生成许多查询键，内存层保持固定数量并按最近访问时间淘汰。
            if (itemsCache.size > ITEMS_MEMORY_CACHE_MAX_ENTRIES) {
                itemsCache.entries.sortedBy { it.value.lastAccessedAtMs }
                    .take(itemsCache.size - ITEMS_MEMORY_CACHE_MAX_ENTRIES)
                    .forEach { itemsCache.remove(it.key, it.value) }
            }
        }
    }

    suspend fun allItems(
        parentId: String,
        session: Session = requireSession(),
        limit: Int = 300,
        sortBy: String? = "SortName",
        sortOrder: String = "Ascending",
    ): List<EmbyItem> = collectItemPages(limit) { startIndex, pageLimit ->
        items(
            parentId = parentId,
            startIndex = startIndex,
            limit = pageLimit,
            sortBy = sortBy,
            sortOrder = sortOrder,
            session = session,
        )
    }

    suspend fun libraryFacet(libraryId: String, includeItemTypes: String?, facet: LibraryFacet): List<EmbyItem> =
        api.libraryFacet(requireSession(), libraryId, includeItemTypes, facet)

    /** Drops cached lists, e.g. after marking something played or favourited. */
    fun invalidateItemsCache() {
        val invalidatedAt = synchronized(itemsCacheLock) {
            itemsCacheGeneration.incrementAndGet()
            // long：磁盘快照与失效操作可能落在同一毫秒，推进一个单调边界避免旧快照重新回填。
            val boundary = itemsCacheInvalidatedAtMs.updateAndGet { previous -> maxOf(previous, System.currentTimeMillis() + 1L) }
            mediaDataCache.noteInvalidated(boundary)
            itemsCache.clear()
            // long：保留在详情页下方的收藏页也需同步播放、已看、收藏和媒体管理操作后的卡片状态。
            _favoritesRevision.update { it + 1 }
            boundary
        }
        // long：服务端标记变化只让旧列表退出快速展示范围，物理删除留给设置页的独立清空按钮。
        scope.launch { mediaDataCache.markInvalidated(invalidatedAt) }
    }

    suspend fun mediaDataCacheSizeBytes(): Long = mediaDataCache.sizeBytes()

    suspend fun clearMediaDataCache() {
        synchronized(itemsCacheLock) {
            itemsCacheGeneration.incrementAndGet()
            itemsCacheInvalidatedAtMs.updateAndGet { previous -> maxOf(previous, System.currentTimeMillis() + 1L) }
            itemsCache.clear()
        }
        mediaDataCache.clear()
        aggregateFeedCache.clear()
        dailyRecommendationCache.clear()
    }

    private fun invalidateAggregateFeeds(accountId: String, vararg feeds: Feed) {
        // long：按来源账号与分段失效，既刷新聚合快照，也让进行中的旧响应失去写缓存资格。
        aggregateFeedCache.invalidate(accountId, feeds.toSet())
    }

    internal val itemManagement = ItemManagement(api) { owner ->
        invalidateItemsCache()
        invalidateAggregateFeeds(accountIdForSession(owner), *Feed.entries.toTypedArray())
    }

    internal fun handoffStream(owner: Session, item: EmbyItem, source: MediaSource): String {
        require(!source.id.isNullOrBlank() && item.mediaSources.any { it.id == source.id }) { "这个播放版本已不可用" }
        // long：外部接收端自行读取原始流，不建立由本机播放器负责释放的转码会话。
        return api.directStreamUrl(owner, item.id, source.id, playSessionId = null, etag = source.etag)
    }

    /**
     * Resume points left in the credits make the player start on a black screen; treat
     * anything past 95% as "start over" unless a skip-intro position is known.
     */
    private fun resumeStartMs(resumeTicks: Long, durationMs: Long): Long {
        val resumeMs = ticksToMs(resumeTicks)
        if (resumeMs <= 0 || durationMs <= 0) return resumeMs.coerceAtLeast(0)
        return if (resumeMs > durationMs * 0.95) 0 else resumeMs
    }

    suspend fun resume(
        limit: Int = 50,
        session: Session = requireSession(),
        onCachedResult: (QueryResult) -> Unit = {},
    ): QueryResult = cachedHomeQuery(session, "resume", limit, onCachedResult) { api.resume(session, limit) }

    suspend fun nextUp(
        limit: Int = 30,
        session: Session = requireSession(),
        onCachedResult: (QueryResult) -> Unit = {},
    ): QueryResult = cachedHomeQuery(session, "next-up", limit, onCachedResult) { api.nextUp(session, limit) }

    /** Primary image for a person (cast avatar). */
    fun personImageUrl(
        personId: String,
        tag: String?,
        maxHeight: Int = 240,
        maxWidth: Int? = null,
        quality: Int? = null,
    ): String? {
        val session = _session.value ?: return null
        val target = session.serverUrl.toHttpUrlOrNull()?.newBuilder()
            ?: return null
        target.addPathSegment("Items")
            .addPathSegment(personId)
            .addPathSegment("Images")
            .addPathSegment("Primary")
        maxWidth?.let { target.addQueryParameter("maxWidth", it.toString()) }
        target.addQueryParameter("maxHeight", maxHeight.toString())
        target.addQueryParameter("quality", (quality ?: _mediaPreferences.value.imageQuality.serverValue).toString())
        target.addQueryParameter("api_key", session.token)
        tag?.takeIf(String::isNotBlank)?.let { target.addQueryParameter("tag", it) }
        return target.build().toString()
    }

    /** 首页区块偏好按账号保存在本机，并同步到 DisplayPreferences CustomPrefs。 */
    @Serializable
    data class HomeLayout(
        val showResume: Boolean = true,
        val showNextUp: Boolean = true,
        val showLibraries: Boolean = true,
        val showLatest: Boolean = true,
    ) {
        fun encode(): String = listOf(
            "resume=" to showResume,
            "nextup=" to showNextUp,
            "libraries=" to showLibraries,
            "latest=" to showLatest,
        ).joinToString("|") { (key, on) -> "$key${if (on) 1 else 0}" }

        companion object {
            private const val KEY = "homeSections"

            fun decode(raw: String?): HomeLayout {
                if (raw.isNullOrBlank()) return HomeLayout()
                var resume = true
                var nextUp = true
                var libraries = true
                var latest = true
                raw.split("|").forEach { entry ->
                    val key = entry.substringBefore("=")
                    val on = entry.substringAfter("=", "").startsWith("1")
                    when (key) {
                        "resume" -> resume = on
                        "nextup" -> nextUp = on
                        "libraries" -> libraries = on
                        "latest" -> latest = on
                    }
                }
                return HomeLayout(resume, nextUp, libraries, latest)
            }

            fun keyName(): String = KEY
        }
    }

    suspend fun thumbnailSet(session: Session, plan: PlaybackPlan): ThumbnailSet =
        api.thumbnailSet(session, plan.itemId, plan.mediaSourceId)

    fun thumbnailUrl(session: Session, plan: PlaybackPlan, frame: ThumbnailFrame): String =
        api.thumbnailUrl(session, plan.itemId, plan.mediaSourceId, frame)

    suspend fun homeLayout(): HomeLayout {
        val session = _session.value ?: return HomeLayout()
        return homeLayouts.load(accountIdForSession(session), session)
    }

    internal fun homeLayoutState(accountId: String?): StateFlow<HomeLayout> = homeLayouts.state(accountId)

    internal fun updateHomeLayout(transform: (HomeLayout) -> HomeLayout) {
        val session = _session.value ?: return
        homeLayouts.update(accountIdForSession(session), session, transform)
    }

    suspend fun attachments(itemId: String): List<MediaAttachment> =
        runCatching { api.attachments(requireSession(), itemId) }.getOrDefault(emptyList())

    /** Items a person took part in, grouped by type for the cast screen. */
    suspend fun personItems(personId: String): PersonWorks {
        val activeSession = requireSession()
        // long：独立类型请求与服务器人物接口的分区一致，并发取回后页面可隐藏空类型而保留真实单集记录。
        return supervisorScope {
            val movies = async { personWorkCategory(activeSession, personId, "Movie") }
            val series = async { personWorkCategory(activeSession, personId, "Series") }
            val episodes = async { personWorkCategory(activeSession, personId, "Episode") }
            PersonWorks(movies.await(), series.await(), episodes.await())
        }
    }

    private suspend fun personWorkCategory(session: Session, personId: String, itemType: String): PersonWorkCategoryResult =
        try {
            PersonWorkCategoryResult(items = api.personItems(session, personId, itemType).items)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            PersonWorkCategoryResult(failure = failure)
        }

    suspend fun personDetails(personId: String): EmbyItem = api.personDetails(requireSession(), personId)

    suspend fun similar(itemId: String, limit: Int = 20): QueryResult =
        api.similar(requireSession(), itemId, limit)

    suspend fun boxSetsContaining(itemId: String): List<EmbyItem> =
        api.boxSetsContaining(requireSession(), itemId).items

    suspend fun item(itemId: String, session: Session = requireSession()): EmbyItem = api.item(session, itemId)

    internal suspend fun search(
        accountId: String,
        query: String,
        itemTypes: String,
        aggregate: Boolean,
        startIndex: Int = 0,
        limit: Int = 60,
    ): QueryResult {
        val account = savedAccount(accountId)
        require(!aggregate || !account.hiddenFromAggregate) { "该服务器已从聚合搜索隐藏" }
        val session = if (currentAccountId() == accountId) requireSession() else account.toSession()
        check(session.token.isNotBlank()) { "账号已失效，请重新登录" }
        // long：来源账号固定在请求上，即使两组服务器返回相同条目 ID，也各自使用自己的凭据。
        // long：分页响应保留服务端总数和原始页长度，UI 用它推进该服务器自己的查询游标。
        val result = api.search(
            session, query.trim(), itemTypes,
            startIndex = startIndex,
            limit = limit,
            includeQuality = _mediaPreferences.value.showSearchQuality,
        )
        return result
    }

    suspend fun favorites(): List<EmbyItem> = api.favorites(requireSession()).items

    suspend fun favorites(session: Session, limit: Int = 200): List<EmbyItem> =
        api.favorites(session, limit).items

    suspend fun favoritesPage(startIndex: Int, limit: Int = PAGE_SIZE): QueryResult =
        api.favorites(requireSession(), limit = limit, startIndex = startIndex)

    internal suspend fun aggregateFavoritesPage(accountId: String, startIndex: Int, limit: Int): QueryResult {
        val session = imageSessionFor(accountId, _session.value, _accounts.value)
            ?: error("账号已失效，请重新登录")
        return api.favorites(session, limit = limit, startIndex = startIndex)
    }

    suspend fun setPlayed(itemId: String, played: Boolean) {
        val session = requireSession()
        api.setPlayed(session, itemId, played)
        invalidateItemsCache()
        // long：收藏卡片也展示已看状态和续播进度，标记已看必须同时失效两个聚合分段。
        invalidateAggregateFeeds(accountIdForSession(session), Feed.RESUME, Feed.FAVORITES)
        if (played) dailyRecommendationCache.invalidatePlayed(session, itemId)
    }

    suspend fun hideFromResume(itemId: String) {
        val session = requireSession()
        api.hideFromResume(session, itemId)
        invalidateItemsCache()
        // long：收藏卡片可能仍显示同一条目的续播进度，移除续播后两个聚合分段一起失效。
        invalidateAggregateFeeds(accountIdForSession(session), Feed.RESUME, Feed.FAVORITES)
    }

    suspend fun setFavorite(itemId: String, favorite: Boolean) {
        val session = requireSession()
        api.setFavorite(session, itemId, favorite)
        invalidateItemsCache()
        // long：续播卡片复用同一 UserData，收藏状态变化不能让首页继续保留旧标记。
        invalidateAggregateFeeds(accountIdForSession(session), Feed.RESUME, Feed.FAVORITES)
    }

    suspend fun seasons(seriesId: String, session: Session = requireSession()): List<EmbyItem> =
        api.seasons(session, seriesId)

    suspend fun resumableEpisode(seriesId: String, session: Session = requireSession()): EmbyItem? =
        api.items(session, parentId = seriesId, includeItemTypes = "Episode", recursive = true,
            sortBy = "ParentIndexNumber,IndexNumber", filters = "IsResumable", limit = 1,
            fields = "SeriesInfo", enableImages = false).items.firstOrNull()

    suspend fun nextSeriesEpisode(seriesId: String, session: Session = requireSession()): EmbyItem? =
        api.nextUp(session, limit = 1, seriesId = seriesId).items.firstOrNull()

    suspend fun episodes(seriesId: String, seasonId: String? = null, session: Session = requireSession()): List<EmbyItem> {
        // long：分页期间固定账号和季 ID，旧服务器忽略偏移量时也能结束读取。
        val episodes = linkedMapOf<String, EmbyItem>()
        var offset = 0
        do {
            val page = api.episodes(session, seriesId, startIndex = offset, seasonId = seasonId)
            val previousSize = episodes.size
            page.items.forEach { episodes[it.id] = it }
            if (episodes.size == previousSize) break
            offset += page.items.size
        } while (offset < page.totalRecordCount)
        return episodes.values.toList()
    }

    suspend fun resolvePlayback(
        item: EmbyItem,
        forceTranscode: Boolean,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int? = null,
        prefs: PlaybackPrefs = _playbackPrefs.value,
        session: Session = requireSession(),
        mediaSourceId: String? = null,
        audioOnly: Boolean = false,
        resumePositionMs: Long? = null,
    ): PlaybackPlan {
        ensureCapabilities(session)
        val allowStrmDirectLink = _accounts.value.firstOrNull {
            it.id == accountIdForSession(session)
        }?.allowStrmDirectLink != false
        val bitrate = when {
            prefs.maxBitrateMbps == 0 -> EmbyApi.UNLIMITED_BITRATE
            prefs.maxBitrateMbps in 1..200 -> prefs.maxBitrateMbps.toLong() * 1_000_000L
            else -> EmbyApi.MAX_BITRATE
        }
        var playSessionId: String? = null
        var releaseSession = false
        try {
            suspend fun negotiate(audioIndex: Int?, sourceId: String? = null) = api.playbackInfo(
                session = session, itemId = item.id, forceTranscode = forceTranscode && !audioOnly,
                maxBitrate = bitrate, audioStreamIndex = audioIndex,
                // long：文本字幕由客户端渲染；转码时保留同一字幕偏好，但不要求 Emby 烧录到画面。
                maxHeight = prefs.preferredHeight.takeIf { it > 0 }, mediaSourceId = sourceId,
                audioOnly = audioOnly,
            )
            val selectedId = mediaSourceId ?: item.mediaSources.preferredVersion(prefs.options.versionPreference)
                ?.id?.takeIf { prefs.options.versionPreference != VersionPreference.SERVER }
            var playback = negotiate(audioStreamIndex, selectedId)
            playSessionId = playback.playSessionId
            releaseSession = forceTranscode || !playSessionId.isNullOrBlank()
            // long：手动版本与转码重试都需要同一片源，不能把另一版本的轨道索引和播放进度套进来。
            var source = (if (selectedId == null) {
                playback.mediaSources.preferredVersion(prefs.options.versionPreference)
            } else {
                playback.mediaSources.firstOrNull { it.id == selectedId }
            }) ?: throw EmbyException(200, "服务器没有返回可播放的媒体源", item.id)
            val durationMs = ticksToMs(source.runTimeTicks?.takeIf { it > 0 } ?: item.runTimeTicks ?: 0)
            val playbackPositionMs = resumePositionMs?.coerceAtLeast(0) ?: resumeStartMs(
                resumeTicks = item.userData?.playbackPositionTicks ?: 0,
                durationMs = durationMs,
            )
            releaseSession = releaseSession || source.transcodingUrl != null
            val sourceAudio = source.mediaStreams.filter { it.type == "Audio" }
                .ifEmpty { item.mediaSources.firstOrNull { it.id == source.id }?.mediaStreams.orEmpty().filter { it.type == "Audio" } }
            val requestedAudio = audioStreamIndex ?: preferredLanguageTrack(
                sourceAudio, prefs.audioLanguage, MediaStream::language,
            )?.index
            if (source.transcodingUrl != null && (forceTranscode || !source.supportsDirectPlay) &&
                (forceTranscode || !allowStrmDirectLink || source.path?.isRemoteLink() != true) && requestedAudio != null &&
                requestedAudio != audioStreamIndex && requestedAudio != source.defaultAudioStreamIndex
            ) {
                // long：转码流通常只保留一条音轨，需要在服务器协商阶段指定原始轨道索引，并锁定同一片源。
                val preferred = try {
                    negotiate(requestedAudio, source.id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // long：不能重协商首选轨时还可以播放原转码流，语言偏好失败不能阻断开播。
                    null
                }
                val preferredSource = preferred?.mediaSources?.firstOrNull { it.id == source.id }
                if (preferred != null && preferredSource?.transcodingUrl != null) {
                    if (preferred.playSessionId != playSessionId) schedulePlaybackRelease(session, playSessionId)
                    playback = preferred
                    playSessionId = preferred.playSessionId
                    source = preferredSource
                } else if (preferred?.playSessionId != playSessionId) {
                    schedulePlaybackRelease(session, preferred?.playSessionId)
                }
            }
            val canDirectPlay = source.supportsDirectPlay && !forceTranscode && !audioOnly
            val directUrl = api.directStreamUrl(session, item.id, source.id, playback.playSessionId, source.etag)
            val transcodeUrl = source.transcodingUrl?.let { api.absoluteUrl(session, it) }
            // STRM entries are resolved by the server into a plain http(s) path. Playing that URL
            // directly (like Emby clients' strmDirectLinkPlay) avoids a pointless transcode that
            // many servers fail to start.
            val directLink = source.path?.takeIf { allowStrmDirectLink && it.isRemoteLink() }
            val transcode = !(directLink != null && !forceTranscode) && !canDirectPlay && transcodeUrl != null
            val resolvedAudioIndex = requestedAudio ?: source.defaultAudioStreamIndex
            val url = when {
                audioOnly -> api.audioOnlyStreamUrl(
                    session = session,
                    itemId = item.id,
                    mediaSourceId = source.id,
                    playSessionId = playback.playSessionId,
                    audioStreamIndex = resolvedAudioIndex,
                    bitrateKbps = prefs.controls.backgroundAudioBitrateKbps,
                )
                directLink != null && !forceTranscode -> directLink
                canDirectPlay || transcodeUrl == null -> directUrl
                else -> transcodeUrl
            }
            // long：音频 HLS 使用 main.m3u8 路径承载码率受限的独立音轨，并让播放器在完整时间轴内 seek。
            val isHls = audioOnly || url.contains(".m3u8", ignoreCase = true)
            val video = source.mediaStreams.firstOrNull { it.type.equals("Video", true) }
            val videoLabel = video?.let { stream ->
                buildString {
                    stream.codec?.uppercase()?.let { append(it) }
                    if (stream.width != null && stream.height != null) {
                        if (isNotEmpty()) append(' ')
                        append("${stream.width}x${stream.height}")
                    }
                }.ifBlank { null }
            }
            val audioTracks = source.mediaStreams
                .filter { it.type == "Audio" }
                .mapIndexed { position, stream -> stream.toTrackOption(position + 1) }

            val subtitleStreams = source.mediaStreams.filter { !audioOnly && it.type == "Subtitle" }
            val subtitleTracks = subtitleStreams.mapIndexed { position, stream ->
                stream.toTrackOption(position + 1)
            }
            val subtitleUrls = subtitleStreams
                .filter { it.isTextSubtitleStream }
                .associate { stream ->
                    val format = if (stream.codec?.lowercase() in setOf("webvtt", "vtt")) "vtt" else "srt"
                    stream.index to api.subtitleUrl(session, item.id, source.id, stream.index, format)
                }
            // long：PGS 只从可直连的 MKV 内嵌轨读取。转码和外挂文本仍沿用服务器字幕文件。
            val selectableSubtitles = subtitleTracks.filter {
                it.index in subtitleUrls || it.isEmbeddedPgs(source.container, transcode, isHls)
            }
            val defaultSubtitle = if (subtitleStreamIndex != null) {
                selectableSubtitles.firstOrNull { it.index == subtitleStreamIndex }?.index
            } else {
                defaultSubtitleTrackIndex(selectableSubtitles, prefs.subtitleLanguage, source.defaultSubtitleStreamIndex)
            }

            val itemChapters = item.chapters.takeIf { item.mediaSources.isEmpty() || item.mediaSources.first().id == source.id }
                .orEmpty()
            val sourceChapters = source.chapters.ifEmpty { itemChapters }
            val chapters = sourceChapters.playableChapters(itemChapters) { index, tag ->
                taggedImageUrl(session, item.id, "Chapter/$index", 240, tag)
            }

            val markers = sourceChapters + itemChapters
            val intro = markers.introBoundsMs()
            return PlaybackPlan(
                itemId = item.id,
                seriesId = item.seriesId,
                title = item.name,
                url = url,
                isHls = isHls,
                transcode = audioOnly || transcode,
                mediaSourceId = source.id,
                playSessionId = playback.playSessionId,
                startPositionMs = playbackPositionMs,
                durationMs = durationMs,
                videoLabel = if (audioOnly) "AAC 音频" else videoLabel,
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
                initialAudioIndex = if (audioOnly) resolvedAudioIndex else if (transcode) {
                    source.defaultAudioStreamIndex ?: requestedAudio
                } else requestedAudio ?: source.defaultAudioStreamIndex,
                defaultSubtitleIndex = defaultSubtitle.takeUnless { audioOnly },
                subtitleUrls = subtitleUrls,
                chapters = chapters,
                container = if (audioOnly) "ts" else source.container,
                sourceContainer = source.container,
                sourceSizeBytes = source.size,
                sourceBitrate = source.bitrate,
                sourceVideo = video,
                videoWidth = video?.width.takeUnless { audioOnly },
                videoHeight = video?.height.takeUnless { audioOnly },
                audioOnly = audioOnly,
                introStartMs = intro?.first,
                introEndMs = intro?.second,
                creditsStartMs = markers.firstOrNull { it.markerType.equals("CreditsStart", true) }
                    ?.let { ticksToMs(it.startPositionTicks) },
            )
        } catch (cancelled: CancellationException) {
            if (releaseSession) schedulePlaybackRelease(session, playSessionId)
            throw cancelled
        } catch (error: Throwable) {
            if (releaseSession) schedulePlaybackRelease(session, playSessionId)
            throw error
        }
    }

    private fun schedulePlaybackRelease(session: Session, playSessionId: String?) {
        if (playSessionId.isNullOrBlank()) return
        scope.launch { runCatching { api.releaseTranscoding(session, playSessionId) } }
    }

    private fun String.isRemoteLink(): Boolean = startsWith("http://", ignoreCase = true) ||
        startsWith("https://", ignoreCase = true)

    fun posterUrl(item: EmbyItem, maxHeight: Int = 480, accountId: String? = null): String? {
        val session = imageSessionFor(accountId, _session.value, _accounts.value) ?: return null
        val primary = item.primaryImageTag?.takeIf(String::isNotBlank)
        val imageItemId = if (primary != null) item.id else item.seriesId ?: return null
        // long：分集回退整剧海报时使用整剧图的版本标签，换图后 Coil 能请求到新图。
        val tag = primary ?: item.seriesPrimaryImageTag?.takeIf(String::isNotBlank)
        return buildString {
            append(session.serverUrl)
            append("/Items/")
            append(imageItemId)
            append("/Images/Primary?maxHeight=")
            append(maxHeight)
            append("&quality=${_mediaPreferences.value.imageQuality.serverValue}&api_key=")
            append(session.token)
            if (tag != null) {
                append("&tag=")
                append(tag)
            }
        }
    }

    fun featuredImageUrl(item: EmbyItem): String? {
        // long：轮播用整剧竖版海报，续播缩略图仍然展示当前集画面，点击时保留实际分集 ID。
        val series = item.seriesId
        if (!series.isNullOrBlank() && !item.seriesPrimaryImageTag.isNullOrBlank()) {
            return posterUrl(EmbyItem(id = series, imageTags = mapOf("Primary" to item.seriesPrimaryImageTag)), 1200)
        }
        return posterUrl(item, 1200) ?: previewImageUrl(item, 900)
    }

    fun previewImageUrl(item: EmbyItem, maxHeight: Int = 480, accountId: String? = null): String? {
        // long：分集优先用自身画面，整部影视则用横向背景，服务端缺图时回退主海报。
        if (item.type == "Episode" && item.primaryImageTag != null) return posterUrl(item, maxHeight, accountId)
        return backdropImageUrl(item, maxHeight, accountId) ?: posterUrl(item, maxHeight, accountId)
    }

    fun backdropImageUrl(item: EmbyItem, maxHeight: Int, accountId: String? = null): String? {
        val session = imageSessionFor(accountId, _session.value, _accounts.value) ?: return null
        val own = item.backdropImageTags.firstOrNull()?.takeIf(String::isNotBlank)
        val inherited = item.parentBackdropImageTags.firstOrNull()?.takeIf(String::isNotBlank)
        val (id, tag) = when {
            own != null -> item.id to own
            inherited != null && item.parentBackdropItemId != null -> item.parentBackdropItemId to inherited
            else -> return null
        }
        return taggedImageUrl(session, id, "Backdrop/0", maxHeight, tag)
    }

    fun logoUrl(item: EmbyItem): String? {
        val session = _session.value ?: return null
        val tag = item.imageTags["Logo"]?.takeIf(String::isNotBlank) ?: return null
        return taggedImageUrl(session, item.id, "Logo", 260, tag)
    }

    internal fun ownDetailArtwork(item: EmbyItem, preferPoster: Boolean): String? {
        val session = _session.value ?: return null
        val poster = item.primaryImageTag?.takeIf(String::isNotBlank)?.let { "Primary" to it }
        val backdrop = item.backdropImageTags.firstOrNull()?.takeIf(String::isNotBlank)?.let { "Backdrop/0" to it }
            ?: item.imageTags["Thumb"]?.takeIf(String::isNotBlank)?.let { "Thumb" to it }
        val (type, tag) = (if (preferPoster) poster ?: backdrop else backdrop ?: poster) ?: return null
        return taggedImageUrl(session, item.id, type, 1200, tag)
    }

    private fun taggedImageUrl(session: Session, itemId: String, type: String, height: Int, tag: String): String =
        "${session.serverUrl}/Items/$itemId/Images/$type?maxHeight=$height" +
            "&quality=${_mediaPreferences.value.imageQuality.serverValue}&api_key=${session.token}&tag=$tag"

    internal data class DetailGalleryImage(val url: String, val portrait: Boolean)

    internal fun detailGalleryImages(item: EmbyItem, maxHeight: Int = 720): List<DetailGalleryImage> {
        val session = _session.value ?: return emptyList()
        data class GalleryImage(val type: String, val index: Int, val tag: String)

        val gallery = buildList {
            listOf("Thumb", "Art").forEach { type ->
                item.imageTags[type]?.takeIf(String::isNotBlank)?.let { tag ->
                    add(GalleryImage(type, 0, tag))
                }
            }
            item.backdropImageTags.forEachIndexed { index, tag ->
                if (tag.isNotBlank()) add(GalleryImage("Backdrop", index, tag))
            }
            if (item.type == "Movie" || item.type == "Series") {
                item.primaryImageTag?.takeIf(String::isNotBlank)?.let { add(GalleryImage("Primary", 0, it)) }
            }
        }.distinctBy { it.tag }

        // long：相册先展示剧照，主海报保留竖幅，让同排浏览时仍能看见完整构图。
        return gallery.map { image ->
            DetailGalleryImage(
                taggedImageUrl(session, item.id, "${image.type}/${image.index}", maxHeight, image.tag),
                portrait = image.type == "Primary",
            )
        }
    }

    /** long：同一播放会话的事件由应用级队列串行发送，页面退出也不会让停止事件越过在途进度。 */
    internal fun playbackReportQueue(session: Session, plan: PlaybackPlan): PlaybackReportQueue = PlaybackReportQueue(scope) { event ->
        when (event) {
            is PlaybackReportEvent.Start -> api.reportStart(session, plan, msToTicks(event.positionMs))
            is PlaybackReportEvent.Progress -> api.reportProgress(session, plan, msToTicks(event.positionMs), event.paused)
            is PlaybackReportEvent.Finish -> {
                var stopReported = false
                runPlaybackCleanup(
                    reportStop = {
                        if (event.reportStop) {
                            api.reportStop(session, plan, msToTicks(event.positionMs))
                            stopReported = true
                        }
                    },
                    releaseTranscode = {
                        if (plan.transcode) api.releaseTranscoding(session, plan.playSessionId)
                    },
                )
                // long：只有服务端确认停止上报成功才让缓存失效，失败时保留可用快照等待下次刷新。
                if (stopReported) {
                    invalidateItemsCache()
                    invalidateAggregateFeeds(accountIdForSession(session), Feed.RESUME, Feed.FAVORITES)
                }
            }
        }
    }

    data class ServerStatus(
        val reachable: Boolean,
        val latencyMs: Long = -1,
        val version: String? = null,
        val serverName: String? = null,
    )

    /** Re-reads /System/Info/Public for the active server and refreshes cached metadata. */
    suspend fun refreshServerInfo(): ServerStatus {
        val session = _session.value ?: return ServerStatus(false)
        val started = System.currentTimeMillis()
        val info = runCatching { api.publicInfo(session.serverUrl) }.getOrNull()
            ?: return ServerStatus(false)
        if (_session.value != session || (session.serverId != null && info.id != null && session.serverId != info.id)) {
            return ServerStatus(false)
        }
        val latency = System.currentTimeMillis() - started
        publish(session.copy(
            serverName = info.serverName,
            serverVersion = info.version,
            serverId = info.id ?: session.serverId,
        ))
        val accountId = accountIdForSession(session)
        _accounts.value.firstOrNull { it.id == accountId }?.let { account ->
            upsert(
                account.copy(
                    serverName = info.serverName,
                    serverVersion = info.version,
                    serverId = info.id ?: account.serverId,
                ),
                active = true,
            )
        }
        return ServerStatus(true, latency, info.version, info.serverName)
    }

    /** Registers playback capabilities so gateways that require a client identity accept PlaybackInfo. */
    suspend fun ensureCapabilities(session: Session) {
        runCatching { api.registerCapabilities(session) }
    }

    /** Whether this item should be forced through the server transcoder. */
    fun shouldForceTranscode(): Boolean = when (_playbackPrefs.value.transcodeMode) {
        2 -> true
        1 -> false
        else -> _autoTranscode.value
    }

    fun requireSession(): Session = _session.value ?: throw EmbyException(401, "尚未登录", "")

    // ---------------------------------------------------------------- cross-server aggregation

    internal enum class Feed { RESUME, FAVORITES, LIBRARIES, RECENT }

    internal fun cachedFeedItems(accountId: String, feed: Feed): List<EmbyItem>? =
        if (_mediaPreferences.value.dataCacheEnabled) {
            aggregateFeedCache.cached(AggregateFeedCache.Key(accountId, feed), _mediaPreferences.value.dataCacheTtlDays)
        } else null

    // long：聚合分段复用首页同一份持久快照，进程内结果先命中，冷启动再从磁盘回调后访问服务器。
    internal suspend fun feedPage(
        accountId: String,
        feed: Feed,
        forceRefresh: Boolean = false,
        onCachedResult: (QueryResult) -> Unit = {},
    ): QueryResult {
        val cacheKey = AggregateFeedCache.Key(accountId, feed)
        val useCache = _mediaPreferences.value.dataCacheEnabled
        val request = aggregateFeedCache.beginRequest(cacheKey)
        if (!forceRefresh && useCache) {
            aggregateFeedCache.cachedIfCurrent(cacheKey, request, _mediaPreferences.value.dataCacheTtlDays)?.let {
                // long：旧快照只保存首屏内容，满页时允许从它的末尾继续向服务器请求。
                return QueryResult(items = it)
            }
        }
        val session = imageSessionFor(accountId, _session.value, _accounts.value)
            ?: error("账号已失效，请重新登录")
        val (cacheName, limit) = when (feed) {
            // long：首页和聚合页共享这两个快照，避免同一账号冷启动重复读盘和重复请求。
            Feed.RESUME -> "resume" to 50
            Feed.FAVORITES -> "favorites" to 60
            Feed.LIBRARIES -> "views" to 0
            Feed.RECENT -> "aggregate:recent" to 8
        }
        val result = cachedHomeQuery(
            session = session,
            name = cacheName,
            limit = limit,
            forceRefresh = forceRefresh,
            onCachedResult = { cached ->
                if (aggregateFeedCache.isCurrent(cacheKey, request)) {
                    onCachedResult(cached.copy(items = cached.items.distinctBy { it.id }))
                }
            },
        ) {
            when (feed) {
                Feed.RESUME -> api.resume(session, limit)
                Feed.FAVORITES -> api.favorites(session, limit)
                Feed.LIBRARIES -> api.views(session)
                Feed.RECENT -> api.items(
                    session = session, parentId = null, includeItemTypes = "Movie,Episode,Series",
                    limit = limit, sortBy = "DateCreated", sortOrder = "Descending", recursive = true,
                )
            }
        }
        val items = result.items.distinctBy { it.id }
        // long：失效或刷新后旧请求的结果不能继续覆盖当前聚合分段，交给新的 effect 重新请求。
        if (!aggregateFeedCache.cacheIfCurrent(cacheKey, request, items, _accounts.value.any { it.id == accountId })) {
            throw CancellationException("聚合分段已失效")
        }
        return result.copy(items = items)
    }

    companion object {
        const val PAGE_SIZE = 100

        private const val ITEMS_MEMORY_CACHE_MAX_ENTRIES = 100

        fun ticksToMs(ticks: Long): Long = ticks / 10_000
        fun msToTicks(ms: Long): Long = ms * 10_000
    }
}

internal suspend fun collectItemPages(
    limit: Int,
    fetchPage: suspend (startIndex: Int, limit: Int) -> QueryResult,
): List<EmbyItem> {
    require(limit > 0)
    val items = linkedMapOf<String, EmbyItem>()
    var offset = 0
    var total = 0
    do {
        val page = fetchPage(offset, limit)
        val previousSize = items.size
        page.items.filter { it.id.isNotBlank() }.forEach { items[it.id] = it }
        if (page.items.isEmpty() || items.size == previousSize) break
        offset += page.items.size
        total = page.totalRecordCount
        // long：兼容未返回总数的旧服务器，满页时继续探测；短页或不前进的重复页则安全结束。
    } while (if (total > 0) offset < total else page.items.size >= limit)
    return items.values.toList()
}
