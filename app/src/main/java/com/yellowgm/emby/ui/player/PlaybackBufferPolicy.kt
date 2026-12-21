package com.yellowgm.emby.ui.player

internal data class PlaybackBufferPolicy(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val targetBufferBytes: Int?,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val backBufferDurationMs: Int,
    val retainBackBufferFromKeyframe: Boolean,
)

internal fun playbackBufferPolicy(isLowRamDevice: Boolean): PlaybackBufferPolicy = PlaybackBufferPolicy(
    // long：普通手机提高缓冲窗口和编码样本预算以减少回跳重读，低内存设备继续用 Media3 按轨道计算的默认预算。
    minBufferMs = if (isLowRamDevice) 50_000 else 60_000,
    maxBufferMs = if (isLowRamDevice) 50_000 else 120_000,
    targetBufferBytes = if (isLowRamDevice) null else 256 * 1024 * 1024,
    // long：较低起播门槛缩短首帧等待，低内存设备仍避免保留额外的历史视频样本。
    bufferForPlaybackMs = 500,
    bufferForPlaybackAfterRebufferMs = 2_000,
    backBufferDurationMs = if (isLowRamDevice) 0 else 15_000,
    retainBackBufferFromKeyframe = !isLowRamDevice,
)
