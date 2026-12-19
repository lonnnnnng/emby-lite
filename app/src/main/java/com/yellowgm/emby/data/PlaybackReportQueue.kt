package com.yellowgm.emby.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

internal sealed interface PlaybackReportEvent {
    data class Start(val positionMs: Long) : PlaybackReportEvent
    data class Progress(val positionMs: Long, val paused: Boolean) : PlaybackReportEvent
    data class Finish(val positionMs: Long, val reportStop: Boolean) : PlaybackReportEvent
}

internal class PlaybackReportQueue(
    private val scope: CoroutineScope,
    private val dispatch: suspend (PlaybackReportEvent) -> Unit,
) {
    private val events = Channel<PlaybackReportEvent>(Channel.UNLIMITED)
    private var workerStarted = false
    private var closed = false

    @Synchronized
    fun start(positionMs: Long) = enqueue(PlaybackReportEvent.Start(positionMs.coerceAtLeast(0)))

    @Synchronized
    fun progress(positionMs: Long, paused: Boolean) =
        enqueue(PlaybackReportEvent.Progress(positionMs.coerceAtLeast(0), paused))

    @Synchronized
    fun finish(positionMs: Long, reportStop: Boolean) {
        if (closed) return
        closed = true
        events.trySend(PlaybackReportEvent.Finish(positionMs.coerceAtLeast(0), reportStop))
        events.close()
        startWorker()
    }

    /** long：外部播放器接手后保留服务器流，关闭事件队列但不发停止或释放转码。 */
    @Synchronized
    fun transfer() {
        if (closed) return
        closed = true
        events.close()
    }

    private fun enqueue(event: PlaybackReportEvent) {
        if (closed) return
        events.trySend(event)
        startWorker()
    }

    private fun startWorker() {
        if (workerStarted) return
        workerStarted = true
        // long：应用级队列脱离播放器页面生命周期，确保在途 Start/Progress 先完成再处理 Finish。
        scope.launch {
            for (event in events) {
                try {
                    dispatch(event)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // long：单次播放状态上报失败不能阻塞后续 Stop 和转码资源释放。
                }
            }
        }
    }
}
