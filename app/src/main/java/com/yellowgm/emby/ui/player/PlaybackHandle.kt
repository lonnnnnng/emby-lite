package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.data.Session
import java.util.concurrent.atomic.AtomicBoolean

/** long：固定一组服务器身份与 plan，防止旧播放器回调清理新播放会话。 */
class PlaybackHandle(
    val id: Long,
    val plan: PlaybackPlan,
    val session: Session?,
    private val onFinish: (Long, Boolean) -> Unit,
    private val onStarted: (Long) -> Unit = {},
    private val onProgress: (Long, Boolean) -> Unit = { _, _ -> },
    private val onTransfer: () -> Unit = {},
) {
    constructor(id: Long, session: Session, plan: PlaybackPlan, onFinish: (Session, PlaybackPlan, Long, Boolean) -> Unit) :
        this(id, plan, session, { position, report -> onFinish(session, plan, position, report) })

    private val finished = AtomicBoolean(false)
    private var started = false

    val isFinished: Boolean get() = finished.get()

    @Synchronized
    fun reportStarted(positionMs: Long): Boolean {
        if (finished.get() || started) return false
        started = true
        onStarted(positionMs.coerceAtLeast(0))
        return true
    }

    @Synchronized
    fun reportProgress(positionMs: Long, paused: Boolean): Boolean {
        if (finished.get() || !started) return false
        onProgress(positionMs.coerceAtLeast(0), paused)
        return true
    }

    @Synchronized
    fun finish(positionMs: Long): Boolean {
        if (!finished.compareAndSet(false, true)) return false
        // long：只有 READY 后建立的服务器播放会话才发送 Stopped，尚未开播时仍执行资源清理。
        onFinish(positionMs.coerceAtLeast(0), started)
        return true
    }

    /** long：过期计划未被播放器采用，只释放服务端资源，不伪造停止播放事件。 */
    @Synchronized
    fun discard(): Boolean {
        if (!finished.compareAndSet(false, true)) return false
        onFinish(0, false)
        return true
    }

    /** long：外部播放器接管流后由它消费 URL，本页面销毁时不应停止服务器会话。 */
    @Synchronized
    fun transferOwnership(): Boolean {
        if (!finished.compareAndSet(false, true)) return false
        onTransfer()
        return true
    }
}
