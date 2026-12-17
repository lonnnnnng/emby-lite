package com.yellowgm.emby.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.SubtitleAppearance
import com.yellowgm.emby.data.SubtitleStyle
import com.yellowgm.emby.ui.common.HillsChoiceRow
import com.yellowgm.emby.ui.common.HillsDivider
import com.yellowgm.emby.ui.common.HillsGroup
import com.yellowgm.emby.ui.player.loadSubtitleFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ImageCacheOptions() {
    val context = LocalContext.current
    val loader = remember(context) { SingletonImageLoader.get(context) }
    val scope = rememberCoroutineScope()
    var sizes by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    fun currentSizes() = (loader.diskCache?.size ?: 0L) to (loader.memoryCache?.size ?: 0L)
    LaunchedEffect(loader) { sizes = withContext(Dispatchers.IO) { currentSizes() } }
    HillsGroup {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            val size = sizes
            val label = if (size == null) "正在统计占用…" else
                "磁盘 ${Formatter.formatShortFileSize(context, size.first)} · 内存 ${Formatter.formatShortFileSize(context, size.second)}"
            Text(label, Modifier.padding(horizontal = 6.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
            TextButton(enabled = size != null && !clearing, onClick = { confirm = true }) {
                Text(if (clearing) "正在清空…" else "清空图片缓存")
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("清空图片缓存") },
        text = { Text("下次浏览时会重新加载图片。") },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                clearing = true
                scope.launch {
                    // long：清理实际供首页和卡片使用的 Coil 单例，磁盘操作放在 IO 线程。
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            loader.memoryCache?.clear()
                            loader.diskCache?.clear()
                            currentSizes()
                        }
                    }
                    clearing = false
                    result.onSuccess { sizes = it }
                    Toast.makeText(context, if (result.isSuccess) "图片缓存已清空" else "无法清空图片缓存", Toast.LENGTH_SHORT).show()
                }
            }) { Text("清空") }
        },
    )
}

@Composable
internal fun SubtitleAppearanceOptions(repository: EmbyRepository, appearance: SubtitleAppearance) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun update(transform: (SubtitleAppearance) -> SubtitleAppearance) {
        scope.launch {
            repository.updatePlaybackPrefs { prefs ->
                prefs.copy(options = prefs.options.copy(subtitles = transform(prefs.options.subtitles)))
            }
        }
    }
    var loading by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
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
    HillsGroup {
        HillsChoiceRow("字幕样式", appearance.style.title, SubtitleStyle.entries.map { it.title }) { index ->
            update { it.copy(style = SubtitleStyle.entries[index]) }
        }
        HillsDivider()
        val scales = listOf(75, 100, 125, 150, 175, 200)
        HillsChoiceRow("字幕大小", "${appearance.scalePercent}%", scales.map { "$it%" }) { index ->
            update { it.copy(scalePercent = scales[index]) }
        }
        HillsDivider()
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text("字幕字体 · ${appearance.fontName ?: "系统默认"}", Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium)
            TextButton(enabled = !loading, onClick = { picker.launch(arrayOf("*/*")) }) {
                Text(if (loading) "正在读取字体…" else "选择字体文件")
            }
            if (appearance.fontUri != null) {
                TextButton(enabled = !loading, onClick = {
                    scope.launch {
                        val previous = repository.playbackPrefs.value.options.subtitles.fontUri
                        repository.updatePlaybackPrefs { prefs ->
                            prefs.copy(options = prefs.options.copy(subtitles = prefs.options.subtitles.copy(
                                fontUri = null, fontName = null,
                            )))
                        }
                        releaseFont(context.contentResolver, previous)
                    }
                }) { Text("恢复系统字体") }
            }
        }
    }
}

private suspend fun releaseFont(resolver: android.content.ContentResolver, uri: String?) = withContext(Dispatchers.IO) {
    if (uri != null) runCatching {
        resolver.releasePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    Unit
}
