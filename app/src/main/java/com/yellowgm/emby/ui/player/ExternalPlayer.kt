package com.yellowgm.emby.ui.player

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Hands the current stream to another video app (VLC, mpv, MX Player…).
 *
 * The URL already carries api_key / DeviceId, so an external player needs no Emby
 * knowledge; a progress hint is passed as extras for players that support it.
 */
object ExternalPlayer {

    data class Candidate(val label: String, val packageName: String, val activityName: String)

    fun candidates(context: Context, networkOnly: Boolean = false): List<Candidate> {
        val probe = Intent(Intent.ACTION_VIEW).apply {
            // long：从详情交给外部 App 的一定是网络流，过滤只支持本地文件的入口。
            if (networkOnly) setDataAndType(Uri.parse("https://example.invalid/media.mp4"), "video/*")
            else type = "video/*"
        }
        val resolved: List<android.content.pm.ResolveInfo> = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.queryIntentActivities(probe, 0)
        }.getOrDefault(emptyList())
        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val activity = info.activityInfo.name ?: return@mapNotNull null
                Candidate(info.loadLabel(context.packageManager).toString(), pkg, activity)
            }
            .distinctBy { if (networkOnly) it.activityName else it.packageName }
            .sortedBy { it.label }
            .also {
                // long：已安装应用名称只用于本机排查外部播放器发现问题，不写入正式包系统日志。
                if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                    android.util.Log.d("EmbyDebug", "external players=${it.size} ${it.map { c -> c.label }}")
                }
            }
    }

    /** Launches the chosen player at the given position; falls back to a system chooser. */
    fun launch(
        context: Context,
        url: String,
        title: String,
        positionMs: Long,
        packageName: String? = null,
        activityName: String? = null,
        allowFallback: Boolean = true,
    ): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), "video/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra("title", title)
            putExtra("position", positionMs)
            putExtra("startPositionMs", positionMs)
            if (packageName != null && activityName != null) setClassName(packageName, activityName)
            else if (packageName != null) setPackage(packageName)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            if (!allowFallback) return false
            // Package refused the intent: retry without pinning it.
            runCatching {
                context.startActivity(
                    Intent(intent).apply { setPackage(null); component = null },
                )
                true
            }.getOrDefault(false)
        }
    }
}
