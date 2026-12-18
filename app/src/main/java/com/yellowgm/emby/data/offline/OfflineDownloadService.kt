package com.yellowgm.emby.data.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.yellowgm.emby.EmbyApp
import com.yellowgm.emby.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class OfflineDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val downloads get() = (application as EmbyApp).container.downloads
    private lateinit var notifications: NotificationManager
    private var trackingProgress = false

    override fun onCreate() {
        super.onCreate()
        notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "离线下载", NotificationManager.IMPORTANCE_LOW),
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(), foregroundType,
            )
        } catch (_: IllegalStateException) {
            downloads.serviceUnavailable()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!trackingProgress) {
            trackingProgress = true
            scope.launch {
                downloads.state.collect { index ->
                    val task = index.downloads.firstOrNull { it.status == DownloadStatus.DOWNLOADING }
                        ?: index.downloads.firstOrNull { it.status == DownloadStatus.WAITING_WIFI }
                    notifications.notify(NOTIFICATION_ID, notification(task))
                }
            }
        }
        scope.launch {
            try {
                downloads.runQueue()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                downloads.serviceUnavailable()
            } finally {
                // long：有新任务同时提交时，旧请求结束不能停止新一轮队列处理。
                stopSelf(startId)
            }
        }
        // long：系统结束进程后保留断点，由用户从下载中心继续，避免系统后台启动限制或意外消耗流量。
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        scope.cancel()
        downloads.serviceUnavailable()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(task: OfflineDownload? = null): Notification {
        val open = Intent(this, MainActivity::class.java)
            .setAction(OPEN_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(this, 8, open, PendingIntent.FLAG_IMMUTABLE)
        val percent = task?.let { active ->
            active.totalBytes?.takeIf { it > 0 }?.let { (active.receivedBytes.toDouble() * 100 / it).toInt().coerceIn(0, 100) }
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("离线下载")
            .setContentText(if (task?.status == DownloadStatus.WAITING_WIFI) "等待 Wi-Fi" else "正在处理下载任务")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .setProgress(100, percent ?: 0, percent == null && task?.status != DownloadStatus.WAITING_WIFI)
            .build()
    }

    internal companion object {
        const val OPEN_DOWNLOADS = "com.yellowgm.emby.OPEN_DOWNLOADS"
        private const val CHANNEL = "offline_download"
        private const val NOTIFICATION_ID = 21

        fun start(context: Context, downloads: OfflineDownloads) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, OfflineDownloadService::class.java))
            } catch (_: IllegalStateException) {
                downloads.serviceUnavailable()
            }
        }
    }
}
