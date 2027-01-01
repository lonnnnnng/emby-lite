@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.yellowgm.emby.MainActivity
import com.yellowgm.emby.data.EmbyApi
import com.yellowgm.emby.data.PlayerOptions
import com.yellowgm.emby.data.Session
import okhttp3.OkHttpClient
import java.net.URL

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var sessionPlayer: EpisodeNavigationPlayer? = null
    private var currentHandle: PlaybackHandle? = null
    private var currentPlayer: ExoPlayer? = null
    private var currentCacheLease: PlaybackStreamCache.Lease? = null
    private var clearCacheOnPlaybackEnd = false
    private var backgroundPlaybackRequested = false
    private var backgroundAudioOnly = false
    private var nextEpisodeAvailable = false
    private var nextEpisodeAction: (() -> Unit)? = null
    private var ownsForegroundNotification = false
    private val notificationHandler = Handler(Looper.getMainLooper())
    private var notificationArtworkUrl: String? = null
    private var notificationArtwork: Bitmap? = null
    private var notificationArtworkLoading = false
    private var notificationArtworkRequestId = 0L
    private inner class EpisodeNavigationPlayer(player: Player) : ForwardingPlayer(player) {
        private fun canMoveToNextEpisode(): Boolean = nextEpisodeAvailable && nextEpisodeAction != null

        override fun getAvailableCommands(): Player.Commands =
            super.getAvailableCommands().buildUpon()
                .addIf(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, canMoveToNextEpisode())
                .build()

        override fun hasNextMediaItem(): Boolean = canMoveToNextEpisode()

        @Suppress("OVERRIDE_DEPRECATION")
        override fun next() {
            moveToNextEpisode()
        }

        override fun seekToNextMediaItem() {
            moveToNextEpisode()
        }

        private fun moveToNextEpisode() {
            if (canMoveToNextEpisode()) nextEpisodeAction?.invoke()
        }
    }

    private val notificationTick = object : Runnable {
        override fun run() {
            syncBackgroundForeground()
            if (currentPlayer?.playWhenReady == true && session == null) {
                notificationHandler.postDelayed(this, 1_000L)
            }
        }
    }
    private val binding = PlayerBinding()

    override fun onCreate() {
        super.onCreate()
        // long：明确媒体卡片的锁屏可见级别，避免系统把播放会话按私密通知策略隐藏。
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                MEDIA_SESSION_CHANNEL,
                getString(com.yellowgm.emby.R.string.media_playback_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { lockscreenVisibility = Notification.VISIBILITY_PUBLIC },
        )
        // long：统一系统锁屏与状态栏的媒体卡片样式，避免 Media3 默认频道名称和图标过于通用。
        val provider = DefaultMediaNotificationProvider.Builder(this)
                .setNotificationId(MEDIA_SESSION_NOTIFICATION_ID)
                .setChannelId(MEDIA_SESSION_CHANNEL)
                .setChannelName(com.yellowgm.emby.R.string.media_playback_channel)
                .build()
                .apply { setSmallIcon(android.R.drawable.ic_media_play) }
        setMediaNotificationProvider(provider)
    }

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
        artworkUrl: String? = null,
        seriesTitle: String? = null,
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
                    }, artworkUrl?.let(Uri::parse), seriesTitle))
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
        if (artworkUrl != notificationArtworkUrl) {
            // long：切集时使旧封面请求失效，避免迟到结果覆盖当前条目或挡住新封面加载。
            notificationArtworkRequestId += 1
            notificationArtworkLoading = false
            notificationArtworkUrl = artworkUrl
            notificationArtwork = null
            if (!mediaSessionEnabled) loadNotificationArtwork(artworkUrl, notificationArtworkRequestId)
        }
        // long：无 MediaSession 时后台播放也要由应用自己的 mediaPlayback 前台通知托住服务进程。
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                notificationHandler.removeCallbacks(notificationTick)
                syncBackgroundForeground()
                if (playWhenReady && session == null) notificationHandler.postDelayed(notificationTick, 1_000L)
            }
            override fun onPlaybackStateChanged(playbackState: Int) = syncBackgroundForeground()
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) = syncBackgroundForeground()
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
            loadNotificationArtwork(notificationArtworkUrl, notificationArtworkRequestId)
        }
        syncBackgroundForeground()
    }

    internal fun setBackgroundPlaybackActive(active: Boolean, audioOnly: Boolean) {
        backgroundPlaybackRequested = active
        backgroundAudioOnly = audioOnly
        syncBackgroundForeground()
    }

    private fun ensureMediaSession(player: ExoPlayer) {
        val navigablePlayer = EpisodeNavigationPlayer(player)
        sessionPlayer = navigablePlayer
        val current = session
        if (current != null) {
            current.player = navigablePlayer
            return
        }
        // long：锁屏和蓝牙控制只有开关启用时才注册系统会话，关闭后不留下旧 session。
        val launch = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val activity = PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, navigablePlayer)
            .setSessionActivity(activity)
            .build()
            .also(::addSession)
    }

    internal fun setNextEpisodeAction(action: (() -> Unit)?) {
        nextEpisodeAction = action
        updateNextEpisodeControl()
    }

    internal fun setNextEpisodeAvailable(available: Boolean) {
        nextEpisodeAvailable = available
        updateNextEpisodeControl()
    }

    private fun updateNextEpisodeControl() {
        currentPlayer?.let { player ->
            // long：用新的转发播放器发布 next 命令能力变化，让系统媒体卡片及时刷新第三个按钮。
            sessionPlayer = EpisodeNavigationPlayer(player)
            session?.player = sessionPlayer!!
        }
        // long：MediaSession 关闭时通知由本服务维护，队列状态变化后也要同步增删下一集操作。
        syncBackgroundForeground()
    }

    private fun releaseMediaSession() {
        session?.let {
            removeSession(it)
            it.release()
        }
        session = null
        sessionPlayer = null
    }

    private fun syncBackgroundForeground() {
        val player = currentPlayer
        val shouldKeepAlive = backgroundPlaybackRequested && player?.playWhenReady == true &&
            player.playbackState != androidx.media3.common.Player.STATE_ENDED &&
            player.playbackState != androidx.media3.common.Player.STATE_IDLE
        if (session != null || player == null) {
            removeOwnNotification()
            return
        }
        try {
            val notifications = getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                notifications.createNotificationChannel(
                    NotificationChannel(BACKGROUND_CHANNEL, "后台播放", NotificationManager.IMPORTANCE_LOW)
                        .apply { lockscreenVisibility = Notification.VISIBILITY_PUBLIC },
                )
            }
            val launch = Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val activity = PendingIntent.getActivity(this, BACKGROUND_NOTIFICATION_ID, launch, PendingIntent.FLAG_IMMUTABLE)
            val title = player.currentMediaItem?.mediaMetadata?.displayTitle
                ?: player.currentMediaItem?.mediaMetadata?.title
                ?: "Emby Lite"
            val hasNextEpisodeAction = nextEpisodeAvailable && nextEpisodeAction != null
            val notificationActions = playbackNotificationActions(hasNextEpisodeAction, player.playWhenReady)
            val notification = NotificationCompat.Builder(this, BACKGROUND_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(player.currentMediaItem?.mediaMetadata?.artist
                    ?: if (backgroundAudioOnly) "后台仅音频播放" else "正在播放")
                .setLargeIcon(notificationArtwork)
                .setContentIntent(activity)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(shouldKeepAlive)
                .setOnlyAlertOnce(true)
                .setStyle(androidx.media.app.NotificationCompat.MediaStyle().setShowActionsInCompactView(0, 1, 2))
                .apply {
                    // long：通知实际动作和 JVM 断言共用同一份有序定义，避免名称正确但点击动作错位。
                    notificationActions.forEach { action ->
                        val (icon, intentAction) = when (action.kind) {
                            PlaybackNotificationActionKind.REWIND -> android.R.drawable.ic_media_rew to ACTION_REWIND
                            PlaybackNotificationActionKind.PLAY_PAUSE ->
                                (if (player.playWhenReady) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play) to ACTION_PLAY_PAUSE
                            PlaybackNotificationActionKind.NEXT_EPISODE -> android.R.drawable.ic_media_next to ACTION_NEXT_EPISODE
                            PlaybackNotificationActionKind.FORWARD -> android.R.drawable.ic_media_ff to ACTION_FORWARD
                            PlaybackNotificationActionKind.STOP -> android.R.drawable.ic_menu_close_clear_cancel to ACTION_STOP
                        }
                        addAction(icon, action.label, serviceAction(intentAction))
                    }
                }
                .apply {
                    if (player.duration > 0) setProgress(player.duration.toInt(), player.currentPosition.toInt(), false)
                }
                .build()
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else 0
            if (shouldKeepAlive) {
                if (ownsForegroundNotification) {
                    getSystemService(NotificationManager::class.java).notify(BACKGROUND_NOTIFICATION_ID, notification)
                } else {
                    ServiceCompat.startForeground(this, BACKGROUND_NOTIFICATION_ID, notification, type)
                    ownsForegroundNotification = true
                }
            } else if (ownsForegroundNotification) {
                // long：暂停时保留锁屏/状态栏卡片和恢复按钮，但释放前台服务占用。
                getSystemService(NotificationManager::class.java).notify(BACKGROUND_NOTIFICATION_ID, notification)
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
                ownsForegroundNotification = false
            } else {
                getSystemService(NotificationManager::class.java).notify(BACKGROUND_NOTIFICATION_ID, notification)
            }
        } catch (_: IllegalStateException) {
            // long：系统拒绝后台提升时不终止当前音频管线，前台返回后仍可继续控制或停止播放。
        } catch (_: SecurityException) {
            // long：通知权限被拒绝时保留播放器状态，系统通知不可用不应导致用户正在听的音频闪退。
        }
    }

    private fun stopOwnForegroundNotification() {
        if (ownsForegroundNotification) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            ownsForegroundNotification = false
        }
        getSystemService(NotificationManager::class.java).cancel(BACKGROUND_NOTIFICATION_ID)
    }

    private fun removeOwnNotification() {
        notificationHandler.removeCallbacks(notificationTick)
        stopOwnForegroundNotification()
        getSystemService(NotificationManager::class.java).cancel(BACKGROUND_NOTIFICATION_ID)
    }

    private fun loadNotificationArtwork(artworkUrl: String?, requestId: Long) {
        if (artworkUrl.isNullOrBlank() || notificationArtworkLoading || requestId != notificationArtworkRequestId) return
        notificationArtworkLoading = true
        Thread {
            val bitmap = runCatching {
                URL(artworkUrl).openStream().buffered().use { stream ->
                    stream.mark(8 * 1024 * 1024)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(stream, null, bounds)
                    stream.reset()
                    val sample = maxOf(bounds.outWidth / 512, bounds.outHeight / 512, 1)
                    BitmapFactory.decodeStream(stream, null, BitmapFactory.Options().apply { inSampleSize = sample })
                }
            }.getOrNull()
            notificationHandler.post {
                if (!isCurrentNotificationArtworkRequest(
                        requestId,
                        notificationArtworkRequestId,
                        artworkUrl,
                        notificationArtworkUrl,
                    )
                ) return@post
                notificationArtworkLoading = false
                if (bitmap != null) {
                    notificationArtwork = bitmap
                    syncBackgroundForeground()
                }
            }
        }.apply { name = "EmbyNotificationArtwork"; isDaemon = true }.start()
    }

    private fun serviceAction(action: String): PendingIntent = PendingIntent.getService(
        this,
        action.hashCode(),
        Intent(this, PlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> currentPlayer?.let { if (it.isPlaying) it.pause() else it.play() }
            ACTION_REWIND -> currentPlayer?.seekBack()
            ACTION_NEXT_EPISODE -> if (nextEpisodeAvailable) nextEpisodeAction?.invoke()
            ACTION_FORWARD -> currentPlayer?.seekForward()
            ACTION_STOP -> close()
        }
        syncBackgroundForeground()
        return START_NOT_STICKY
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
        notificationHandler.removeCallbacks(notificationTick)
        notificationArtworkUrl = null
        notificationArtwork = null
        notificationArtworkRequestId += 1
        notificationArtworkLoading = false
        handle.finish(player.currentPosition)
        player.release()
        PlaybackStreamCache.release(this, cacheLease, clearOnPlaybackEnd = shouldClearCache)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = currentPlayer
        val keepBackgroundPlayback = shouldKeepPlaybackAfterTaskRemoved(
            backgroundRequested = backgroundPlaybackRequested,
            hasPlayer = player != null,
            playbackEnded = player?.playbackState == Player.STATE_ENDED,
            playbackIdle = player == null || player.playbackState == Player.STATE_IDLE,
        )
        if (keepBackgroundPlayback) {
            // long：用户选择后台继续播放时，移除最近任务只收起界面，不应结束媒体服务。
            return
        }
        close()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        close()
        releaseMediaSession()
        stopOwnForegroundNotification()
        notificationHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val BIND_PLAYER = "com.yellowgm.emby.BIND_PLAYBACK_PLAYER"
        private const val BACKGROUND_CHANNEL = "player_background_playback_v2"
        private const val BACKGROUND_NOTIFICATION_ID = 31
        private const val MEDIA_SESSION_CHANNEL = "emby_media_playback_v2"
        private const val MEDIA_SESSION_NOTIFICATION_ID = 1001
        private const val ACTION_PLAY_PAUSE = "com.yellowgm.emby.action.PLAY_PAUSE"
        private const val ACTION_REWIND = "com.yellowgm.emby.action.REWIND"
        private const val ACTION_NEXT_EPISODE = "com.yellowgm.emby.action.NEXT_EPISODE"
        private const val ACTION_FORWARD = "com.yellowgm.emby.action.FORWARD"
        private const val ACTION_STOP = "com.yellowgm.emby.action.STOP"

        internal fun bindingIntent(context: Context) = Intent(context, PlaybackService::class.java).setAction(BIND_PLAYER)
    }
}

internal fun streamDataSource(client: OkHttpClient, session: Session): OkHttpDataSource.Factory =
    OkHttpDataSource.Factory(client.withPlaybackIdentity(session))
        .setUserAgent("Emby/${EmbyApi.CLIENT_VERSION} (Android)")

internal fun isCurrentNotificationArtworkRequest(
    requestId: Long,
    activeRequestId: Long,
    requestedUrl: String?,
    activeUrl: String?,
): Boolean = requestId == activeRequestId && requestedUrl == activeUrl

/**
 * 返回自建通知的动作顺序，供通知构建和 JVM 回归共同使用。
 *
 * long：下一集是条件动作，必须在通知列表中固定插入位置，系统紧凑媒体卡片才不会把快进误显示成下一集。
 */
internal enum class PlaybackNotificationActionKind { REWIND, PLAY_PAUSE, NEXT_EPISODE, FORWARD, STOP }

internal data class PlaybackNotificationAction(val kind: PlaybackNotificationActionKind, val label: String)

internal fun playbackNotificationActions(
    hasNextEpisodeAction: Boolean,
    playing: Boolean,
): List<PlaybackNotificationAction> = buildList {
    add(PlaybackNotificationAction(PlaybackNotificationActionKind.REWIND, "快退"))
    add(PlaybackNotificationAction(PlaybackNotificationActionKind.PLAY_PAUSE, if (playing) "暂停" else "播放"))
    if (hasNextEpisodeAction) {
        add(PlaybackNotificationAction(PlaybackNotificationActionKind.NEXT_EPISODE, "下一集"))
    }
    add(PlaybackNotificationAction(PlaybackNotificationActionKind.FORWARD, "快进"))
    add(PlaybackNotificationAction(PlaybackNotificationActionKind.STOP, "停止"))
}
