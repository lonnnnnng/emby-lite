package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.data.Session
import java.util.concurrent.atomic.AtomicBoolean

/** long：固定一组服务器身份与 plan，防止旧播放器回调清理新播放会话。 */
class PlaybackHandle(
    val id: Long,
    val session: Session,
    val plan: PlaybackPlan,
    private val onFinish: (Session, PlaybackPlan, Long, Boolean) -> Unit,
) {
    private val finished = AtomicBoolean(false)

    val isFinished: Boolean get() = finished.get()

    fun finish(positionMs: Long): Boolean {
        if (!finished.compareAndSet(false, true)) return false
        onFinish(session, plan, positionMs.coerceAtLeast(0), true)
        return true
    }

    /** long：过期计划未被播放器采用，只释放服务端资源，不伪造停止播放事件。 */
    fun discard(): Boolean {
        if (!finished.compareAndSet(false, true)) return false
        onFinish(session, plan, 0, false)
        return true
    }

    /** long：外部播放器接管流后由它消费 URL，本页面销毁时不应停止服务器会话。 */
    fun transferOwnership(): Boolean = finished.compareAndSet(false, true)
}
