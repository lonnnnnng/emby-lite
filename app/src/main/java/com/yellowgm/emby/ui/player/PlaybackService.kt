@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.Context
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
    ): ExoPlayer {
        val plan = handle.plan
        val httpFactory = streamDataSource(client, handle)
        val upstream = cache?.playbackFactory(httpFactory, diagnostics) ?: httpFactory
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
                DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                1_000,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .apply {
                // long：直连保留关键帧，短距离回退可复用已下载的视频样本。
                if (!plan.transcode && getSystemService(ActivityManager::class.java)?.isLowRamDevice == false) {
                    setBackBuffer(15_000, true)
                }
            }
            .build()
        val player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, upstream)))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        diagnostics.record("播放计划 item=${plan.itemId} mode=${if (plan.transcode) "转码" else "直连"}")
        player.addAnalyticsListener(diagnostics.analyticsListener(plan.itemId, plan.transcode))
        player.setMediaItem(buildMediaItem(plan, plan.defaultSubtitleIndex?.let { initialSubtitleConfiguration(plan, it) }))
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

internal fun streamDataSource(client: OkHttpClient, handle: PlaybackHandle): OkHttpDataSource.Factory =
    OkHttpDataSource.Factory(client)
        .setDefaultRequestProperties(
            mapOf(
                "X-Emby-Token" to handle.session.token,
                "X-Emby-Authorization" to "MediaBrowser Client=\"Emby\", Device=\"Android\", DeviceId=\"${handle.session.deviceId}\", Version=\"${EmbyApi.CLIENT_VERSION}\"",
            ),
        )
        .setUserAgent("Emby/${EmbyApi.CLIENT_VERSION} (Android)")
