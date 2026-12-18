package com.yellowgm.emby.data

import com.yellowgm.emby.data.ServerRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.random.Random

internal fun selectNextEpisode(currentItemId: String, episodes: List<EmbyItem>): EmbyItem? {
    val currentIndex = episodes.indexOfFirst { it.id == currentItemId }
    if (currentIndex >= 0) return episodes.getOrNull(currentIndex + 1)
    return episodes
        .filter { it.id != currentItemId }
        .sortedWith(compareBy<EmbyItem> { it.parentIndexNumber ?: Int.MAX_VALUE }.thenBy { it.indexNumber ?: Int.MAX_VALUE })
        .firstOrNull()
}

internal fun selectDailyRecommendations(
    items: List<EmbyItem>,
    dailySeed: Int,
    limit: Int = 5,
): List<EmbyItem> = items.asSequence()
    .filter { it.id.isNotBlank() && (it.type == "Movie" || it.type == "Series") }
    .distinctBy { it.id }
    .toList()
    .shuffled(Random(dailySeed))
    .take(limit)

internal data class ItemsCacheKey(
    val serverUrl: String,
    val userId: String,
    val parentId: String?,
    val includeItemTypes: String?,
    val startIndex: Int,
    val limit: Int,
    val sortBy: String?,
    val sortOrder: String,
    val recursive: Boolean,
    val filters: String?,
)

internal fun imageSessionFor(accountId: String?, active: Session?, accounts: List<StoredAccount>): Session? {
    if (accountId == null) return active
    // long：聚合页的媒体 ID 只在来源服务器内有效。来源账号移除后显示占位图，不能借当前账号去查。
    return accounts.firstOrNull { it.id == accountId && it.token.isNotBlank() }?.toSession()
}

class EmbyRepository(
    private val api: EmbyApi,
    private val store: SessionStore,
    private val scope: CoroutineScope,
    private val httpClient: okhttp3.OkHttpClient,
    private val sessionHolder: java.util.concurrent.atomic.AtomicReference<Session?>? = null,
) {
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
    private val preferenceWrites = Mutex()

    init {
        scope.launch {
            _mediaPreferences.value = runCatching { store.mediaPreferences() }.getOrDefault(MediaPreferences())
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
            val active = stored.accounts.firstOrNull { it.id == stored.activeId }
                ?: stored.accounts.firstOrNull()
            if (active != null) {
                publish(active.toSession())
                scope.launch { restoreSession(active) }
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
                val refreshed = account.copy(
                    userName = user.name ?: account.userName,
                    serverName = info?.serverName ?: account.serverName,
                    serverVersion = info?.version ?: account.serverVersion,
                    serverId = info?.id ?: account.serverId,
                    lastUsedAt = System.currentTimeMillis(),
                )
                upsert(refreshed, active = true)
                publish(refreshed.toSession())
                ensureCapabilities(refreshed.toSession())
            }
            .onFailure { error ->
                // A slow request from an older session must not tear down a newer one that
                // the user just established (e.g. after re-login or switching accounts).
                if (_session.value?.token != session.token) return@onFailure
                if (error is EmbyException && (error.code == 401 || error.code == 403)) {
                    if (account.password.isNotBlank()) {
                        runCatching { api.authenticate(account.serverUrl, account.userName, account.password, account.deviceId) }
                            .onSuccess { auth ->
                                if (auth.accessToken.isBlank()) {
                                    signOutIfCurrent(account.id, "登录响应缺少 AccessToken")
                                } else {
                                    persistLogin(account, auth)
                                }
                            }
                            .onFailure { signOutIfCurrent(account.id, "登录已过期，请重新输入密码") }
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
            if (editing != null && editing.serverId != null && info.id != null) {
                require(editing.serverId == info.id) { "该地址对应另一台服务器，请通过新增服务器连接" }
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
                hiddenFromAggregate = existing?.hiddenFromAggregate == true,
                allowStrmDirectLink = existing?.allowStrmDirectLink != false,
                disableEpisodePreload = existing?.disableEpisodePreload == true,
            )
            upsert(merged, active = activate)
            val session = merged.toSession()
            if (activate) publish(session)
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
        upsert(transform(savedAccount(accountId)), active = false)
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
            var current = account
            if (current.token.isNotBlank()) {
                val session = current.toSession()
                val valid = runCatching { api.currentUser(session) }
                if (valid.isSuccess) {
                    publish(session)
                    upsert(current.copy(lastUsedAt = System.currentTimeMillis()), active = true)
                    return
                }
            }
            check(current.password.isNotBlank()) { "该账号没有保存密码，请重新输入" }
            val deviceId = current.deviceId.ifBlank { store.deviceId() }
            val info = runCatching { api.publicInfo(current.serverUrl) }.getOrNull()
            val auth = api.authenticate(current.serverUrl, current.userName, current.password, deviceId)
            val user = auth.user ?: throw EmbyException(200, "登录响应缺少用户信息", current.serverUrl)
            check(auth.accessToken.isNotBlank()) { "登录响应缺少 AccessToken" }
            current = current.copy(
                token = auth.accessToken,
                deviceId = deviceId,
                serverName = info?.serverName ?: current.serverName,
                serverVersion = info?.version ?: current.serverVersion,
                serverId = info?.id ?: current.serverId,
                userName = user.name ?: current.userName,
                lastUsedAt = System.currentTimeMillis(),
            )
            upsert(current, active = true)
            publish(current.toSession())
        } catch (t: Throwable) {
            _authError.value = t.message
        } finally {
            _busy.value = false
        }
    }

    /** Signs out of the current account but keeps it saved for later switching. */
    suspend fun signOut() {
        publish(null)
        scope.launch { store.setActiveId(null) }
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
        if (currentId == accountId) publish(null)
    }

    // long：账号切换交给当前页面的协程，用户离开聚合页后，迟到的响应不能再打开详情。
    internal suspend fun activateForOpen(accountId: String): Boolean {
        if (currentAccountId() != accountId) switchTo(accountId)
        return currentAccountId() == accountId
    }

    /** Adds an alternative route only after reachability and authentication have both succeeded. */
    suspend fun addRoute(accountId: String, name: String, url: String) {
        val account = _accounts.value.firstOrNull { it.id == accountId } ?: return
        val normalized = EmbyApi.normalizeBase(url)
        require(normalized.isNotBlank()) { "请填写有效的线路地址" }
        _busy.value = true
        try {
            val (effectiveUrl, info) = publicInfoWithLegacyFallback(normalized)
            val route = ServerRoute(
                id = UUID.randomUUID().toString(),
                name = name.ifBlank { "线路 ${account.routes.size + 1}" },
                url = effectiveUrl,
            )
            val candidate = account.copy(
                routes = account.routes + route,
                activeRouteId = route.id,
                serverName = info.serverName ?: account.serverName,
                serverVersion = info.version ?: account.serverVersion,
                serverId = info.id ?: account.serverId,
            )
            val validated = validateRoute(candidate)
            upsert(validated, active = true)
            publish(validated.toSession())
        } finally {
            _busy.value = false
        }
    }

    suspend fun removeRoute(accountId: String, routeId: String) {
        val account = _accounts.value.firstOrNull { it.id == accountId } ?: return
        val isCurrentAccount = currentAccountId() == account.id
        val updated = account.copy(
            routes = account.routes.filterNot { it.id == routeId },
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
        val updated = account.copy(activeRouteId = routeId)
        _busy.value = true
        try {
            val validated = validateRoute(updated)
            upsert(validated, active = true)
            publish(validated.toSession())
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            _authError.value = error.message ?: "线路验证失败"
        } finally {
            _busy.value = false
        }
    }

    private suspend fun validateRoute(account: StoredAccount): StoredAccount {
        val target = account.toSession()
        val info = api.publicInfo(target.serverUrl)
        val user = try {
            api.currentUser(target)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            check(account.password.isNotBlank()) { "线路可达，但该账号无法在此线路认证" }
            val auth = api.authenticate(target.serverUrl, account.userName, account.password, account.deviceId)
            check(auth.accessToken.isNotBlank()) { "线路认证响应缺少 AccessToken" }
            return account.copy(
                token = auth.accessToken,
                userName = auth.user?.name ?: account.userName,
                serverName = info.serverName ?: account.serverName,
                serverVersion = info.version ?: account.serverVersion,
                serverId = info.id ?: account.serverId,
                lastUsedAt = System.currentTimeMillis(),
            )
        }
        return account.copy(
            userName = user.name ?: account.userName,
            serverName = info.serverName ?: account.serverName,
            serverVersion = info.version ?: account.serverVersion,
            serverId = info.id ?: account.serverId,
            lastUsedAt = System.currentTimeMillis(),
        )
    }

    private suspend fun publicInfoWithLegacyFallback(base: String): Pair<String, PublicSystemInfo> {
        return try {
            base to api.publicInfo(base)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val prefixed = legacyEndpointFallback(base, error) ?: throw error
            prefixed to api.publicInfo(prefixed)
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
                val next = transform(_mediaPreferences.value)
                store.saveMediaPreferences(next)
                _mediaPreferences.value = next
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
        // 更新非当前账号线路时仍保留当前会话对应的 ID，避免重启后恢复到错误账号。
        val currentId = currentAccountId()
        val list = _accounts.value.filterNot { it.id == account.id } + account
        val sorted = list.sortedByDescending { it.lastUsedAt }
        store.saveAccounts(sorted, if (active) account.id else currentId)
        // long：磁盘事务成功后再发布新账号列表，解密/加密失败时界面保留原状态。
        _accounts.value = sorted
    }

    private suspend fun persistLogin(account: StoredAccount, auth: AuthResult) {
        val refreshed = account.copy(
            token = auth.accessToken,
            userName = auth.user?.name ?: account.userName,
            lastUsedAt = System.currentTimeMillis(),
        )
        upsert(refreshed, active = true)
        publish(refreshed.toSession())
    }

    suspend fun views(): List<EmbyItem> = api.views(requireSession()).items

    suspend fun dailyRecommendations(libraries: List<EmbyItem>): List<EmbyItem> = coroutineScope {
        val session = requireSession()
        val latestItems = libraries.map { library ->
            async { api.latest(session, library.id) }
        }.awaitAll().flatten()
        val date = Calendar.getInstance()
        // long：按本地自然日及当前账号固定推荐顺序，日内下拉刷新不会让轮播随机跳变。
        val dailySeed = listOf(
            session.serverId,
            session.userId,
            date.get(Calendar.YEAR).toString(),
            date.get(Calendar.DAY_OF_YEAR).toString(),
        ).joinToString(":").hashCode()
        selectDailyRecommendations(latestItems, dailySeed)
    }

    suspend fun libraryPreview(library: EmbyItem, forceRefresh: Boolean = false): List<EmbyItem> = items(
        parentId = library.id,
        includeItemTypes = libraryItemTypes(library.collectionType),
        limit = 10,
        sortBy = "DateCreated",
        sortOrder = "Descending",
        recursive = true,
        forceRefresh = forceRefresh,
    ).items.distinctBy { it.id }.take(10)

    private class ItemsCacheEntry(val result: QueryResult, val at: Long = System.currentTimeMillis())

    /** Short-lived list cache so browsing back and forth does not re-query the server. */
    private val itemsCache = mutableMapOf<ItemsCacheKey, ItemsCacheEntry>()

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
    ): QueryResult {
        val session = requireSession()
        // long：不同账号可能拥有相同媒体库 ID；分页、排序、筛选不同的结果也不能共用缓存。
        val key = ItemsCacheKey(
            serverUrl = session.serverUrl,
            userId = session.userId,
            parentId = parentId,
            includeItemTypes = includeItemTypes,
            startIndex = startIndex,
            limit = limit,
            sortBy = sortBy,
            sortOrder = sortOrder,
            recursive = recursive,
            filters = filters,
        )
        if (!forceRefresh) {
            itemsCache[key]?.takeIf { System.currentTimeMillis() - it.at < ITEMS_CACHE_TTL_MS }?.let {
                return it.result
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
        )
        itemsCache[key] = ItemsCacheEntry(result)
        return result
    }

    /** Drops cached lists, e.g. after marking something played or favourited. */
    fun invalidateItemsCache() = itemsCache.clear()

    /**
     * Resume points left in the credits make the player start on a black screen; treat
     * anything past 95% as "start over" unless a skip-intro position is known.
     */
    private fun resumeStartMs(resumeTicks: Long, durationMs: Long): Long {
        val resumeMs = ticksToMs(resumeTicks)
        if (resumeMs <= 0 || durationMs <= 0) return resumeMs.coerceAtLeast(0)
        return if (resumeMs > durationMs * 0.95) 0 else resumeMs
    }

    suspend fun resume(limit: Int = 16): QueryResult = api.resume(requireSession(), limit)

    suspend fun nextUp(limit: Int = 12): QueryResult = api.nextUp(requireSession(), limit)

    /** Primary image for a person (cast avatar). */
    fun personImageUrl(personId: String, tag: String?, maxHeight: Int = 240): String? {
        val session = _session.value ?: return null
        return buildString {
            append(session.serverUrl)
            append("/Items/")
            append(personId)
            append("/Images/Primary?maxHeight=")
            append(maxHeight)
            append("&quality=${_mediaPreferences.value.imageQuality.serverValue}&api_key=")
            append(session.token)
            if (!tag.isNullOrBlank()) {
                append("&tag=")
                append(tag)
            }
        }
    }

    /** Home rows the user can hide; stored in DisplayPreferences CustomPrefs. */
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
        val prefs = runCatching { api.displayPreferences(session) }.getOrNull() ?: return HomeLayout()
        return HomeLayout.decode(prefs.customPrefs[HomeLayout.keyName()])
    }

    suspend fun saveHomeLayout(layout: HomeLayout) {
        val session = _session.value ?: return
        val existing = runCatching { api.displayPreferences(session) }.getOrNull()
        val merged = DisplayPreferences(
            id = existing?.id ?: "EmbyLite-home",
            client = "EmbyLite",
            sortBy = existing?.sortBy,
            customPrefs = (existing?.customPrefs ?: emptyMap()) + (HomeLayout.keyName() to layout.encode()),
        )
        runCatching { api.saveDisplayPreferences(session, merged) }
    }

    suspend fun attachments(itemId: String): List<MediaAttachment> =
        runCatching { api.attachments(requireSession(), itemId) }.getOrDefault(emptyList())

    /** Items a person took part in, for the cast screen. */
    suspend fun personItems(personId: String, limit: Int = 60): QueryResult =
        // long：人物页必须使用带 PersonIds 的过滤请求；失败时向页面暴露错误，避免把全库作品误当成演员作品。
        api.personItems(requireSession(), personId, limit)

    suspend fun similar(itemId: String, limit: Int = 12): QueryResult =
        api.similar(requireSession(), itemId, limit)

    suspend fun item(itemId: String, session: Session = requireSession()): EmbyItem = api.item(session, itemId)

    internal suspend fun search(accountId: String, query: String, itemTypes: String, aggregate: Boolean): List<EmbyItem> {
        val account = savedAccount(accountId)
        require(!aggregate || !account.hiddenFromAggregate) { "该服务器已从聚合搜索隐藏" }
        val session = if (currentAccountId() == accountId) requireSession() else account.toSession()
        check(session.token.isNotBlank()) { "账号已失效，请重新登录" }
        // long：来源账号固定在请求上，即使两组服务器返回相同条目 ID，也各自使用自己的凭据。
        return api.search(session, query.trim(), itemTypes, includeQuality = _mediaPreferences.value.showSearchQuality)
            .items.distinctBy(EmbyItem::id)
    }

    suspend fun favorites(): List<EmbyItem> = api.favorites(requireSession()).items

    suspend fun favorites(session: Session, limit: Int = 200): List<EmbyItem> =
        api.favorites(session, limit).items

    suspend fun setPlayed(itemId: String, played: Boolean) {
        api.setPlayed(requireSession(), itemId, played)
        invalidateItemsCache()
    }

    suspend fun hideFromResume(itemId: String) {
        api.hideFromResume(requireSession(), itemId)
        invalidateItemsCache()
    }

    suspend fun setFavorite(itemId: String, favorite: Boolean) {
        api.setFavorite(requireSession(), itemId, favorite)
        invalidateItemsCache()
    }

    suspend fun episodes(seriesId: String): List<EmbyItem> {
        val session = requireSession()
        // long：按季选集需要整剧数据。分页期间固定账号，并防止旧服务器忽略偏移量导致重复读取。
        val episodes = linkedMapOf<String, EmbyItem>()
        var offset = 0
        do {
            val page = api.episodes(session, seriesId, startIndex = offset)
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
                session = session, itemId = item.id, forceTranscode = forceTranscode,
                maxBitrate = bitrate, audioStreamIndex = audioIndex,
                // long：文本字幕由客户端渲染；转码时保留同一字幕偏好，但不要求 Emby 烧录到画面。
                maxHeight = prefs.preferredHeight.takeIf { it > 0 }, mediaSourceId = sourceId,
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
            val canDirectPlay = source.supportsDirectPlay && !forceTranscode
            val directUrl = api.directStreamUrl(session, item.id, source.id, playback.playSessionId, source.etag)
            val transcodeUrl = source.transcodingUrl?.let { api.absoluteUrl(session, it) }
            // STRM entries are resolved by the server into a plain http(s) path. Playing that URL
            // directly (like Emby clients' strmDirectLinkPlay) avoids a pointless transcode that
            // many servers fail to start.
            val directLink = source.path?.takeIf { allowStrmDirectLink && it.isRemoteLink() }
            val transcode = !(directLink != null && !forceTranscode) && !canDirectPlay && transcodeUrl != null
            val url = when {
                directLink != null && !forceTranscode -> directLink
                canDirectPlay || transcodeUrl == null -> directUrl
                else -> transcodeUrl
            }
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

            val subtitleStreams = source.mediaStreams.filter { it.type == "Subtitle" }
            val subtitleTracks = subtitleStreams.mapIndexed { position, stream ->
                stream.toTrackOption(position + 1)
            }
            val subtitleUrls = subtitleStreams
                .filter { it.isTextSubtitleStream }
                .associate { stream ->
                    val format = if (stream.codec?.lowercase() in setOf("webvtt", "vtt")) "vtt" else "srt"
                    stream.index to api.subtitleUrl(session, item.id, source.id, stream.index, format)
                }

            val itemChapters = item.chapters.takeIf { item.mediaSources.isEmpty() || item.mediaSources.first().id == source.id }
                .orEmpty()
            val sourceChapters = source.chapters.ifEmpty { itemChapters }
            val chapters = sourceChapters.playableChapters(itemChapters) { index, tag ->
                taggedImageUrl(session, item.id, "Chapter/$index", 240, tag)
            }

            val markers = sourceChapters + itemChapters
            val intro = markers.introBoundsMs()
            val durationMs = ticksToMs(source.runTimeTicks?.takeIf { it > 0 } ?: item.runTimeTicks ?: 0)

            return PlaybackPlan(
                itemId = item.id,
                seriesId = item.seriesId,
                title = item.name,
                url = url,
                isHls = url.contains(".m3u8", ignoreCase = true),
                transcode = transcode,
                mediaSourceId = source.id,
                playSessionId = playback.playSessionId,
                startPositionMs = resumeStartMs(
                    resumeTicks = item.userData?.playbackPositionTicks ?: 0,
                    durationMs = durationMs,
                ),
                durationMs = durationMs,
                videoLabel = videoLabel,
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
                initialAudioIndex = if (transcode) source.defaultAudioStreamIndex ?: requestedAudio else requestedAudio
                    ?: source.defaultAudioStreamIndex,
                defaultSubtitleIndex = if (subtitleStreamIndex != null) subtitleStreamIndex.takeIf { it >= 0 } else preferredLanguageTrack(
                    subtitleTracks.filter(TrackOption::isText), prefs.subtitleLanguage, TrackOption::language,
                )?.index ?: source.defaultSubtitleStreamIndex?.takeIf { it >= 0 },
                subtitleUrls = subtitleUrls,
                chapters = chapters,
                container = source.container,
                videoWidth = video?.width,
                videoHeight = video?.height,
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
        val tag = item.primaryImageTag
        val imageItemId = when {
            tag != null -> item.id
            item.seriesId != null -> item.seriesId
            else -> return null
        }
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

    suspend fun reportStart(session: Session, plan: PlaybackPlan, positionMs: Long) {
        runCatching { api.reportStart(session, plan, msToTicks(positionMs).toLong()) }
    }

    suspend fun reportProgress(session: Session, plan: PlaybackPlan, positionMs: Long, paused: Boolean) {
        runCatching { api.reportProgress(session, plan, msToTicks(positionMs).toLong(), paused) }
    }

    suspend fun reportUnpause(session: Session, plan: PlaybackPlan, positionMs: Long) {
        runCatching { api.reportUnpause(session, plan, msToTicks(positionMs).toLong()) }
    }

    /** long：用应用级作用域结束捕获的播放身份并释放对应转码，避免页面退出取消清理。 */
    fun finishPlayback(session: Session, plan: PlaybackPlan, positionMs: Long, reportStop: Boolean = true) {
        scope.launch {
            // long：先发停止事件，再删同一 PlaySessionId 的转码，避免页面销毁取消清理或误用新账号。
            runPlaybackCleanup(
                reportStop = {
                    if (reportStop) api.reportStop(session, plan, msToTicks(positionMs).toLong())
                },
                releaseTranscode = {
                    if (plan.transcode) api.releaseTranscoding(session, plan.playSessionId)
                },
            )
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
        val latency = System.currentTimeMillis() - started
        publish(session.copy(
            serverName = info.serverName,
            serverVersion = info.version,
            serverId = info.id,
        ))
        val accountId = accountIdForSession(session)
        _accounts.value.firstOrNull { it.id == accountId }?.let { account ->
            upsert(
                account.copy(
                    serverName = info.serverName,
                    serverVersion = info.version,
                    serverId = info.id,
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

    // long：一个分组只请求一个账号。失败由对应分组提供重试，不能把离线或登录过期解释成空媒体库。
    internal suspend fun feedItems(accountId: String, feed: Feed): List<EmbyItem> {
        val session = imageSessionFor(accountId, _session.value, _accounts.value)
            ?: error("账号已失效，请重新登录")
        return when (feed) {
            Feed.RESUME -> api.resume(session, 30)
            Feed.FAVORITES -> api.favorites(session, 60)
            Feed.LIBRARIES -> api.views(session)
            Feed.RECENT -> api.items(
                session = session, parentId = null, includeItemTypes = "Movie,Episode,Series",
                limit = 8, sortBy = "DateCreated", sortOrder = "Descending", recursive = true,
            )
        }.items.distinctBy { it.id }
    }

    private fun MediaStream.toTrackOption(position: Int): TrackOption {
        val isSubtitle = type == "Subtitle"
        val prefix = if (isSubtitle) "字幕" else "音轨"
        val descriptor = listOfNotNull(
            codec?.uppercase(),
            channels?.let { if (!isSubtitle) "${it}ch" else null },
            language?.takeIf { it != "und" && it.isNotBlank() },
        ).joinToString(" · ")
        val title = title?.takeIf { it.isNotBlank() }
            ?: displayTitle?.takeIf { it.isNotBlank() }
        val base = when {
            title != null -> title
            descriptor.isNotBlank() -> "$prefix $position · $descriptor"
            else -> "$prefix $position"
        }
        // Media3 drops tracks whose labels collide (common with multi-language subtitles),
        // so subtitle labels carry the stream index to stay unique.
        val label = if (isSubtitle) "$base [$index]" else base
        return TrackOption(
            index = index,
            label = label,
            language = language,
            codec = codec,
            isDefault = isDefault,
            isText = isTextSubtitleStream,
            isExternal = isExternal,
        )
    }

    companion object {
        const val PAGE_SIZE = 100

        /** How long a queried list stays fresh in memory. */
        private const val ITEMS_CACHE_TTL_MS = 60_000L

        fun ticksToMs(ticks: Long): Long = ticks / 10_000
        fun msToTicks(ms: Long): Long = ms * 10_000
    }
}
