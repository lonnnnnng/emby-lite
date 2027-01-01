package com.yellowgm.emby.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.brotli.BrotliInterceptor
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.Protocol
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Minimal Emby REST client. Every call is stateless; the [Session] carries server, token and device identity.
 * Direct stream + HLS transcode paths are resolved through PlaybackInfo, mirroring what Emby's own clients do.
 */
class EmbyApi(
    private val client: OkHttpClient,
    private val json: Json,
    /** Current session, used to mirror Emby's identity headers on every same-origin request. */
    private val currentSession: () -> Session? = { null },
    private val clientName: String = CLIENT_NAME,
    private val clientVersion: String = CLIENT_VERSION,
    private val appContext: android.content.Context? = null,
    // long：保留生产环境的脱敏请求日志，同时允许 JVM HTTP 测试注入空日志器而不依赖 Android Log Stub。
    private val httpLog: (warning: Boolean, message: String) -> Unit = { warning, message ->
        if (warning) android.util.Log.w("EmbyDebug", message) else android.util.Log.d("EmbyDebug", message)
    },
) {

    private val apiClient by lazy {
        client.newBuilder()
            // long：Hills 与部分 Emby 网关会返回 Brotli JSON，透明解压后再交给序列化器读取。
            .addInterceptor(BrotliInterceptor)
            .addNetworkInterceptor(EmbyCredentialRedirectGuard())
            .build()
    }

    private val routeClient by lazy {
        apiClient.newBuilder().apply {
            // long：启动需要依次判断线路。专用探测限时且不追随重定向，确保认证只发往刚核对过的地址。
            callTimeout(4, TimeUnit.SECONDS)
            followRedirects(false)
            followSslRedirects(false)
            interceptors().removeAll { it is RetryInterceptor }
        }.build()
    }

    private val managementClient by lazy {
        apiClient.newBuilder().apply {
            // long：写操作响应丢失时由用户重新核对结果，客户端不重复提交，凭据也不随重定向发出。
            retryOnConnectionFailure(false)
            followRedirects(false)
            followSslRedirects(false)
            interceptors().removeAll { it is RetryInterceptor }
        }.build()
    }

    internal suspend fun itemManagement(
        session: Session,
        path: List<String>,
        method: String = "GET",
        query: Map<String, String?> = emptyMap(),
        body: String? = null,
        contentType: String = "application/json; charset=utf-8",
    ): String {
        val target = normalizeBase(session.serverUrl).toHttpUrl().newBuilder()
        path.forEach { target.addPathSegment(it) }
        query.forEach { (key, value) -> if (value != null) target.addQueryParameter(key, value) }
        val payload = when {
            body != null -> body.toRequestBody(contentType.toMediaType())
            method == "POST" -> EMPTY_BODY
            else -> null
        }
        val request = Request.Builder().url(target.build())
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .method(method, payload)
            .build()
        return execute(request, requestClient = managementClient)
    }

    suspend fun publicInfo(serverInput: String, forRoute: Boolean = false): PublicSystemInfo {
        val request = Request.Builder()
            .url(url(serverInput, "/System/Info/Public"))
            .get()
            .build()
        // long：身份确认必须先于认证，即使新旧地址同域也不在公开探测请求中附加令牌。
        return json.decodeFromString(PublicSystemInfo.serializer(), execute(request, mirrorActiveIdentity = false, forRoute = forRoute))
    }

    /** long：登录诊断沿用正式 OkHttp 的 DNS、代理、TLS 和 HTTP 路径，避免诊断与登录走两套网络规则。 */
    suspend fun diagnose(serverInput: String): String = withContext(Dispatchers.IO) {
        val base = normalizeBase(serverInput)
        val url = runCatching { base.toHttpUrl() }.getOrNull()
            ?: return@withContext "地址格式不正确，请检查协议、主机名和端口"
        val host = url.host
        val report = StringBuilder()
        val configuredProxy = selectedProxy(client, url)
        if (configuredProxy != null) {
            // long：HTTP/SOCKS 代理可能在代理端解析目标域名，不能因手机本地 DNS 不通就提前判定整条链路失败。
            report.append("DNS — 检测到 ${configuredProxy.type()} 代理，目标域名可能由代理侧解析")
        } else {
            val dnsStart = System.nanoTime()
            val dns = try {
                // long：诊断与媒体请求共用 OkHttp DNS，DoH 可用时要如实显示回退结果，不能只测系统 DNS。
                if (client.dns === SmartDns) {
                    SmartDns.lookupWithDiagnostics(host)
                } else {
                    SmartDns.DiagnosticLookup(client.dns.lookup(host), "OkHttp DNS", wasCached = false, usedDohFallback = false)
                }
            } catch (error: Exception) {
                report.append("DNS ✗ $host：${diagnosticFailure(error)}")
                return@withContext report.toString()
            }
            val dnsElapsed = elapsedMs(dnsStart)
            val addresses = dns.addresses.distinct()
            if (addresses.isEmpty()) return@withContext "DNS ✗ $host：解析器没有返回地址"
            val resolver = buildString {
                append(dns.resolver)
                if (dns.wasCached) append("（缓存命中）")
                if (dns.usedDohFallback) append("（系统 DNS 不可用，使用 DoH 回退）")
            }
            report.append("DNS ✓ $resolver · ${addresses.size} 个地址（${dnsElapsed}ms）")
            report.append("\n地址：${addresses.take(MAX_DIAGNOSTIC_ADDRESSES).joinToString { it.hostAddress.orEmpty() }}")
            if (addresses.size > MAX_DIAGNOSTIC_ADDRESSES) report.append(" 等 ${addresses.size} 个")
        }

        val trace = DiagnosticConnectionTrace()
        val diagnosticClient = client.newBuilder()
            // long：诊断必须看单次真实连接结果，避免重试拦截器掩盖首个失败或让用户等待多轮退避。
            .connectionPool(ConnectionPool())
            .callTimeout(DIAGNOSTIC_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .eventListener(trace)
            .apply { interceptors().removeAll { it is RetryInterceptor } }
            .build()
        val publicInfoUrl = url.newBuilder()
            .encodedPath(url.encodedPath.trimEnd('/') + "/System/Info/Public")
            .query(null)
            .fragment(null)
            .build()
        val requestStart = System.nanoTime()
        try {
            diagnosticClient.newCall(Request.Builder().url(publicInfoUrl).get().build()).execute().use { response ->
                trace.lines().forEach { report.append("\n").append(it) }
                if (url.isHttps && !trace.tlsSucceeded() && trace.lines().none { it.startsWith("TLS ⚠") }) {
                    report.append("\nTLS ✓ HTTPS 握手已完成")
                }
                val code = response.code
                report.append("\n").append(httpStatusMessage(code))
                    .append("（${elapsedMs(requestStart)}ms）")
            }
        } catch (error: Exception) {
            trace.lines().forEach { report.append("\n").append(it) }
            if (hasDnsFailure(error)) report.append("\nDNS ✗ 请求路径解析失败")
            if (url.isHttps && !trace.tlsSucceeded() && trace.lines().none { it.startsWith("TLS ✗") }) {
                val tlsLine = when {
                    hasTlsFailure(error) -> "TLS ✗ ${diagnosticFailure(error)}"
                    trace.lines().any { it.startsWith("TCP ✗") } -> "TLS — TCP 连接未建立"
                    else -> "TLS — 未能确认握手"
                }
                report.append("\n").append(tlsLine)
            }
            report.append("\nHTTP ✗ 未取得响应：${diagnosticFailure(error)}")
        } finally {
            // long：诊断使用独立连接池，完成后立即释放，避免登录失败检查留下空闲套接字。
            diagnosticClient.connectionPool.evictAll()
        }
        report.toString()
    }

    /** long：读取真实 OkHttp 请求事件，代理环境下也不会把代理端口误判成 Emby 服务端口。 */
    private class DiagnosticConnectionTrace : EventListener() {
        private val clock = AtomicLong()
        private val startedConnections = mutableMapOf<String, Long>()
        private val events = mutableListOf<String>()
        private var tlsHandshakeSucceeded = false

        @Synchronized
        override fun dnsStart(call: Call, domainName: String) {
            clock.set(System.nanoTime())
        }

        @Synchronized
        override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) {
            events += "DNS 请求路径解析 $domainName · ${inetAddressList.size} 个地址（${elapsedMs(clock.get())}ms）"
        }

        @Synchronized
        override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
            val key = connectionKey(inetSocketAddress, proxy)
            startedConnections[key] = System.nanoTime()
            events += "TCP 尝试 ${inetSocketAddress.hostString}:${inetSocketAddress.port}（${proxy.type()}）"
        }

        @Synchronized
        override fun connectEnd(
            call: Call,
            inetSocketAddress: InetSocketAddress,
            proxy: Proxy,
            protocol: Protocol?,
        ) {
            val key = connectionKey(inetSocketAddress, proxy)
            val startedAt = startedConnections.remove(key)
            val elapsed = startedAt?.let { elapsedMs(it) }?.let { " · ${it}ms" }.orEmpty()
            events += "TCP ✓ ${inetSocketAddress.hostString}:${inetSocketAddress.port}$elapsed"
        }

        @Synchronized
        override fun connectFailed(
            call: Call,
            inetSocketAddress: InetSocketAddress,
            proxy: Proxy,
            protocol: Protocol?,
            ioe: IOException,
        ) {
            startedConnections.remove(connectionKey(inetSocketAddress, proxy))
            val stage = if (hasTlsFailure(ioe)) "TLS" else "TCP"
            events += "$stage ✗ ${inetSocketAddress.hostString}:${inetSocketAddress.port}（${diagnosticFailure(ioe)}）"
        }

        @Synchronized
        override fun secureConnectStart(call: Call) {
            clock.set(System.nanoTime())
        }

        @Synchronized
        override fun secureConnectEnd(call: Call, handshake: Handshake?) {
            tlsHandshakeSucceeded = handshake != null
            events += if (handshake != null) {
                "TLS ✓ HTTPS 握手完成（${elapsedMs(clock.get())}ms）"
            } else {
                "TLS ⚠ HTTPS 连接没有握手信息"
            }
        }

        @Synchronized
        fun lines(): List<String> = events.toList()

        @Synchronized
        fun tlsSucceeded(): Boolean = tlsHandshakeSucceeded

        private fun connectionKey(address: InetSocketAddress, proxy: Proxy): String =
            "${address.hostString}:${address.port}:${proxy.type()}"
    }

    suspend fun authenticate(
        serverInput: String,
        username: String,
        password: String,
        deviceId: String,
        forRoute: Boolean = false,
    ): AuthResult {
        val body = json.encodeToString(LoginBody.serializer(), LoginBody(username, password))
        val request = Request.Builder()
            .url(url(serverInput, "/Users/AuthenticateByName"))
            .header("X-Emby-Authorization", authorization(deviceId))
            .post(body.toRequestBody(JSON_MEDIA))
            .build()
        // long：新增或重验账号只能使用表单里的凭据，不能附带同一服务器另一账号的令牌。
        return json.decodeFromString(AuthResult.serializer(), execute(request, mirrorActiveIdentity = false, forRoute = forRoute))
    }

    internal suspend fun updatePassword(session: Session, current: String, replacement: String) {
        val body = buildJsonObject {
            put("CurrentPw", current)
            put("NewPw", replacement)
        }
        val request = Request.Builder()
            .url(url(session.serverUrl, "/Users/${session.userId}/Password"))
            .tag(Session::class.java, session)
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        execute(request)
    }

    internal suspend fun libraryCounts(session: Session): LibraryCounts {
        val request = Request.Builder()
            .url(url(session.serverUrl, "/Items/Counts", "UserId" to session.userId))
            .tag(Session::class.java, session)
            .get()
            .build()
        return decode(request, LibraryCounts.serializer())
    }

    /** Emby has no /Users/Me route; validating the token against the known user id is the portable check. */
    suspend fun currentUser(session: Session, forRoute: Boolean = false): UserInfo {
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/Users/${session.userId}",
                    "api_key" to session.token,
                ),
            )
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return json.decodeFromString(UserInfo.serializer(), execute(request, forRoute = forRoute))
    }

    /**
     * Announces this client's playback capabilities. Some servers (or the gateway in front of
     * them) reject PlaybackInfo with 503 "playback client identity unavailable" until the
     * session has been registered here.
     */
    suspend fun registerCapabilities(session: Session) {
        val payload = buildJsonObject {
            putJsonArray("PlayableMediaTypes") {
                add(kotlinx.serialization.json.JsonPrimitive("Video"))
                add(kotlinx.serialization.json.JsonPrimitive("Audio"))
            }
            putJsonArray("SupportedCommands") {
                add(kotlinx.serialization.json.JsonPrimitive("Play"))
                add(kotlinx.serialization.json.JsonPrimitive("Pause"))
                add(kotlinx.serialization.json.JsonPrimitive("Seek"))
                add(kotlinx.serialization.json.JsonPrimitive("Stop"))
            }
            put("SupportsMediaControl", true)
            put("SupportsPersistentIdentifier", true)
        }
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/Sessions/Capabilities/Full",
                    "api_key" to session.token,
                ),
            )
            .header("X-Emby-Token", session.token)
            .header("X-Emby-Authorization", authorization(session.deviceId))
            .post(json.encodeToString(JsonObject.serializer(), payload).toRequestBody(JSON_MEDIA))
            .build()
        execute(request)
    }

    suspend fun views(session: Session): QueryResult {
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/Users/${session.userId}/Views",
                    "api_key" to session.token,
                ),
            )
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, QueryResult.serializer())
    }

    internal suspend fun carouselPool(session: Session, source: HomeCarouselSource): QueryResult =
        decode(carouselRequest(session, source), QueryResult.serializer())

    internal fun carouselRequest(session: Session, source: HomeCarouselSource): Request {
        val sortBy = when (source) {
            HomeCarouselSource.RANDOM_UNWATCHED -> "Random"
            HomeCarouselSource.LATEST -> "DateCreated,SortName"
            HomeCarouselSource.TOP_RATED_UNWATCHED -> "CommunityRating,SortName"
            HomeCarouselSource.RECENT_SERIES -> "DateLastContentAdded,SortName"
        }
        val random = source == HomeCarouselSource.RANDOM_UNWATCHED
        val topRated = source == HomeCarouselSource.TOP_RATED_UNWATCHED
        // long：每个来源都只查询当前账号。高分从 7 分开始，剧集更新按新集入库时间抽取整剧。
        return itemsRequest(
            session,
            "IncludeItemTypes" to if (source == HomeCarouselSource.RECENT_SERIES) "Series" else "Movie,Series",
            "Filters" to if (random || topRated) "IsUnplayed" else null,
            "MinCommunityRating" to if (topRated) CAROUSEL_MIN_RATING.toString() else null,
            "SortBy" to sortBy,
            "SortOrder" to if (random) null else "Descending",
            "Recursive" to "true",
            "StartIndex" to "0",
            "Limit" to "20",
            // long：轮播卡片与 Hills 首页需要评分、年份、封面比例和媒体 ID，缓存结果也供外链与下载能力读取。
            "Fields" to "ProductionYear,PrimaryImageAspectRatio,CommunityRating,Overview,OfficialRating,Genres,ProviderIds,CanDownload",
            "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo",
            "ImageTypeLimit" to "1",
            "ImageTypes" to "Primary,Backdrop",
        )
    }

    suspend fun latest(session: Session, parentId: String, limit: Int = 20): List<EmbyItem> {
        val request = Request.Builder()
            .url(latestUrl(session, parentId, limit))
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, ListSerializer(EmbyItem.serializer()))
    }

    internal fun latestUrl(session: Session, parentId: String, limit: Int = 20) = url(
        session.serverUrl,
        "/Users/${session.userId}/Items/Latest",
        "ParentId" to parentId,
        "limit" to limit.toString(),
        "ImageTypeLimit" to "1",
        "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo",
        // long：媒体库预览卡片要同时显示年份、评分与海报，条目还需保留下载和外部识别字段。
        "Fields" to "ProductionYear,EndDate,Status,PrimaryImageAspectRatio,CommunityRating,RecursiveItemCount,ProviderIds,CanDelete,Path,CanDownload",
        "api_key" to session.token,
    )

    suspend fun items(
        session: Session,
        parentId: String? = null,
        includeItemTypes: String? = null,
        startIndex: Int = 0,
        limit: Int = 100,
        sortBy: String? = "SortName",
        sortOrder: String = "Ascending",
        recursive: Boolean = false,
        searchTerm: String? = null,
        filters: String? = null,
        fields: String = "PrimaryImageAspectRatio,Overview,RunTimeTicks,SeriesInfo,Status,ProductionYear,CommunityRating",
        enableImages: Boolean = true,
        facets: LibraryFacets = LibraryFacets(),
    ): QueryResult {
        val request = itemsRequest(
            session,
            "ParentId" to parentId,
            "Filters" to filters,
            "IncludeItemTypes" to includeItemTypes,
            "Recursive" to if (recursive) "true" else "false",
            "StartIndex" to startIndex.toString(),
            "Limit" to limit.toString(),
            "SortBy" to sortBy,
            "SortOrder" to sortOrder,
            "SearchTerm" to searchTerm,
            "Fields" to fields,
            "EnableImages" to if (enableImages) null else "false",
            "ImageTypeLimit" to "1",
            "EnableImageTypes" to "Primary",
            *facets.queryParameters().toTypedArray(),
        )
        return decode(request, QueryResult.serializer())
    }

    suspend fun libraryFacet(
        session: Session,
        libraryId: String,
        includeItemTypes: String?,
        facet: LibraryFacet,
    ): List<EmbyItem> {
        val request = Request.Builder()
            .url(url(session.serverUrl, facet.path,
                "UserId" to session.userId,
                "ParentId" to libraryId,
                "IncludeItemTypes" to includeItemTypes,
                "Recursive" to "true",
                "SortBy" to "SortName",
                "SortOrder" to if (facet == LibraryFacet.YEAR) "Descending" else "Ascending",
            ))
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, QueryResult.serializer()).items
    }

    private fun itemsRequest(session: Session, vararg params: Pair<String, String?>): Request =
        Request.Builder()
            .url(url(session.serverUrl, "/Users/${session.userId}/Items", *params, "api_key" to session.token))
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()

    internal suspend fun matchingTitles(
        session: Session,
        providerIds: Map<String, String> = emptyMap(),
        title: String? = null,
        itemType: String = "Movie",
    ): List<EmbyItem> {
        val request = itemsRequest(
            session,
            "IncludeItemTypes" to itemType,
            "Recursive" to "true",
            "Limit" to "24",
            "AnyProviderIdEquals" to providerIds.entries.joinToString(",") { (key, id) -> "$key.$id" }
                .takeIf(String::isNotEmpty),
            "SearchTerm" to title,
            "Fields" to "ProviderIds,ProductionYear,MediaStreams,MediaSources",
            "EnableImages" to "false",
        )
        // long：片源查找按服限时，离线的服务器不会拖住其他来源。
        return decode(request, QueryResult.serializer(), bounded = true).items
    }

    suspend fun search(
        session: Session,
        query: String,
        itemTypes: String,
        startIndex: Int = 0,
        limit: Int = 60,
        includeQuality: Boolean = false,
    ): QueryResult {
        val requestUrl = searchUrl(session, query, itemTypes, startIndex, limit, includeQuality)
        val request = Request.Builder()
            .url(requestUrl)
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, QueryResult.serializer())
    }

    internal fun searchUrl(
        session: Session,
        query: String,
        itemTypes: String,
        startIndex: Int,
        limit: Int,
        includeQuality: Boolean,
    ): okhttp3.HttpUrl {
        require(startIndex >= 0 && limit > 0)
        // long：画质标签随查询批量取回，关闭时保持原响应体积，也无需逐条读取详情。
        val fields = "PrimaryImageAspectRatio,RunTimeTicks,SeriesInfo,ProductionYear,CommunityRating,Status" +
            if (includeQuality) ",MediaStreams" else ""
        // long：服务端按 StartIndex 和 Limit 分页，保留 TotalRecordCount 供每个服务器独立判断是否还有结果。
        return url(
            session.serverUrl,
            "/Users/${session.userId}/Items",
            "SearchTerm" to query,
            "Recursive" to "true",
            "IncludeItemTypes" to itemTypes,
            "StartIndex" to startIndex.toString(),
            "Limit" to limit.toString(),
            "SortBy" to "SortName",
            "Fields" to fields,
            "ImageTypeLimit" to "1",
            "EnableImageTypes" to "Primary",
            "api_key" to session.token,
        )
    }

    suspend fun setPlayed(session: Session, itemId: String, played: Boolean) {
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/Users/${session.userId}/PlayedItems/$itemId",
                    "api_key" to session.token,
                ),
            )
            .apply { if (played) post(EMPTY_BODY) else delete() }
            .build()
        execute(request)
    }

    /** Removes an item from the "continue watching" row. */
    suspend fun hideFromResume(session: Session, itemId: String, hide: Boolean = true) {
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/Users/${session.userId}/Items/$itemId/HideFromResume",
                    "Hide" to hide.toString(),
                    "api_key" to session.token,
                ),
            )
            .post(EMPTY_BODY)
            .build()
        execute(request)
    }

    /** Server-side "continue watching": more accurate than filtering playback positions. */
    suspend fun resume(session: Session, limit: Int = 50): QueryResult {
        val request = Request.Builder()
            .url(resumeUrl(session, limit))
            .get()
            .build()
        return decode(request, QueryResult.serializer())
    }

    internal fun resumeUrl(session: Session, limit: Int = 50) = url(
        session.serverUrl,
        "/Users/${session.userId}/Items/Resume",
        "Fields" to "ProductionYear,EndDate,Status,ProviderIds,CanDelete,Path,CanDownload,Overview,RunTimeTicks,SeriesInfo,Genres,CommunityRating",
        "ImageTypeLimit" to "1",
        "MediaTypes" to "Video",
        "Limit" to limit.toString(),
        "StartIndex" to "0",
        "api_key" to session.token,
    ).newBuilder()
        // long：Emby 将空 ParentId 作为首页续播范围提示，通用 URL 构造器会过滤空参数，需在此保留。
        .addQueryParameter("ParentId", "")
        .build()

    /** Next episode to watch for every in-progress series. */
    suspend fun nextUp(session: Session, limit: Int = 30, seriesId: String? = null): QueryResult {
        val request = Request.Builder()
            .url(nextUpUrl(session, limit, seriesId))
            .tag(Session::class.java, session)
            .get()
            .build()
        return decode(request, QueryResult.serializer())
    }

    internal fun nextUpUrl(session: Session, limit: Int = 30, seriesId: String? = null) = url(
        session.serverUrl,
        "/Shows/NextUp",
        "UserId" to session.userId,
        "SeriesId" to seriesId,
        "Fields" to "ProductionYear,Width,Height,ProviderIds,Overview,ParentId,People,CommunityRating,Chapters,CanDelete,Path,CanDownload,DateCreated,RunTimeTicks,SeriesInfo",
        "EnableResumable" to "false",
        "Limit" to limit.toString(),
        "StartIndex" to "0",
        "EnableImageTypes" to "Primary,Thumb,Backdrop",
        "ImageTypeLimit" to "1",
        "api_key" to session.token,
    )

    /** Items similar to the given one, used by the detail screen. */
    /** Trailers, theme songs and featurettes shown under the detail screen. */
    suspend fun attachments(session: Session, itemId: String): List<MediaAttachment> {
        val results = mutableListOf<MediaAttachment>()
        runCatching {
            val themeRequest = Request.Builder()
                .url(
                    url(
                        session.serverUrl,
                        "/Items/$itemId/ThemeMedia",
                        "UserId" to session.userId,
                        "InheritFromParent" to "true",
                        "api_key" to session.token,
                    ),
                )
                .get()
                .build()
            val theme = decode(themeRequest, ThemeMediaResult.serializer())
            theme.themeVideos.forEach { results += it }
            theme.themeSongs.forEach { results += it }
        }
        runCatching {
            val partsRequest = Request.Builder()
                .url(
                    url(
                        session.serverUrl,
                        "/Videos/$itemId/AdditionalParts",
                        "UserId" to session.userId,
                        "Fields" to "RunTimeTicks",
                        "api_key" to session.token,
                    ),
                )
                .get()
                .build()
            results += decode(partsRequest, QueryResult.serializer()).items
                .map { MediaAttachment(id = it.id, name = it.name, type = it.type) }
        }
        runCatching {
            val specialRequest = Request.Builder()
                .url(
                    url(
                        session.serverUrl,
                        "/Items/$itemId/SpecialFeatures",
                        "UserId" to session.userId,
                        "Fields" to "RunTimeTicks",
                        "api_key" to session.token,
                    ),
                )
                .get()
                .build()
            results += decode(specialRequest, QueryResult.serializer()).items
                .map { MediaAttachment(id = it.id, name = it.name, type = it.type) }
        }
        return results.filter { it.id != null }
    }

    suspend fun thumbnailSet(session: Session, itemId: String, sourceId: String?, width: Int = 320): ThumbnailSet {
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/Items/$itemId/ThumbnailSet",
                    "MediaSourceId" to sourceId,
                    "Width" to width.toString(),
                    "api_key" to session.token,
                ),
            )
            .get()
            .build()
        val result = decode(request, ThumbnailSet.serializer())
        return result.copy(thumbnails = result.thumbnails.sortedBy(ThumbnailFrame::positionTicks))
    }

    fun thumbnailUrl(session: Session, itemId: String, sourceId: String?, frame: ThumbnailFrame): String =
        url(session.serverUrl, "/Items/$itemId/Images/Thumbnail",
            "PositionTicks" to frame.positionTicks.toString(), "MediaSourceId" to sourceId,
            "tag" to frame.imageTag, "maxWidth" to "320", "quality" to "90", "api_key" to session.token).toString()

    /** Reads the per-user home layout Emby stores under DisplayPreferences. */
    suspend fun displayPreferences(session: Session, client: String = "EmbyLite"): DisplayPreferences? {
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/DisplayPreferences/EmbyLite-home",
                    "UserId" to session.userId,
                    "Client" to client,
                    "api_key" to session.token,
                ),
            )
            .get()
            .build()
        return try {
            decode(request, DisplayPreferences.serializer())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    /** 同步首页区块偏好，失败由仓库保留本地选择。 */
    suspend fun saveDisplayPreferences(session: Session, prefs: DisplayPreferences, client: String = "EmbyLite") {
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/DisplayPreferences/EmbyLite-home",
                    "UserId" to session.userId,
                    "Client" to client,
                    "api_key" to session.token,
                ),
            )
            .post(json.encodeToString(DisplayPreferences.serializer(), prefs).toRequestBody(JSON_MEDIA))
            .build()
        execute(request)
    }

    suspend fun personItems(
        session: Session,
        personId: String,
        itemType: String,
        limit: Int = 20,
        startIndex: Int = 0,
    ): QueryResult {
        // long：列表只允许文档定义的作品分类，避免调用方意外发出联合查询后再次折叠分类。
        require(itemType in setOf("Movie", "Series", "Episode")) { "不支持的人物作品类型：$itemType" }
        val request = Request.Builder()
            .url(
                personItemsUrl(session, personId, itemType, limit, startIndex),
            )
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, QueryResult.serializer())
    }

    internal fun personItemsUrl(
        session: Session,
        personId: String,
        itemType: String,
        limit: Int = 20,
        startIndex: Int = 0,
    ) = url(
        session.serverUrl,
        "/Users/${session.userId}/Items",
        "Recursive" to "true",
        "Fields" to "ProductionYear,EndDate,Status,PrimaryImageAspectRatio,CommunityRating,RecursiveItemCount,ProviderIds,CanDelete,Path,CanDownload,Trickplay",
        "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo",
        "ImageTypeLimit" to "1",
        "Limit" to limit.toString(),
        "StartIndex" to startIndex.toString(),
        "SortBy" to "SortName",
        "SortOrder" to "Ascending",
        "IncludeItemTypes" to itemType,
        "PersonIds" to personId,
        "api_key" to session.token,
    )

    suspend fun personDetails(session: Session, personId: String): EmbyItem {
        val request = Request.Builder()
            .url(personDetailsUrl(session, personId))
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, EmbyItem.serializer())
    }

    internal fun personDetailsUrl(session: Session, personId: String) = url(
        session.serverUrl,
        "/Users/${session.userId}/Items/$personId",
        "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo",
        "ImageTypeLimit" to "1",
        "Fields" to "ProviderIds,ExternalUrls,Trickplay",
        "api_key" to session.token,
    )

    suspend fun similar(session: Session, itemId: String, limit: Int = 20): QueryResult {
        val request = Request.Builder()
            .url(similarUrl(session, itemId, limit))
            .get()
            .build()
        return decode(request, QueryResult.serializer())
    }

    internal fun similarUrl(session: Session, itemId: String, limit: Int = 20) = url(
        session.serverUrl,
        "/Items/$itemId/Similar",
        "UserId" to session.userId,
        "Fields" to "ProductionYear,EndDate,Status,CommunityRating,PrimaryImageAspectRatio,RecursiveItemCount,ProviderIds,CanDelete,Path,CanDownload,Overview,RunTimeTicks",
        "Limit" to limit.toString(),
        "ImageTypeLimit" to "1",
        "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo",
        "api_key" to session.token,
    )

    suspend fun boxSetsContaining(session: Session, itemId: String): QueryResult {
        val request = Request.Builder()
            .url(boxSetsContainingUrl(session, itemId))
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, QueryResult.serializer())
    }

    internal fun boxSetsContainingUrl(session: Session, itemId: String) = url(
        session.serverUrl,
        "/Users/${session.userId}/Items",
        "Recursive" to "true",
        "Fields" to "ProductionYear,EndDate,Status,PrimaryImageAspectRatio,CommunityRating,RecursiveItemCount,ProviderIds,CanDelete,Path,CanDownload,Trickplay",
        "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo",
        "ImageTypeLimit" to "1",
        "Limit" to "20",
        "StartIndex" to "0",
        "SortBy" to "SortName",
        "SortOrder" to "Ascending",
        "IncludeItemTypes" to "BoxSet",
        "ListItemIds" to itemId,
        "api_key" to session.token,
    )

    suspend fun favorites(session: Session, limit: Int = 200, startIndex: Int = 0): QueryResult {
        val request = Request.Builder()
            .url(
                favoritesUrl(session, limit, startIndex),
            )
            // long：聚合收藏可能读取非当前账号，绑定来源会话才能补齐该账号的 Emby 客户端身份头。
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, QueryResult.serializer())
    }

    internal fun favoritesUrl(session: Session, limit: Int = 200, startIndex: Int = 0) = url(
        session.serverUrl,
        "/Users/${session.userId}/Items",
        "Filters" to "IsFavorite",
        "Recursive" to "true",
        "IncludeItemTypes" to "Movie,Series,Episode,Video,MusicVideo,Audio,BoxSet",
        "Limit" to limit.toString(),
        "StartIndex" to startIndex.toString(),
        "SortBy" to "SortName",
        "Fields" to "PrimaryImageAspectRatio,Overview,RunTimeTicks,SeriesInfo",
        "ImageTypeLimit" to "1",
        "EnableImageTypes" to "Primary",
        "api_key" to session.token,
    )

    suspend fun setFavorite(session: Session, itemId: String, favorite: Boolean) {
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/Users/${session.userId}/FavoriteItems/$itemId",
                    "api_key" to session.token,
                ),
            )
            .header("X-Emby-Token", session.token)
            .apply {
                if (favorite) post("".toRequestBody(JSON_MEDIA)) else delete()
            }
            .build()
        execute(request)
    }

    suspend fun seasons(session: Session, seriesId: String, bounded: Boolean = false): List<EmbyItem> {
        val request = Request.Builder()
            .url(seasonsUrl(session, seriesId))
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, QueryResult.serializer(), bounded).items
    }

    internal fun seasonsUrl(session: Session, seriesId: String) = url(
        session.serverUrl,
        "/Shows/$seriesId/Seasons",
        "UserId" to session.userId,
        "Fields" to "PrimaryImageAspectRatio,RecursiveItemCount,ProviderIds,ExternalUrls,CanDelete,Path",
        "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo",
        "ImageTypeLimit" to "1",
        "api_key" to session.token,
    )

    suspend fun episodes(session: Session, seriesId: String, startIndex: Int = 0, limit: Int = 300, seasonId: String? = null, bounded: Boolean = false): QueryResult {
        val request = Request.Builder()
            .url(episodesUrl(session, seriesId, startIndex, limit, seasonId))
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, QueryResult.serializer(), bounded)
    }

    internal fun episodesUrl(
        session: Session,
        seriesId: String,
        startIndex: Int = 0,
        limit: Int = 300,
        seasonId: String? = null,
    ) = url(
        session.serverUrl,
        "/Shows/$seriesId/Episodes",
        "UserId" to session.userId,
        "SeasonId" to seasonId,
        "Fields" to "ProductionYear,PremiereDate,Overview,Chapters,Width,Height,ProviderIds,ParentId,People,CommunityRating,CanDelete,Path,CanDownload,DateCreated,Trickplay,RunTimeTicks,SeriesInfo",
        "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo",
        "ImageTypeLimit" to "1",
        // long：长季仍按分页游标完整读取，不让单次请求上限截断季末剧集。
        "StartIndex" to startIndex.toString(),
        "Limit" to limit.toString(),
        "api_key" to session.token,
    )

    suspend fun item(
        session: Session,
        itemId: String,
        // long：详情页一次读取所需字段，多版本统计可只请求媒体源。
        fields: String = "Overview,RunTimeTicks,SeriesInfo,People,Studios,ExternalUrls,ProviderIds,Taglines,OfficialRating,CommunityRating,MediaSources,Chapters,Genres,Status,PremiereDate,DateCreated,CanDownload,CanDelete,Trickplay",
        bounded: Boolean = false,
    ): EmbyItem {
        val request = Request.Builder()
            .url(itemUrl(session, itemId, fields))
            .tag(Session::class.java, session)
            .header("X-Emby-Token", session.token)
            .get()
            .build()
        return decode(request, EmbyItem.serializer(), bounded)
    }

    internal fun itemUrl(
        session: Session,
        itemId: String,
        fields: String = "Overview,RunTimeTicks,SeriesInfo,People,Studios,ExternalUrls,ProviderIds,Taglines,OfficialRating,CommunityRating,MediaSources,Chapters,Genres,Status,PremiereDate,DateCreated,CanDownload,CanDelete,Trickplay",
    ) = url(
        session.serverUrl,
        "/Users/${session.userId}/Items/$itemId",
        "EnableImageTypes" to "Primary,Backdrop,Thumb,Logo",
        "ImageTypeLimit" to "1",
        "Fields" to fields,
        "api_key" to session.token,
    )

    internal fun originalDownloadRequest(session: Session, itemId: String, sourceId: String): Request {
        // long：合并版本需要同时指定详情条目和片源 ID，只传条目会下载默认版本。
        val target = normalizeBase(session.serverUrl).toHttpUrl().newBuilder()
            .addPathSegment("Items")
            .addPathSegment(itemId)
            .addPathSegment("Download")
            .addQueryParameter("mediaSourceId", sourceId)
            .build()
        return Request.Builder().url(target).header("Accept-Encoding", "identity")
            .apply { identityHeaders(session).forEach { (key, value) -> header(key, value) } }
            .build()
    }

    suspend fun playbackInfo(
        session: Session,
        itemId: String,
        forceTranscode: Boolean,
        maxBitrate: Long = MAX_BITRATE,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int? = null,
        maxHeight: Int? = null,
        mediaSourceId: String? = null,
        audioOnly: Boolean = false,
    ): PlaybackInfoResponse {
        // Emby clients put every business parameter in the query string and send only the
        // DeviceProfile in the body; some gateways reject requests that differ from that shape.
        val body = buildJsonObject {
            put(
                "DeviceProfile",
                deviceProfile(
                    allowDirectPlay = !forceTranscode,
                    maxBitrate = maxBitrate,
                    maxHeight = maxHeight.takeUnless { audioOnly },
                    audioOnly = audioOnly,
                ),
            )
        }
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/Items/$itemId/PlaybackInfo",
                    "UserId" to session.userId,
                    "IsPlayback" to "true",
                    "MaxStreamingBitrate" to maxBitrate.toString(),
                    "MediaSourceId" to mediaSourceId,
                    "AudioStreamIndex" to audioStreamIndex?.toString(),
                    "SubtitleStreamIndex" to (subtitleStreamIndex ?: -1).toString(),
                    "DeviceId" to session.deviceId,
                    "api_key" to session.token,
                ),
            )
            .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON_MEDIA))
            .build()
        return runCatching { decode(request, PlaybackInfoResponse.serializer()) }
            .recoverCatching { error ->
                // Some servers reject the full DeviceProfile (400/422). Retry without it, then
                // with the smallest body Emby accepts, before surfacing the failure.
                val code = (error as? EmbyException)?.code
                if (code !in listOf(400, 422, 500)) throw error
                android.util.Log.w("EmbyDebug", "PlaybackInfo rejected ($code), retrying without profile")
                val minimal = buildJsonObject { put("UserId", session.userId) }
                val retry = request.newBuilder()
                    .post(json.encodeToString(JsonObject.serializer(), minimal).toRequestBody(JSON_MEDIA))
                    .build()
                decode(retry, PlaybackInfoResponse.serializer())
            }
            .getOrThrow()
    }

    suspend fun reportStart(session: Session, plan: PlaybackPlan, positionTicks: Long) {
        postReport(session, "/Sessions/Playing", plan, positionTicks)
    }

    suspend fun reportProgress(session: Session, plan: PlaybackPlan, positionTicks: Long, paused: Boolean) {
        postReport(
            session = session,
            path = "/Sessions/Playing/Progress",
            plan = plan,
            positionTicks = positionTicks,
            paused = paused,
            eventName = if (paused) "Pause" else "TimeUpdate",
        )
    }

    suspend fun reportUnpause(session: Session, plan: PlaybackPlan, positionTicks: Long) {
        postReport(session, "/Sessions/Playing/Progress", plan, positionTicks, paused = false, eventName = "Unpause")
    }

    suspend fun reportStop(session: Session, plan: PlaybackPlan, positionTicks: Long) {
        postReport(session, "/Sessions/Playing/Stopped", plan, positionTicks)
    }

    private suspend fun postReport(
        session: Session,
        path: String,
        plan: PlaybackPlan,
        positionTicks: Long,
        paused: Boolean = false,
        eventName: String? = null,
    ) {
        val body = buildJsonObject {
            // Emby writes EventName unconditionally; start/stop reports carry an explicit null
            // and servers distinguish them by path only.
            if (eventName == null) {
                put("EventName", kotlinx.serialization.json.JsonNull)
            } else {
                put("EventName", eventName)
            }
            put("VolumeLevel", 100)
            put("IsMuted", false)
            put("PlaybackRate", 1.0)
            put("ItemId", plan.itemId)
            put("MediaSourceId", plan.mediaSourceId)
            put("PlaySessionId", plan.playSessionId)
            put("PositionTicks", positionTicks)
            put("IsPaused", paused)
            put("CanSeek", true)
            put("PlayMethod", if (plan.transcode) "Transcode" else "DirectPlay")
        }
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    path,
                    "api_key" to session.token,
                ),
            )
            .header("X-Emby-Token", session.token)
            .header("X-Emby-Authorization", authorization(session.deviceId))
            .post(json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON_MEDIA))
            .build()
        runCatching { execute(request) }
    }

    fun directStreamUrl(
        session: Session,
        itemId: String,
        mediaSourceId: String?,
        playSessionId: String?,
        etag: String? = null,
    ): String = url(
        session.serverUrl,
        "/videos/$itemId/stream",
        // Emby clients build this URL with a capitalised "Static" and include the ETag.
        "Static" to "true",
        "mediaSourceId" to mediaSourceId,
        "PlaySessionId" to playSessionId,
        "DeviceId" to session.deviceId,
        "Tag" to etag,
        "api_key" to session.token,
    ).toString()

    internal fun audioOnlyStreamUrl(
        session: Session,
        itemId: String,
        mediaSourceId: String?,
        playSessionId: String?,
        audioStreamIndex: Int?,
        bitrateKbps: Int,
    ): String = url(
        session.serverUrl,
        "/audio/$itemId/main.m3u8",
        // long：Emby 的音频 HLS 保留客户端 seek；渐进式 MP3 转码必须每次拖动都重新开服务端流。
        "Container" to "ts",
        "Static" to "false",
        "EnableAutoStreamCopy" to "false",
        "MediaSourceId" to mediaSourceId,
        "PlaySessionId" to playSessionId,
        "DeviceId" to session.deviceId,
        "AudioCodec" to "aac",
        "AudioBitRate" to bitrateKbps.coerceIn(32, 320).times(1_000).toString(),
        "MaxAudioChannels" to "2",
        "AudioStreamIndex" to audioStreamIndex?.toString(),
        "api_key" to session.token,
    ).toString()

    /** Stops a running transcode so the server does not keep an encoder alive. */
    suspend fun releaseTranscoding(session: Session, playSessionId: String?) {
        if (playSessionId.isNullOrBlank()) return
        val request = Request.Builder()
            .url(
                url(
                    session.serverUrl,
                    "/Videos/ActiveEncodings",
                    "PlaySessionId" to playSessionId,
                    "DeviceId" to session.deviceId,
                    "api_key" to session.token,
                ),
            )
            .delete()
            .build()
        runCatching { execute(request) }
    }

    fun subtitleUrl(session: Session, itemId: String, mediaSourceId: String?, streamIndex: Int, format: String = "vtt"): String =
        url(
            session.serverUrl,
            "/Videos/$itemId/$mediaSourceId/Subtitles/$streamIndex/Stream.$format",
            "api_key" to session.token,
        ).toString()

    fun absoluteUrl(session: Session, pathOrUrl: String): String =
        if (pathOrUrl.startsWith("http://", true) || pathOrUrl.startsWith("https://", true)) {
            pathOrUrl
        } else {
            normalizeBase(session.serverUrl) + pathOrUrl
        }

    private fun playbackInfoBody(
        session: Session,
        forceTranscode: Boolean,
        maxBitrate: Long,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
        maxHeight: Int?,
        audioOnly: Boolean = false,
    ): JsonObject = buildJsonObject {
        put("UserId", session.userId)
        put("MaxStreamingBitrate", maxBitrate)
        put("EnableDirectPlay", !forceTranscode)
        put("EnableDirectStream", !forceTranscode)
        put("EnableTranscoding", true)
        audioStreamIndex?.let { put("AudioStreamIndex", it) }
        // -1 tells Emby not to burn subtitles into the stream. Burning forces a full video
        // transcode (TranscodeReasons=SubtitleCodecNotSupported) and is unusable on servers
        // whose ffmpeg is unavailable; the client renders subtitles itself instead.
        put("SubtitleStreamIndex", subtitleStreamIndex ?: -1)
        put(
            "DeviceProfile",
            deviceProfile(
                allowDirectPlay = !forceTranscode,
                maxBitrate = maxBitrate,
                maxHeight = maxHeight,
                audioOnly = audioOnly,
            ),
        )
    }

    private fun deviceProfile(
        allowDirectPlay: Boolean,
        maxBitrate: Long,
        maxHeight: Int? = null,
        audioOnly: Boolean = false,
    ): JsonObject =
        buildJsonObject {
            val caps = DeviceCapabilities.of(appContext)
            put("Name", "Emby Android")
            put("MaxStreamingBitrate", maxBitrate)
            put("MaxStaticBitrate", maxBitrate)
            put("MusicStreamingTranscodingBitrate", 384000)
            putJsonArray("DirectPlayProfiles") {
                if (allowDirectPlay && !audioOnly) {
                    addJsonObject {
                        put("Container", "mp4,m4v,mkv,mov,webm,ts,flv,avi,wmv,mpg,mpeg")
                        put("Type", "Video")
                        put("VideoCodec", caps.videoCodecParam)
                        put("AudioCodec", caps.audioCodecParam)
                        // Devices that render Dolby Vision keep the source instead of being forced
                        // through a tone-mapped transcode.
                        caps.dolbyVisionCodecTag?.let { put("VideoCodecTag", it) }
                    }
                }
                if (allowDirectPlay) {
                    addJsonObject {
                        put("Container", "mp3,aac,m4a,flac,ogg,opus,wav,mka")
                        put("Type", "Audio")
                        put("AudioCodec", caps.audioCodecParam)
                        put("MaxAudioChannels", caps.maxAudioChannels.toString())
                    }
                }
            }
            putJsonArray("TranscodingProfiles") {
                if (!audioOnly) {
                    addJsonObject {
                        put("Container", "ts")
                        put("Type", "Video")
                        put("VideoCodec", "h264")
                        put("AudioCodec", "aac,mp3")
                        put("Protocol", "hls")
                        put("Context", "Streaming")
                        put("MaxAudioChannels", "2")
                        put("MinSegments", 2)
                        put("BreakOnNonKeyFrames", true)
                    }
                    addJsonObject {
                        put("Container", "mp4")
                        put("Type", "Video")
                        put("VideoCodec", "h264")
                        put("AudioCodec", "aac,mp3")
                        put("Protocol", "http")
                        put("Context", "Streaming")
                    }
                    addJsonObject {
                        put("Container", "mp3")
                        put("Type", "Audio")
                        put("AudioCodec", "mp3")
                        put("Protocol", "http")
                        put("Context", "Streaming")
                    }
                } else {
                    addJsonObject {
                        put("Container", "ts")
                        put("Type", "Audio")
                        put("AudioCodec", "aac")
                        put("Protocol", "hls")
                        put("Context", "Streaming")
                        put("MaxAudioChannels", "2")
                    }
                }
            }
            // Declare text subtitle support so Emby serves them as external tracks instead of
            // burning them into the video (burning forces a full transcode).
            putJsonArray("SubtitleProfiles") {
                listOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt", "ttml", "mov_text").forEach { format ->
                    addJsonObject {
                        put("Format", format)
                        put("Method", "External")
                        put("Protocol", "File")
                    }
                }
                // long：PGS 可从直连 MKV 解码，服务器无需为此把字幕烧录到视频。
                pgsCodecs.forEach { format ->
                    addJsonObject {
                        put("Format", format)
                        put("Method", "Embed")
                    }
                }
            }
            putJsonArray("CodecProfiles") {
                addJsonObject {
                    put("Type", "Audio")
                    put("Codec", "truehd,mlp,dts,dca,ac3,eac3,eac3_core,opus,aac,flac")
                    putJsonArray("Conditions") {
                        addJsonObject {
                            put("Condition", "LessThanEqual")
                            put("Property", "AudioChannels")
                            put("Value", caps.maxAudioChannels.toString())
                            put("IsRequired", false)
                        }
                    }
                }
                if (maxHeight != null) {
                    addJsonObject {
                        put("Type", "Video")
                        put("Codec", "h264,hevc")
                        putJsonArray("Conditions") {
                            addJsonObject {
                                put("Condition", "LessThanEqual")
                                put("Property", "Height")
                                put("Value", maxHeight.toString())
                                put("IsRequired", false)
                            }
                        }
                    }
                }
            }
            putJsonArray("ContainerProfiles") {}
            putJsonArray("ResponseProfiles") {}
        }

    private fun url(base: String, path: String, vararg query: Pair<String, String?>): HttpUrl {
        val builder = (normalizeBase(base) + path).toHttpUrl().newBuilder()
        query.forEach { (key, value) ->
            if (!value.isNullOrBlank()) builder.addQueryParameter(key, value)
        }
        return builder.build()
    }

    private suspend fun <T> decode(request: Request, serializer: KSerializer<T>, bounded: Boolean = false): T {
        val text = execute(request, forRoute = bounded)
        return json.decodeFromString(serializer, text)
    }

    /**
     * Emby clients send the same identity both as query parameters and as headers, and some
     * gateways only accept requests that carry a full client identity. Mirrored here for
     * every same-origin request once a session exists.
     */
    private fun identityHeaders(session: Session): Map<String, String> = mapOf(
        "X-Emby-Authorization" to authorization(session.deviceId),
        "X-Emby-Client" to clientName,
        "X-Emby-Device-Name" to DEVICE_NAME,
        "X-Emby-Device-Id" to session.deviceId,
        "X-Emby-Client-Version" to clientVersion,
        "X-Emby-Language" to "zh-cn",
        "X-Emby-Token" to session.token,
    )

    private fun withIdentity(request: Request): Request {
        val session = request.tag(Session::class.java) ?: currentSession() ?: return request
        if (!sameOrigin(session.serverUrl, request.url.toString())) return request
        val url = request.url
        // long：在同一服务器管理不同账号时，显式传入的令牌优先，避免被当前账号覆盖。
        val explicitToken = request.header("X-Emby-Token") ?: url.queryParameter("api_key")
        if (explicitToken != null && explicitToken != session.token) return request
        val queryBuilder = url.newBuilder()
        // Duplicated query parameters make Emby fail with "Guid should contain 32 digits",
        // so only add what the request does not already carry.
        if (url.queryParameter("UserId") == null) {
            queryBuilder.addQueryParameter("UserId", session.userId)
        }
        // Emby clients always request JSON responses explicitly.
        if (url.queryParameter("reqformat") == null) {
            queryBuilder.addQueryParameter("reqformat", "json")
        }
        identityHeaders(session).forEach { (name, value) ->
            if (url.queryParameter(name) == null) queryBuilder.addQueryParameter(name, value)
        }
        val builder = request.newBuilder().url(queryBuilder.build())
        identityHeaders(session).forEach { (name, value) ->
            if (name != "User-Agent" || request.header("User-Agent") == null) builder.header(name, value)
        }
        return builder.build()
    }

    private fun sameOrigin(base: String, target: String): Boolean {
        val a = runCatching { normalizeBase(base).toHttpUrl() }.getOrNull() ?: return false
        val b = runCatching { target.toHttpUrl() }.getOrNull() ?: return false
        return a.host == b.host && a.port == b.port && a.scheme == b.scheme
    }

    private suspend fun execute(
        request: Request,
        mirrorActiveIdentity: Boolean = true,
        forRoute: Boolean = false,
        requestClient: OkHttpClient = if (forRoute) routeClient else apiClient,
    ): String = withContext(Dispatchers.IO) {
        val finalRequest = if (mirrorActiveIdentity) withIdentity(request) else request
        val call = requestClient.newCall(finalRequest)
        suspendCancellableCoroutine { continuation ->
            // long：页面切换或新筛选取消请求时，同步 OkHttp 调用也要收到取消，及时释放连接和 IO 线程。
            continuation.invokeOnCancellation { call.cancel() }
            try {
                val text = call.execute().use { response ->
                    // long：请求 URL 可能在查询参数或路径里带凭据，只记录方法和状态码。
                    httpLog(false, safeHttpLog(finalRequest, response.code))
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        httpLog(true, "request failed status=${response.code}")
                        val safeUrl = request.url.newBuilder()
                            .username("")
                            .password("")
                            .encodedPath("/")
                            .query(null)
                            .fragment(null)
                            .build()
                            .toString()
                        throw EmbyException(response.code, text.take(400), safeUrl)
                    }
                    text
                }
                continuation.resume(text)
            } catch (failure: Exception) {
                continuation.resumeWithException(failure)
            }
        }
    }

    private fun authorization(deviceId: String): String =
        "MediaBrowser Client=\"$clientName\", Device=\"$DEVICE_NAME\", DeviceId=\"$deviceId\", " +
            "Version=\"$clientVersion\""

    @Serializable
    private data class LoginBody(
        @kotlinx.serialization.SerialName("Username") val username: String,
        @kotlinx.serialization.SerialName("Pw") val password: String,
    )

    companion object {
        private const val MAX_DIAGNOSTIC_ADDRESSES = 4
        private const val DIAGNOSTIC_CALL_TIMEOUT_SECONDS = 12L

        /** Default cap when the user has not chosen one: 4K remux friendly. */
        const val MAX_BITRATE: Long = 120_000_000L

        /** Highest cap offered in settings. */
        const val MAX_BITRATE_LIMIT: Long = 200_000_000L

        /** Sent when the user picks "unlimited": effectively no cap for Emby. */
        const val UNLIMITED_BITRATE: Long = 500_000_000L
        const val CLIENT_NAME = "Emby"
        const val DEVICE_NAME = "Android"
        const val CLIENT_VERSION = "1.8.2"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val EMPTY_BODY = "{}".toRequestBody(JSON_MEDIA)

        private fun httpStatusMessage(code: Int): String = when (code) {
            in 200..299 -> "HTTP ✓ Emby 公共接口返回 $code"
            401, 403 -> "HTTP ✗ 公共接口被要求认证或被网关拒绝（$code）"
            404 -> "HTTP ✗ 找不到 /System/Info/Public（$code），请检查反向代理路径"
            in 300..399 -> "HTTP ⚠ 接口仍返回重定向（$code），请核对服务地址"
            in 500..599 -> "HTTP ✗ Emby 服务或反向代理返回错误（$code）"
            else -> "HTTP ✗ 公共接口返回 $code"
        }

        private fun diagnosticFailure(error: Throwable): String {
            val causes = generateSequence(error) { it.cause }.take(12).toList()
            return when {
                causes.any { it is UnknownHostException } -> "DNS 无法解析"
                causes.any { it is SSLException || it is CertificateException } -> "TLS 握手或证书校验失败"
                causes.any { it is SocketTimeoutException || it is java.io.InterruptedIOException } -> "连接或响应超时"
                causes.any { it is java.net.ConnectException } -> "目标端口拒绝连接"
                causes.any { it is java.net.NoRouteToHostException } -> "没有到目标地址的网络路由"
                else -> "网络请求失败（${causes.lastOrNull()?.javaClass?.simpleName ?: error.javaClass.simpleName}）"
            }
        }

        private fun hasTlsFailure(error: Throwable): Boolean =
            generateSequence(error) { it.cause }.take(12).any { it is SSLException || it is CertificateException }

        private fun hasDnsFailure(error: Throwable): Boolean =
            generateSequence(error) { it.cause }.take(12).any { it is UnknownHostException }

        private fun selectedProxy(client: OkHttpClient, url: HttpUrl): Proxy? {
            client.proxy?.let { configured -> return configured.takeUnless { it.type() == Proxy.Type.DIRECT } }
            return runCatching {
                client.proxySelector.select(url.toUri())
                    .firstOrNull { it.type() != Proxy.Type.DIRECT }
                    ?.takeUnless { it.type() == Proxy.Type.DIRECT }
            }.getOrNull()
        }

        private fun elapsedMs(startedAtNanos: Long): Long =
            ((System.nanoTime() - startedAtNanos).coerceAtLeast(0) / 1_000_000L)

        /**
         * Accepts "ip:port", "http://host:8096" or a URL with trailing slashes.
         *
         * When the scheme is missing we pick one instead of always assuming plain http:
         * LAN/loopback addresses keep http (Emby's default 8096), while public domains
         * default to https so a reverse proxy served over TLS is not hit with a wrong
         * request (which surfaces as HTTP 405).
         */
        fun normalizeBase(input: String): String {
            val trimmed = input.trim().trimEnd('/')
            return when {
                trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                trimmed.isBlank() -> trimmed
                looksLikeLocalHost(trimmed) -> "http://$trimmed"
                else -> "https://$trimmed"
            }
        }

        /** True for IPs in private ranges, loopback, and hostnames without a dot. */
        private fun looksLikeLocalHost(value: String): Boolean {
            val host = value
                .substringAfter("://")
                .substringBefore('/')
                .substringBefore(':')
                .lowercase()
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan")) return true
            val octets = host.split('.').mapNotNull { it.toIntOrNull() }
            if (octets.size == 4 && octets.all { it in 0..255 }) {
                val first = octets[0]
                val second = octets[1]
                return first == 10 ||
                    first == 127 ||
                    (first == 192 && second == 168) ||
                    (first == 172 && second in 16..31) ||
                    (first == 169 && second == 254)
            }
            // bare hostnames such as "emby" or "nas" are LAN names
            return !host.contains('.')
        }
    }
}
