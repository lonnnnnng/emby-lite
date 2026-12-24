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
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.yellowgm.emby.MainActivity
import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.data.PlayerOptions
import com.yellowgm.emby.data.Session
import okhttp3.OkHttpClient

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var currentHandle: PlaybackHandle? = null
    private var currentPlayer: ExoPlayer? = null
    private var currentCacheLease: PlaybackStreamCache.Lease? = null
    private var clearCacheOnPlaybackEnd = false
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
        options: PlayerOptions,
        localSubtitle: androidx.media3.common.MediaItem.SubtitleConfiguration? = null,
    ): ExoPlayer {
        val plan = handle.plan
        val activityManager = getSystemService(ActivityManager::class.java)
        val isLowRamDevice = activityManager?.isLowRamDevice == true
        val bufferPolicy = playbackBufferPolicy(
            isLowRamDevice = isLowRamDevice,
            bufferSizeMb = options.bufferSizeMb,
            bufferDurationSeconds = options.bufferDurationSeconds,
            memoryClassMb = activityManager?.memoryClass,
        )
        val cacheLease = handle.session?.let { PlaybackStreamCache.acquire(this, options.diskCacheSizeGb) }
        var playerBeingBuilt: ExoPlayer? = null
        val player = try {
            // long：可选媒体缓存只包装 Emby 网络流，离线文件不进入可淘汰的在线缓存目录。
            val dataSource: DataSource.Factory = handle.session?.let { activeSession ->
                val httpFactory = streamDataSource(client, activeSession)
                val diskCachedFactory = cacheLease?.let { PlaybackStreamCache.factory(it, httpFactory, activeSession) } ?: httpFactory
                DefaultDataSource.Factory(this, cache?.playbackFactory(diskCachedFactory, diagnostics) ?: diskCachedFactory)
            } ?: DefaultDataSource.Factory(this)
            val loadControl = DefaultLoadControl.Builder()
                .setTargetBufferBytes(requireNotNull(bufferPolicy.targetBufferBytes))
                .setBufferDurationsMs(
                    bufferPolicy.minBufferMs,
                    bufferPolicy.maxBufferMs,
                    bufferPolicy.bufferForPlaybackMs,
                    bufferPolicy.bufferForPlaybackAfterRebufferMs,
                )
                .apply {
                    // long：低内存设备不保留上一段视频帧，普通设备回退后可复用短时关键帧缓存。
                    if (bufferPolicy.backBufferDurationMs > 0) {
                        setBackBuffer(bufferPolicy.backBufferDurationMs, bufferPolicy.retainBackBufferFromKeyframe)
                    }
                }
                .build()
            ExoPlayer.Builder(this, rendering.renderers(this))
                .setLoadControl(loadControl)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
                .setAudioAttributes(AudioAttributes.DEFAULT, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(if (handle.session == null) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NETWORK)
                .build()
                .also { playerBeingBuilt = it }
                .also {
                    diagnostics.record("播放计划 item=${plan.itemId} mode=${if (plan.transcode) "转码" else "直连"}")
                    diagnostics.record("缓冲策略 目标=${bufferPolicy.minBufferMs}..${bufferPolicy.maxBufferMs}ms " +
                        "起播=${bufferPolicy.bufferForPlaybackMs}ms 恢复=${bufferPolicy.bufferForPlaybackAfterRebufferMs}ms " +
                        "回看=${bufferPolicy.backBufferDurationMs}ms 字节预算=${bufferPolicy.targetBufferBytes} " +
                        "磁盘缓存=${options.diskCacheSizeGb}GB 低内存=$isLowRamDevice")
                    it.addAnalyticsListener(
                        diagnostics.analyticsListener(
                            plan.itemId,
                            plan.transcode,
                            logToSystem = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
                        ),
                    )
                    it.setMediaItem(buildMediaItem(plan, localSubtitle ?: plan.defaultSubtitleIndex?.let { index ->
                        initialSubtitleConfiguration(plan, index)
                    }))
                    if (plan.startPositionMs > 0) it.seekTo(plan.startPositionMs)
                }
        } catch (failure: Throwable) {
            playerBeingBuilt?.release()
            PlaybackStreamCache.release(this, cacheLease, clearOnPlaybackEnd = false)
            throw failure
        }

        val previousPlayer = currentPlayer
        val previousHandle = currentHandle
        val previousCacheLease = currentCacheLease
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
        currentCacheLease = cacheLease
        clearCacheOnPlaybackEnd = options.clearDiskCacheOnPlaybackEnd
        if (previousPlayer != null) {
            previousHandle?.finish(previousPlayer.currentPosition)
            previousPlayer.release()
            PlaybackStreamCache.release(this, previousCacheLease, clearOnPlaybackEnd = false)
        }
        return player
    }

    internal fun close(handle: PlaybackHandle? = currentHandle) {
        if (handle == null || handle !== currentHandle) return
        val player = currentPlayer ?: return
        val cacheLease = currentCacheLease
        val shouldClearCache = clearCacheOnPlaybackEnd
        currentHandle = null
        currentPlayer = null
        currentCacheLease = null
        clearCacheOnPlaybackEnd = false
        // long：先结束系统媒体会话，再释放播放器和它独占的 Emby 会话。
        session?.let {
            removeSession(it)
            it.release()
        }
        session = null
        handle.finish(player.currentPosition)
        player.release()
        PlaybackStreamCache.release(this, cacheLease, clearOnPlaybackEnd = shouldClearCache)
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
