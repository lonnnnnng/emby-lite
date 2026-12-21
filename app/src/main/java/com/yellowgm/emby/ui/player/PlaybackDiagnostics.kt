@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.util.Log
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

internal class PlaybackDiagnostics private constructor(private val sessionId: Long) {
    private val startedAt = SystemClock.elapsedRealtime()

    @Synchronized
    fun record(event: String) {
        val now = SystemClock.elapsedRealtime()
        synchronized(recentEvents) {
            // long：自动连播会为每集创建新的页面诊断对象，因此用进程级时间线保留跨页的结束与首帧间隔。
            if (recentEvents.size == MAX_EVENTS) recentEvents.removeFirst()
            recentEvents.addLast("t=${now}ms session=$sessionId +${now - startedAt}ms  $event")
        }
    }

    fun snapshot(): String = synchronized(recentEvents) {
        recentEvents.joinToString("\n", prefix = "Emby Lite · Exo 播放诊断\n", postfix = "\n")
    }

    fun analyticsListener(itemId: String, transcode: Boolean, logToSystem: Boolean): AnalyticsListener = object : AnalyticsListener {
        private var bufferingSince: Long? = null

        override fun onIsLoadingChanged(eventTime: AnalyticsListener.EventTime, isLoading: Boolean) {
            // long：可播状态无法解释缓冲条长短，另记加载启停时的前方缓冲量以判断是否已达到时长或内存预算。
            val message = "数据加载=${if (isLoading) "开始" else "停止"} item=$itemId " +
                "mode=${if (transcode) "转码" else "直连"} " +
                "前方缓冲=${eventTime.totalBufferedDurationMs}ms 进度=${eventTime.currentPlaybackPositionMs}ms"
            record(message)
            // long：真机开发验收需要即时读出缓冲量，正式包只在用户导出诊断时提供同一记录。
            if (logToSystem) Log.d("PlaybackBuffer", message)
        }

        override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
            val now = SystemClock.elapsedRealtime()
            if (state == Player.STATE_BUFFERING) {
                bufferingSince = now
            } else {
                bufferingSince?.let { record("缓冲结束 用时=${now - it}ms") }
                bufferingSince = null
            }
            val label = when (state) {
                Player.STATE_IDLE -> "空闲"
                Player.STATE_BUFFERING -> "缓冲"
                Player.STATE_READY -> "就绪"
                Player.STATE_ENDED -> "结束"
                else -> state.toString()
            }
            record("状态=$label item=$itemId mode=${if (transcode) "转码" else "直连"} 进度=${eventTime.currentPlaybackPositionMs}ms")
        }

        override fun onRenderedFirstFrame(
            eventTime: AnalyticsListener.EventTime,
            output: Any,
            renderTimeMs: Long,
        ) {
            // long：跨集体验以视频帧真正呈现为准，READY 只代表播放器可播，不能替代首帧时间。
            record("首帧已呈现 item=$itemId mode=${if (transcode) "转码" else "直连"}")
        }

        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
        ) = record("视频解码器=${decoderName.take(100)} 初始化=${initializationDurationMs}ms")

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
        ) = record("音频解码器=${decoderName.take(100)} 初始化=${initializationDurationMs}ms")

        override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) =
            record("丢帧=$droppedFrames 统计区间=${elapsedMs}ms")

        override fun onAudioUnderrun(
            eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long,
        ) = record("音频缓冲耗尽 大小=$bufferSize 等待=${elapsedSinceLastFeedMs}ms")

        override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) =
            record("播放失败 ${error.errorCodeName} 原因=${error.cause?.javaClass?.simpleName ?: "未知"}")

        override fun onLoadError(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData,
            error: IOException,
            wasCanceled: Boolean,
        ) {
            // long：媒体 URL、请求头和异常原文可能带账户令牌，导出只读取诊断所需的数值和错误类型。
            val status = (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            record("读取失败 ${error.javaClass.simpleName} HTTP=${status ?: "-"} " +
                "用时=${loadEventInfo.loadDurationMs}ms 已读=${loadEventInfo.bytesLoaded}B 已取消=$wasCanceled")
        }
    }

    companion object {
        private const val MAX_EVENTS = 500
        private val recentEvents = ArrayDeque<String>()
        private var nextSessionId = 0L
        private val _latest = MutableStateFlow<PlaybackDiagnostics?>(null)
        val latest = _latest.asStateFlow()

        fun start(): PlaybackDiagnostics = synchronized(recentEvents) {
            PlaybackDiagnostics(++nextSessionId).also { _latest.value = it }
        }
    }
}

@Composable
internal fun ExportPlaybackDiagnostics(diagnostics: PlaybackDiagnostics?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val content = diagnostics?.snapshot() ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    val output = context.contentResolver.openOutputStream(uri) ?: error("无法写入日志")
                    output.bufferedWriter().use { it.write(content) }
                }.isSuccess
            }
            Toast.makeText(context, if (written) "播放诊断已导出" else "无法导出播放诊断", Toast.LENGTH_SHORT).show()
        }
    }
    TextButton(enabled = diagnostics != null, onClick = {
        picker.launch("emby-playback-diagnostics.txt")
    }) { Text("导出播放诊断") }
}
