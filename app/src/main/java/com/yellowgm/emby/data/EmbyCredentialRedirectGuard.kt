package com.yellowgm.emby.data

import okhttp3.Interceptor
import okhttp3.Response

/** Prevents Emby credentials from following a redirect to another origin. */
internal class EmbyCredentialRedirectGuard : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val request = response.request
        if (!response.isRedirect || !containsCredential(request)) return response

        val location = response.header("Location") ?: return response
        val target = request.url.resolve(location) ?: return response
        if (sameOrigin(request.url, target)) return response

        // long：Emby 会把令牌放在自定义请求头或 api_key 参数中，阻止跨源跳转避免凭据被转发给其他主机。
        return response.newBuilder().removeHeader("Location").build()
    }

    private fun containsCredential(request: okhttp3.Request): Boolean =
        request.header("X-Emby-Token") != null ||
            request.header("X-Emby-Authorization") != null ||
            request.header("Authorization") != null ||
            request.url.queryParameter("api_key") != null

    private fun sameOrigin(first: okhttp3.HttpUrl, second: okhttp3.HttpUrl): Boolean =
        first.scheme == second.scheme && first.host == second.host && first.port == second.port
}
