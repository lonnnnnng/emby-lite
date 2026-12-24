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

internal fun playbackBufferPolicy(
    isLowRamDevice: Boolean,
    bufferSizeMb: Int = 200,
    bufferDurationSeconds: Int = 300,
    memoryClassMb: Int? = null,
): PlaybackBufferPolicy {
    val requestedSizeMb = bufferSizeMb.coerceIn(MIN_BUFFER_SIZE_MB, MAX_BUFFER_SIZE_MB)
    val requestedDurationSeconds = bufferDurationSeconds.coerceIn(MIN_BUFFER_DURATION_SECONDS, MAX_BUFFER_DURATION_SECONDS)
    // long：配置可按 Hills 的大小和时长调整，低内存设备仍受限以免播放器占满应用可用内存。
    val memoryClassLimitMb = memoryClassMb?.takeIf { it > 0 }?.let { memory ->
        // long：正常设备也可能是低内存配置，限制到堆上限的三分之二，避免 1GB 选项让 Exo 抢占整个应用堆。
        (memory * 2 / 3).coerceAtLeast(MIN_EFFECTIVE_BUFFER_SIZE_MB)
    }
    val effectiveSizeMb = requestedSizeMb
        .let { if (isLowRamDevice) it.coerceAtMost(LOW_RAM_BUFFER_SIZE_MB) else it }
        .let { limit -> memoryClassLimitMb?.let(limit::coerceAtMost) ?: limit }
    val effectiveDurationSeconds = if (isLowRamDevice) {
        requestedDurationSeconds.coerceAtMost(LOW_RAM_BUFFER_DURATION_SECONDS)
    } else {
        requestedDurationSeconds
    }
    val maxBufferMs = effectiveDurationSeconds * 1_000
    return PlaybackBufferPolicy(
        minBufferMs = minOf(if (isLowRamDevice) 50_000 else 60_000, maxBufferMs),
        maxBufferMs = maxBufferMs,
        targetBufferBytes = effectiveSizeMb * 1024 * 1024,
        // long：用户调节的是缓冲上限，起播门槛继续保持短等待，避免为长缓存拖慢首帧。
        bufferForPlaybackMs = 500,
        bufferForPlaybackAfterRebufferMs = 2_000,
        backBufferDurationMs = if (isLowRamDevice) 0 else 15_000,
        retainBackBufferFromKeyframe = !isLowRamDevice,
    )
}

internal const val MIN_BUFFER_SIZE_MB = 50
internal const val MAX_BUFFER_SIZE_MB = 1_024
internal const val LOW_RAM_BUFFER_SIZE_MB = 128
internal const val MIN_BUFFER_DURATION_SECONDS = 30
internal const val MAX_BUFFER_DURATION_SECONDS = 600
internal const val LOW_RAM_BUFFER_DURATION_SECONDS = 120
private const val MIN_EFFECTIVE_BUFFER_SIZE_MB = 64
