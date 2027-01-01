package com.yellowgm.emby.data.offline

import android.os.SystemClock
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

private val byteRange = Regex("""bytes (\d+)-(\d+)/(\d+)""")
private const val RESTART_MESSAGE = "无法确认源文件仍相同，请重新下载"

internal data class TransferHeaders(
    val total: Long,
    val validator: String?,
    val segmentEndExclusive: Long = total,
)

internal fun transferHeaders(
    code: Int,
    offset: Long,
    length: Long,
    range: String?,
    etag: String?,
    previousValidator: String?,
    expected: Long?,
): TransferHeaders {
    val validator = etag?.takeIf { it.length >= 2 && it.first() == '"' && it.last() == '"' }
    if (offset > 0) {
        // long：200 表示网关忽略 Range 或源已变，任何无法核对的响应都不能拼接到旧文件。
        val parts = range?.let(byteRange::matchEntire)?.groupValues
        val start = parts?.get(1)?.toLongOrNull()
        val end = parts?.get(2)?.toLongOrNull()
        val total = parts?.get(3)?.toLongOrNull()
        if (code != 206 || previousValidator == null || validator != previousValidator ||
            start != offset || total == null || end == null || end < offset || end >= total || total <= offset ||
            (length >= 0 && length != end - offset + 1) || (expected != null && total != expected)
        ) {
            throw DownloadProblem(RESTART_MESSAGE, restartRequired = true)
        }
        // long：代理可把开放 Range 拆成连续小段，分段仍可从已写入的位置安全续传。
        return TransferHeaders(total, validator, end + 1)
    }
    if (code != 200) throw DownloadProblem("服务器没有返回完整的原文件")
    val total = length.takeIf { it > 0 } ?: expected?.takeIf { it > 0 }
        ?: throw DownloadProblem("服务器未提供可验证的文件大小")
    if (expected != null && expected != total) {
        throw DownloadProblem(RESTART_MESSAGE, restartRequired = true)
    }
    return TransferHeaders(total, validator, total)
}

internal suspend fun downloadFile(
    client: OkHttpClient,
    request: Request,
    file: File,
    completedFile: File,
    task: OfflineDownload,
    onHeaders: suspend (TransferHeaders) -> Unit,
    onProgress: suspend (Long) -> Unit,
    elapsedRealtime: () -> Long = { SystemClock.elapsedRealtime() },
) = coroutineScope {
    val offset = withContext(Dispatchers.IO) { file.length() }
    val requestBuilder = request.newBuilder()
    if (offset > 0) {
        val validator = task.validator ?: throw DownloadProblem(RESTART_MESSAGE, restartRequired = true)
        requestBuilder.header("Range", "bytes=$offset-").header("If-Range", validator)
    }
    val call = client.newCall(requestBuilder.build())
    // long：页面暂停或系统停止服务时要关闭正在读的 HTTP 响应，再允许同一任务重新打开文件。
    val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            call.cancel()
        }
    }
    try {
        withContext(Dispatchers.IO) {
            call.execute().use { response ->
                when (response.code) {
                    401, 403 -> throw DownloadProblem("下载被拒绝，请检查 Emby 账号和下载权限")
                    404 -> throw DownloadProblem("Emby 上的原文件已不存在")
                    416 -> throw DownloadProblem(RESTART_MESSAGE, restartRequired = true)
                }
                if (!response.isSuccessful) throw DownloadProblem("下载请求失败（HTTP ${response.code}）")
                val body = response.body ?: throw DownloadProblem("服务器返回空文件")
                val type = body.contentType()
                if (type?.type == "text" || type?.subtype?.let { it == "json" || it.endsWith("+json") } == true ||
                    response.header("Content-Encoding")?.equals("identity", ignoreCase = true) == false
                ) {
                    throw DownloadProblem("服务器没有返回原始媒体文件")
                }
                val headers = transferHeaders(
                    response.code, offset, body.contentLength(), response.header("Content-Range"),
                    response.header("ETag"), task.validator, task.totalBytes ?: task.expectedBytes,
                )
                requireStorage(file.parentFile!!, headers.total - offset)
                onHeaders(headers)
                FileOutputStream(file, offset > 0).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    val input = body.byteStream()
                    var received = offset
                    var lastUpdate = 0L
                    while (!call.isCanceled()) {
                        val count = input.read(buffer)
                        if (count == -1) break
                        if (headers.segmentEndExclusive - received < count) {
                            throw DownloadProblem("收到的数据超过服务器声明的分段范围", restartRequired = true)
                        }
                        output.write(buffer, 0, count)
                        received += count
                        val now = elapsedRealtime()
                        if (now - lastUpdate >= 450) {
                            lastUpdate = now
                            onProgress(received)
                        }
                    }
                    if (call.isCanceled()) throw IOException("下载已中断")
                    if (received != headers.segmentEndExclusive) {
                        throw DownloadProblem("下载分段未完整接收，已保留收到的数据")
                    }
                    if (received != headers.total) {
                        throw DownloadProblem("下载服务器分段返回，已保留进度，请继续")
                    }
                    output.fd.sync()
                }
                // long：校验、落盘和原子改名留在同一 IO 成功路径内，避免协程在返回调用方前取消后留下满尺寸 .part。
                if (completedFile.exists() || !file.renameTo(completedFile)) {
                    throw DownloadProblem("无法保存下载文件")
                }
            }
        }
    } catch (failure: IOException) {
        coroutineContext.ensureActive()
        throw failure
    } finally {
        cancellation.cancel()
    }
}

internal fun completedFileMatches(file: File, totalBytes: Long?): Boolean =
    totalBytes != null && totalBytes > 0 && file.isFile && file.length() == totalBytes

internal fun requireStorage(directory: File, remaining: Long) {
    // long：下载写满分区会使任务状态也无法保存。留少量空间给索引及文件改名操作。
    if (directory.usableSpace - 1024 * 1024 < remaining) {
        throw DownloadProblem("设备存储空间不足")
    }
}
