package com.yellowgm.emby.ui.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * Hands the current stream to another video app (VLC, mpv, MX Player…).
 *
 * The URL already carries api_key / DeviceId, so an external player needs no Emby
 * knowledge; a progress hint is passed as extras for players that support it.
 */
object ExternalPlayer {

    data class Candidate(val label: String, val packageName: String)

    fun candidates(context: Context): List<Candidate> {
        // Query by mime type only: apps that register an intent-filter for video/*
        // without a concrete data URI are still valid targets.
        val probe = Intent(Intent.ACTION_VIEW).apply {
            type = "video/*"
        }
        val resolved: List<android.content.pm.ResolveInfo> = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.queryIntentActivities(probe, 0)
        }.getOrDefault(emptyList())
        return resolved
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                Candidate(info.loadLabel(context.packageManager).toString(), pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label }
            .also { android.util.Log.d("EmbyDebug", "external players=${it.size} ${it.map { c -> c.label }}") }
    }

    /** Launches the chosen player at the given position; falls back to a system chooser. */
    fun launch(
        context: Context,
        url: String,
        title: String,
        positionMs: Long,
        packageName: String? = null,
    ): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), "video/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra("title", title)
            putExtra("position", positionMs)
            putExtra("startPositionMs", positionMs)
            if (packageName != null) setPackage(packageName)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrElse {
            // Package refused the intent: retry without pinning it.
            runCatching {
                context.startActivity(
                    Intent(intent).apply { setPackage(null) },
                )
                true
            }.getOrDefault(false)
        }
    }
}
