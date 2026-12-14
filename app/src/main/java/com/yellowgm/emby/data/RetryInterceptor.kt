package com.yellowgm.emby.data

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Retries idempotent requests on transient failures and honours `Retry-After` on 429.
 *
 * POST/PUT/DELETE are never replayed: playback reporting and playback-info requests are
 * not idempotent and a duplicate could confuse the server session.
 */
class RetryInterceptor(
    private val maxRetries: Int = 2,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val idempotent = request.method == "GET" || request.method == "HEAD"
        var attempt = 0
        var lastError: IOException? = null

        while (true) {
            try {
                val response = chain.proceed(request)
                // 429: wait as instructed, then retry once even for POSTs is unsafe, so only
                // back off and retry when the call is idempotent.
                if (response.code == 429 && idempotent && attempt < maxRetries) {
                    val waitMs = response.header("Retry-After")?.toLongOrNull()?.times(1000)
                        ?: DEFAULT_BACKOFF_MS
                    response.close()
                    sleep(waitMs.coerceIn(500, 15_000))
                    attempt++
                    continue
                }
                if (response.code in 500..599 && idempotent && attempt < maxRetries) {
                    response.close()
                    sleep(DEFAULT_BACKOFF_MS * (attempt + 1))
                    attempt++
                    continue
                }
                return response
            } catch (error: IOException) {
                lastError = error
                if (!idempotent || attempt >= maxRetries) throw error
                sleep(DEFAULT_BACKOFF_MS * (attempt + 1))
                attempt++
            }
        }
    }

    private companion object {
        const val DEFAULT_BACKOFF_MS = 600L
    }
}
