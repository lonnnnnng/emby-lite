@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.yellowgm.emby.MainActivity
import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.data.Session
import okhttp3.OkHttpClient

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var currentHandle: PlaybackHandle? = null
    private var currentPlayer: ExoPlayer? = null
    private val binding = PlayerBinding()

    internal inner class PlayerBinding : Binder() {
        val service: PlaybackService get() = this@PlaybackService
    }

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == BIND_PLAYER) binding else super.onBind(intent)

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    internal fun open(
        handle: PlaybackHandle,
        client: OkHttpClient,
        diagnostics: PlaybackDiagnostics,
        cache: PrefetchedEpisode?,
        rendering: PlayerRendering,
        localSubtitle: androidx.media3.common.MediaItem.SubtitleConfiguration? = null,
    ): ExoPlayer {
        val plan = handle.plan
        val isLowRamDevice = getSystemService(ActivityManager::class.java)?.isLowRamDevice != false
        val bufferPolicy = playbackBufferPolicy(isLowRamDevice)
        // long：本地文件只交给文件数据源，离线播放无需构造携带 Emby 身份的 HTTP 请求。
        val dataSource = if (handle.session == null) DefaultDataSource.Factory(this) else {
            val httpFactory = streamDataSource(client, handle.session)
            DefaultDataSource.Factory(this, cache?.playbackFactory(httpFactory, diagnostics) ?: httpFactory)
        }
        val loadControl = DefaultLoadControl.Builder()
            .apply {
                // long：延长时间窗口时同步提高压缩样本预算，避免高码率片源仍先撞上默认字节上限。
                bufferPolicy.targetBufferBytes?.let(::setTargetBufferBytes)
            }
            .setBufferDurationsMs(
                bufferPolicy.minBufferMs,
                bufferPolicy.maxBufferMs,
                bufferPolicy.bufferForPlaybackMs,
                bufferPolicy.bufferForPlaybackAfterRebufferMs,
            )
            .apply {
                // long：直连和转码都保留短时回看样本，缩短回退后重新读取数据的等待。
                if (bufferPolicy.backBufferDurationMs > 0) {
                    setBackBuffer(bufferPolicy.backBufferDurationMs, bufferPolicy.retainBackBufferFromKeyframe)
                }
            }
            .build()
        val player = ExoPlayer.Builder(this, rendering.renderers(this))
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(if (handle.session == null) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NETWORK)
            .build()
        diagnostics.record("播放计划 item=${plan.itemId} mode=${if (plan.transcode) "转码" else "直连"}")
        diagnostics.record("缓冲策略 目标=${bufferPolicy.minBufferMs}..${bufferPolicy.maxBufferMs}ms " +
            "起播=${bufferPolicy.bufferForPlaybackMs}ms 恢复=${bufferPolicy.bufferForPlaybackAfterRebufferMs}ms " +
            "回看=${bufferPolicy.backBufferDurationMs}ms 字节预算=${bufferPolicy.targetBufferBytes ?: "按轨道默认"} 低内存=$isLowRamDevice")
        player.addAnalyticsListener(
            diagnostics.analyticsListener(
                plan.itemId,
                plan.transcode,
                logToSystem = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            ),
        )
        player.setMediaItem(buildMediaItem(plan, localSubtitle ?: plan.defaultSubtitleIndex?.let { initialSubtitleConfiguration(plan, it) }))
        if (plan.startPositionMs > 0) player.seekTo(plan.startPositionMs)

        val previousPlayer = currentPlayer
        val previousHandle = currentHandle
        val activeSession = session
        if (activeSession == null) {
            // long：通知打开正在播放的任务，避免回到 App 时另起一个 Emby 会话。
            val launch = Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val activity = PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE)
            session = MediaSession.Builder(this, player).setSessionActivity(activity).build().also(::addSession)
        } else {
            activeSession.player = player
        }
        currentPlayer = player
        currentHandle = handle
        if (previousPlayer != null) {
            previousHandle?.finish(previousPlayer.currentPosition)
            previousPlayer.release()
        }
        return player
    }

    internal fun close(handle: PlaybackHandle? = currentHandle) {
        if (handle == null || handle !== currentHandle) return
        val player = currentPlayer ?: return
        currentHandle = null
        currentPlayer = null
        // long：先结束系统媒体会话，再释放播放器和它独占的 Emby 会话。
        session?.let {
            removeSession(it)
            it.release()
        }
        session = null
        handle.finish(player.currentPosition)
        player.release()
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        close()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        close()
        super.onDestroy()
    }

    companion object {
        private const val BIND_PLAYER = "com.yellowgm.emby.BIND_PLAYBACK_PLAYER"

        internal fun bindingIntent(context: Context) = Intent(context, PlaybackService::class.java).setAction(BIND_PLAYER)
    }
}

internal fun streamDataSource(client: OkHttpClient, session: Session): OkHttpDataSource.Factory =
    OkHttpDataSource.Factory(client.withPlaybackIdentity(session))
        .setUserAgent("Emby/${EmbyApi.CLIENT_VERSION} (Android)")
