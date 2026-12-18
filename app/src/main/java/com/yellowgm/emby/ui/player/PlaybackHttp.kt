package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.data.Session
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

internal fun OkHttpClient.withPlaybackIdentity(session: Session): OkHttpClient {
    val server = session.serverUrl.toHttpUrlOrNull()
    val authorization = "MediaBrowser Client=\"Emby\", Device=\"Android\", DeviceId=\"${session.deviceId}\", " +
        "Version=\"${EmbyApi.CLIENT_VERSION}\""
    // long：同源流、字幕和 HLS 分片都需要鉴权。逐跳检查外链和重定向，避免携带 Emby 凭据访问其他来源。
    return newBuilder().addNetworkInterceptor { chain ->
        val request = chain.request()
        val url = request.url
        val headers = request.newBuilder()
        if (server != null && url.scheme == server.scheme && url.host == server.host && url.port == server.port) {
            headers.header("X-Emby-Token", session.token).header("X-Emby-Authorization", authorization)
        } else {
            headers.removeHeader("X-Emby-Token").removeHeader("X-Emby-Authorization")
        }
        chain.proceed(headers.build())
    }.build()
}
