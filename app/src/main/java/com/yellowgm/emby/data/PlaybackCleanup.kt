package com.yellowgm.emby.data

import kotlinx.coroutines.CancellationException

/** long：停止上报失败也要继续释放转码，但任务取消时应遵守应用级作用域。 */
internal suspend fun runPlaybackCleanup(
    reportStop: suspend () -> Unit,
    releaseTranscode: suspend () -> Unit,
) {
    try {
        reportStop()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // long：服务端停止上报失败不能阻止后续删除转码编码器。
    }
    try {
        releaseTranscode()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // long：释放请求失败由服务器超时回收，不影响本地播放器退出。
    }
}
