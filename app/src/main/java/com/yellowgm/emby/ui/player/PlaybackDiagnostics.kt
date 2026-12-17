@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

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

internal class PlaybackDiagnostics private constructor() {
    private val startedAt = SystemClock.elapsedRealtime()
    private val events = ArrayDeque<String>()

    @Synchronized
    fun record(event: String) {
        // long：仅保留最近一段播放诊断供手动导出，避免长时间播放积累日志。
        if (events.size == 300) events.removeFirst()
        events.addLast("+${SystemClock.elapsedRealtime() - startedAt} ms  $event")
    }

    @Synchronized
    fun snapshot(): String = events.joinToString("\n", prefix = "Emby Lite · Exo 播放诊断\n", postfix = "\n")

    fun analyticsListener(): AnalyticsListener = object : AnalyticsListener {
        private var bufferingSince: Long? = null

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
            record("状态=$label 进度=${eventTime.currentPlaybackPositionMs}ms")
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
        private val _latest = MutableStateFlow<PlaybackDiagnostics?>(null)
        val latest = _latest.asStateFlow()

        fun start(): PlaybackDiagnostics = PlaybackDiagnostics().also { _latest.value = it }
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
