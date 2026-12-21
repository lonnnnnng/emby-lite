@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.yellowgm.emby.data.DecoderPreference

internal class PlayerRendering {
    // long：界面线程负责调节，解码和渲染在 Media3 播放线程执行。每个播放页独享这些临时参数。
    @Volatile var decoder = DecoderPreference.AUTO
    @Volatile var audioDecoder = DecoderPreference.AUTO
    @Volatile private var videoDecoderOverridden = false
    @Volatile var audioDelayMs = 0
    @Volatile var subtitleDelayMs = 0

    fun applyDecoderPreferences(video: DecoderPreference, audio: DecoderPreference) {
        if (!videoDecoderOverridden) decoder = video
        audioDecoder = audio
    }

    fun chooseVideoDecoder(value: DecoderPreference) {
        videoDecoderOverridden = true
        decoder = value
    }

    fun renderers(context: Context): RenderersFactory {
        val factory = DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mime, secure, tunneling ->
                val candidates = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                // long：音视频分别沿用设置页首选解码器，Media3 fallback 仍负责不兼容编码的可播性。
                when (when {
                    MimeTypes.isVideo(mime) -> decoder
                    MimeTypes.isAudio(mime) -> audioDecoder
                    else -> DecoderPreference.AUTO
                }) {
                    DecoderPreference.AUTO -> candidates
                    DecoderPreference.HARDWARE -> candidates.sortedByDescending { it.hardwareAccelerated }
                    DecoderPreference.SOFTWARE -> candidates.sortedByDescending { it.softwareOnly }
                }
            }
        return RenderersFactory { handler, video, audio, text, metadata ->
            factory.createRenderers(handler, video, audio, text, metadata).map { renderer ->
                when (renderer.trackType) {
                    C.TRACK_TYPE_VIDEO -> TimedRenderer(renderer) { audioDelayMs }
                    C.TRACK_TYPE_TEXT -> TimedRenderer(renderer) { audioDelayMs - subtitleDelayMs }
                    else -> renderer
                }
            }.toTypedArray()
        }
    }
}

internal fun subtitleSelectionAlreadyApplied(
    selectedIndex: Int?,
    requestedIndex: Int?,
    localSubtitleSelected: Boolean,
    availableEmbeddedIndices: Set<Int>,
    attachedServerIndices: Set<Int>,
): Boolean = selectedIndex == requestedIndex && !localSubtitleSelected &&
    (requestedIndex == null || requestedIndex in availableEmbeddedIndices || requestedIndex in attachedServerIndices)

internal fun renderTimeUs(positionUs: Long, offsetMs: Int): Long = positionUs + offsetMs * 1_000L

internal fun sleepTimerExpired(deadlineMs: Long, nowMs: Long): Boolean = deadlineMs > 0L && nowMs >= deadlineMs

internal fun sleepTimerRemainingMinutes(deadlineMs: Long, nowMs: Long): Int {
    val remainingMs = (deadlineMs - nowMs).coerceAtLeast(0L)
    return ((remainingMs + 59_999L) / 60_000L).toInt()
}

private class TimedRenderer(
    private val target: Renderer,
    private val offsetMs: () -> Int,
) : Renderer by target {
    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        // long：以音频时钟为基准，正音频延迟使画面和字幕提前，正字幕延迟只让字幕推后。
        // 不改媒体时间轴，避免偏移量被计入续播、进度上报和章节定位。
        target.render(renderTimeUs(positionUs, offsetMs()), elapsedRealtimeUs)
    }
}
