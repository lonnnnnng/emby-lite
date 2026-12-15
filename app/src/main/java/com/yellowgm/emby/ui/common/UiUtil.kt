package com.yellowgm.emby.ui.common

import com.yellowgm.emby.data.EmbyException
import com.yellowgm.emby.data.EmbyItem
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import java.util.concurrent.TimeoutException

fun Throwable.userMessage(): String = when (this) {
    is EmbyException -> when (code) {
        401, 403 -> "用户名或密码错误"
        404 -> "服务器没有找到该资源（HTTP 404）"
        else -> {
            val detail = body.trim().take(120)
            if (detail.isNotEmpty() && !detail.startsWith("<")) "服务器错误 $code：$detail" else "服务器错误（HTTP $code）"
        }
    }
    is UnknownHostException -> "找不到服务器地址，请检查 IP 是否正确"
    is ConnectException -> "连接被拒绝，请确认端口和服务状态"
    is SocketTimeoutException, is TimeoutException -> "连接超时，请检查网络"
    is SSLException -> "HTTPS 握手或证书校验失败；为保护账号信息未自动切换到明文 HTTP。自有局域网服务器可手动填写 http:// 地址。"
    is IllegalArgumentException -> message?.take(120) ?: "地址格式不正确"
    else -> message?.take(140) ?: "发生未知错误"
}

fun formatRuntime(ms: Long): String {
    if (ms <= 0) return ""
    val totalMinutes = ms / 60_000
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}h ${minutes}m"
        hours > 0 -> "${hours}h"
        else -> "${minutes}m"
    }
}

fun formatClock(ms: Long): String {
    if (ms < 0) return "00:00"
    val totalSeconds = ms / 1000
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

fun progressFraction(item: EmbyItem): Float? {
    val position = item.userData?.playbackPositionTicks ?: return null
    val duration = item.runTimeTicks ?: return null
    if (position <= 0 || duration <= 0) return null
    return (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
}

fun remainingLabel(item: EmbyItem): String? {
    val position = item.userData?.playbackPositionTicks ?: return null
    val duration = item.runTimeTicks ?: return null
    if (position <= 0 || duration <= 0) return null
    val leftMs = (duration - position) / 10_000
    if (leftMs <= 60_000) return null
    return "剩余 ${formatRuntime(leftMs)}"
}
