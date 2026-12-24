@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.content.Intent
import android.os.Build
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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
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
    private var backgroundPlaybackRequested = false
    private var backgroundAudioOnly = false
    private var ownsForegroundNotification = false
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
        mediaSessionEnabled: Boolean = true,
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
        if (mediaSessionEnabled) ensureMediaSession(player) else releaseMediaSession()
        currentPlayer = player
        currentHandle = handle
        currentCacheLease = cacheLease
        clearCacheOnPlaybackEnd = options.clearDiskCacheOnPlaybackEnd
        // long：无 MediaSession 时后台播放也要由应用自己的 mediaPlayback 前台通知托住服务进程。
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = syncBackgroundForeground()
            override fun onPlaybackStateChanged(playbackState: Int) = syncBackgroundForeground()
        })
        syncBackgroundForeground()
        if (previousPlayer != null) {
            previousHandle?.finish(previousPlayer.currentPosition)
            previousPlayer.release()
            PlaybackStreamCache.release(this, previousCacheLease, clearOnPlaybackEnd = false)
        }
        return player
    }

    internal fun setMediaSessionEnabled(enabled: Boolean) {
        val player = currentPlayer ?: return
        if (enabled) {
            stopOwnForegroundNotification()
            ensureMediaSession(player)
        } else {
            releaseMediaSession()
        }
        syncBackgroundForeground()
    }

    internal fun setBackgroundPlaybackActive(active: Boolean, audioOnly: Boolean) {
        backgroundPlaybackRequested = active
        backgroundAudioOnly = audioOnly
        syncBackgroundForeground()
    }

    private fun ensureMediaSession(player: ExoPlayer) {
        val current = session
        if (current != null) {
            current.player = player
            return
        }
        // long：锁屏和蓝牙控制只有开关启用时才注册系统会话，关闭后不留下旧 session。
        val launch = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val activity = PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setSessionActivity(activity).build().also(::addSession)
    }

    private fun releaseMediaSession() {
        session?.let {
            removeSession(it)
            it.release()
        }
        session = null
    }

    private fun syncBackgroundForeground() {
        val player = currentPlayer
        val shouldKeepAlive = backgroundPlaybackRequested && player?.playWhenReady == true &&
            player.playbackState != androidx.media3.common.Player.STATE_ENDED
        if (session != null || !shouldKeepAlive) {
            stopOwnForegroundNotification()
            return
        }
        try {
            val notifications = getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                notifications.createNotificationChannel(
                    NotificationChannel(BACKGROUND_CHANNEL, "后台播放", NotificationManager.IMPORTANCE_LOW),
                )
            }
            val launch = Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val activity = PendingIntent.getActivity(this, BACKGROUND_NOTIFICATION_ID, launch, PendingIntent.FLAG_IMMUTABLE)
            val notification = NotificationCompat.Builder(this, BACKGROUND_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("Emby Lite")
                .setContentText(if (backgroundAudioOnly) "后台仅音频播放" else "正在后台播放")
                .setContentIntent(activity)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build()
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else 0
            ServiceCompat.startForeground(this, BACKGROUND_NOTIFICATION_ID, notification, type)
            ownsForegroundNotification = true
        } catch (_: IllegalStateException) {
            // long：系统拒绝后台提升时不终止当前音频管线，前台返回后仍可继续控制或停止播放。
        } catch (_: SecurityException) {
            // long：通知权限被拒绝时保留播放器状态，系统通知不可用不应导致用户正在听的音频闪退。
        }
    }

    private fun stopOwnForegroundNotification() {
        if (!ownsForegroundNotification) return
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        ownsForegroundNotification = false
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
        // long：先结束系统媒体会话和自管前台通知，再释放播放器及其独占的 Emby 会话。
        releaseMediaSession()
        stopOwnForegroundNotification()
        backgroundPlaybackRequested = false
        backgroundAudioOnly = false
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
        releaseMediaSession()
        stopOwnForegroundNotification()
        super.onDestroy()
    }

    companion object {
        private const val BIND_PLAYER = "com.yellowgm.emby.BIND_PLAYBACK_PLAYER"
        private const val BACKGROUND_CHANNEL = "player_background_playback"
        private const val BACKGROUND_NOTIFICATION_ID = 31

        internal fun bindingIntent(context: Context) = Intent(context, PlaybackService::class.java).setAction(BIND_PLAYER)
    }
}

internal fun streamDataSource(client: OkHttpClient, session: Session): OkHttpDataSource.Factory =
    OkHttpDataSource.Factory(client.withPlaybackIdentity(session))
        .setUserAgent("Emby/${EmbyApi.CLIENT_VERSION} (Android)")
