package com.yellowgm.emby.data

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.view.Display
import android.view.WindowManager

/**
 * Probes the device's actual codec support once and feeds it into the Emby DeviceProfile.
 *
 * Declaring capabilities the hardware really has avoids two common server-side behaviours:
 * a device that can decode HEVC being transcoded anyway, and surround audio being downmixed
 * because the client never told the server it handles 8 channels.
 */
object DeviceCapabilities {

    data class Snapshot(
        val videoCodecs: List<String>,
        val audioCodecs: List<String>,
        val maxAudioChannels: Int,
        val supportsDolbyVision: Boolean,
        val supportsHdr10: Boolean,
    ) {
        val videoCodecParam: String get() = videoCodecs.joinToString(",")
        val audioCodecParam: String get() = audioCodecs.joinToString(",")

        /** Emby accepts DV codec tags on the video profile when the device renders DV. */
        val dolbyVisionCodecTag: String? get() = if (supportsDolbyVision) "dvh1,dvhe" else null
    }

    private val videoMimeMap = mapOf(
        "video/avc" to "h264",
        "video/hevc" to "hevc",
        "video/x-vnd.on2.vp8" to "vp8",
        "video/x-vnd.on2.vp9" to "vp9",
        "video/av01" to "av1",
        "video/mp4v-es" to "mpeg4",
        "video/mpeg2" to "mpeg2video",
        "video/x-msvideo" to "msmpeg4v3",
    )

    private val audioMimeMap = mapOf(
        "audio/mp4a-latm" to "aac",
        "audio/mpeg" to "mp3",
        "audio/ac3" to "ac3",
        "audio/eac3" to "eac3",
        "audio/opus" to "opus",
        "audio/flac" to "flac",
        "audio/vorbis" to "vorbis",
        "audio/alac" to "alac",
        "audio/raw" to "pcm_s16le",
        "audio/x-ms-wma" to "wma",
    )

    @Volatile
    private var cached: Snapshot? = null

    fun of(context: Context?): Snapshot {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            return probe(context).also { cached = it }
        }
    }

    private fun probe(context: Context?): Snapshot {
        val video = linkedSetOf<String>()
        val audio = linkedSetOf<String>()
        var maxChannels = 2
        var main10 = false
        var hdr10 = false

        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filterNot { it.isEncoder }
                .forEach { info ->
                    info.supportedTypes.forEach { mime ->
                        videoMimeMap[mime]?.let { video += it }
                        audioMimeMap[mime]?.let { audio += it }
                        if (mime == "video/hevc") {
                            runCatching {
                                info.getCapabilitiesForType(mime).profileLevels.forEach { level ->
                                    when (level.profile) {
                                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 -> main10 = true
                                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 -> {
                                            main10 = true
                                            hdr10 = true
                                        }
                                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus -> {
                                            main10 = true
                                            hdr10 = true
                                        }
                                        else -> Unit
                                    }
                                }
                            }
                        }
                        if (audioMimeMap.containsKey(mime)) {
                            runCatching {
                                val caps: MediaCodecInfo.CodecCapabilities =
                                    info.getCapabilitiesForType(mime)
                                val audioCaps: MediaCodecInfo.AudioCapabilities? = caps.audioCapabilities
                                if (audioCaps != null) {
                                    val channels: Int =
                                        audioCaps.getMaxInputChannelCount()
                                    if (channels > maxChannels) maxChannels = channels
                                }
                            }
                        }
                    }
                }
        }

        if (video.isEmpty()) video += listOf("h264")
        if (audio.isEmpty()) audio += listOf("aac", "mp3")

        val snapshot = Snapshot(
            videoCodecs = video.toList(),
            audioCodecs = audio.toList(),
            maxAudioChannels = maxChannels.coerceIn(2, 8),
            supportsDolbyVision = main10 && displaySupportsDolbyVision(context),
            supportsHdr10 = hdr10,
        )
        // long：编解码与 HDR 能力只服务于本机排障，正式包不记录设备播放配置。
        val isDebuggable = context?.let {
            it.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        } == true
        if (isDebuggable) runCatching {
            android.util.Log.i(
                "EmbyDebug",
                "device caps video=${snapshot.videoCodecParam} audio=${snapshot.audioCodecParam} " +
                    "channels=${snapshot.maxAudioChannels} dv=${snapshot.supportsDolbyVision} hdr10=${snapshot.supportsHdr10}",
            )
        }
        return snapshot
    }

    private fun displaySupportsDolbyVision(context: Context?): Boolean {
        val displays = context?.let {
            (it.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)?.displays
                ?: (it.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay
                    ?.let { display -> arrayOf(display) }
        } ?: return false
        return displays.any { display ->
            runCatching {
                display.hdrCapabilities?.supportedHdrTypes
                    ?.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) == true
            }.getOrDefault(false)
        }
    }
}
