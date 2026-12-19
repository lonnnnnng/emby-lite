package com.yellowgm.emby.ui.player

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.yellowgm.emby.data.EmbyRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class SubtitleFontPicker(val loading: Boolean, val choose: () -> Unit, val reset: () -> Unit)

@Composable
internal fun rememberSubtitleFontPicker(
    repository: EmbyRepository,
    onPickerState: (Boolean) -> Unit = {},
): SubtitleFontPicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        onPickerState(false)
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            loading = true
            val name = withContext(Dispatchers.IO) {
                if (loadSubtitleFont(context, uri) == null) return@withContext null
                runCatching {
                    // long：字体在系统文件选择器关闭后仍要供后续播放读取，因此保存只读权限。
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.map { it ?: "自定义字体" }.getOrNull()
            }
            if (name == null) {
                Toast.makeText(context, "无法读取字体，请选择有效的 TTF 或 OTF 文件", Toast.LENGTH_SHORT).show()
            } else {
                val previous = repository.playbackPrefs.value.options.subtitles.fontUri
                repository.updatePlaybackPrefs { prefs ->
                    prefs.copy(options = prefs.options.copy(subtitles = prefs.options.subtitles.copy(
                        fontUri = uri.toString(), fontName = name,
                    )))
                }
                if (previous != uri.toString()) releaseFont(context.contentResolver, previous)
            }
            loading = false
        }
    }
    return SubtitleFontPicker(
        loading = loading,
        choose = {
            onPickerState(true)
            picker.launch(arrayOf("*/*"))
        },
        reset = {
            scope.launch {
                val previous = repository.playbackPrefs.value.options.subtitles.fontUri
                repository.updatePlaybackPrefs { prefs ->
                    prefs.copy(options = prefs.options.copy(subtitles = prefs.options.subtitles.copy(
                        fontUri = null, fontName = null,
                    )))
                }
                releaseFont(context.contentResolver, previous)
            }
        },
    )
}

private suspend fun releaseFont(resolver: android.content.ContentResolver, uri: String?) = withContext(Dispatchers.IO) {
    if (uri != null) runCatching {
        resolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    Unit
}
