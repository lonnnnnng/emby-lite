package com.yellowgm.emby.data

import java.io.IOException
import javax.net.ssl.SSLException

/** long：旧服务器只补 /emby 路径，绝不替用户把 HTTPS 登录地址降级为 HTTP。 */
internal fun legacyEndpointFallback(base: String, error: Throwable): String? {
    val code = (error as? EmbyException)?.code
    val looksLikeSchemeOrPrefixMismatch = when (error) {
        is EmbyException -> code in 400..405 || code == 500 || code == 501
        is SSLException -> true
        is IOException -> error.message?.contains("SSL", ignoreCase = true) == true
        else -> false
    }
    return if (looksLikeSchemeOrPrefixMismatch) "${base.trimEnd('/')}/emby" else null
}
