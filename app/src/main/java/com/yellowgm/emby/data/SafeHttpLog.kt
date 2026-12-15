package com.yellowgm.emby.data

import okhttp3.Request

/** long：请求 URL 和请求头都可能带 api_key，只允许日志输出方法与状态码。 */
internal fun safeHttpLog(request: Request, statusCode: Int): String =
    "request=${request.method} status=$statusCode"
