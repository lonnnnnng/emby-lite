package com.yellowgm.emby.ui.settings

import android.text.format.Formatter
import android.widget.Toast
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
import com.yellowgm.emby.data.MediaPreferences
import com.yellowgm.emby.data.SubtitleAppearance
import com.yellowgm.emby.data.SubtitleStyle
import com.yellowgm.emby.data.mediaCacheTtlOptions
import com.yellowgm.emby.di.ImageCacheExpiryManager
import com.yellowgm.emby.ui.common.HillsChoiceRow
import com.yellowgm.emby.ui.common.HillsDivider
import com.yellowgm.emby.ui.common.HillsGroup
import com.yellowgm.emby.ui.common.HillsToggleRow
import com.yellowgm.emby.ui.player.rememberSubtitleFontPicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MediaCacheOptions(repository: EmbyRepository, prefs: MediaPreferences) {
    val context = LocalContext.current
    val loader = remember(context) { SingletonImageLoader.get(context) }
    val scope = rememberCoroutineScope()
    var imageSizes by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var dataSize by remember { mutableLongStateOf(0L) }
    var confirmDataClear by remember { mutableStateOf(false) }
    var confirmImageClear by remember { mutableStateOf(false) }
    var clearingData by remember { mutableStateOf(false) }
    var clearingImage by remember { mutableStateOf(false) }
    fun currentSizes() = (loader.diskCache?.size ?: 0L) to (loader.memoryCache?.size ?: 0L)
    LaunchedEffect(loader) { imageSizes = withContext(Dispatchers.IO) { currentSizes() } }
    LaunchedEffect(repository, prefs.dataCacheEnabled, prefs.dataCacheTtlDays) {
        dataSize = repository.mediaDataCacheSizeBytes()
    }
    HillsGroup {
        HillsToggleRow("数据缓存", prefs.dataCacheEnabled,
            "开启后请求期间先显示本机媒体数据；关闭后等待服务器结果，缓存仍保留") { enabled ->
            repository.updateMediaPreferences { it.copy(dataCacheEnabled = enabled) }
        }
        HillsDivider()
        HillsChoiceRow(
            "数据缓存过期时间",
            cacheTtlTitle(prefs.dataCacheTtlDays),
            mediaCacheTtlOptions.map { it.second },
        ) { index ->
            val days = mediaCacheTtlOptions[index].first
            repository.updateMediaPreferences { it.copy(dataCacheTtlDays = days) }
        }
        HillsDivider()
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text("数据缓存大小 · ${Formatter.formatShortFileSize(context, dataSize)}",
                Modifier.padding(horizontal = 6.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
            TextButton(enabled = !clearingData, onClick = { confirmDataClear = true }) {
                Text(if (clearingData) "正在清空…" else "清空数据缓存")
            }
        }
        HillsDivider()
        HillsChoiceRow(
            "图片缓存过期时间",
            cacheTtlTitle(prefs.imageCacheTtlDays),
            mediaCacheTtlOptions.map { it.second },
        ) { index ->
            val days = mediaCacheTtlOptions[index].first
            repository.updateMediaPreferences { it.copy(imageCacheTtlDays = days) }
        }
        HillsDivider()
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text("图片缓存大小", Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val size = imageSizes
            val label = if (size == null) "正在统计占用…" else
                "磁盘 ${Formatter.formatShortFileSize(context, size.first)} · 内存 ${Formatter.formatShortFileSize(context, size.second)}"
            Text(label, Modifier.padding(horizontal = 6.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
            TextButton(enabled = size != null && !clearingImage, onClick = { confirmImageClear = true }) {
                Text(if (clearingImage) "正在清空…" else "清空图片缓存")
            }
        }
    }
    if (confirmDataClear) AlertDialog(
        onDismissRequest = { confirmDataClear = false },
        title = { Text("清空数据缓存") },
        text = { Text("下次浏览媒体库时会重新从服务器读取列表数据。") },
        dismissButton = { TextButton(onClick = { confirmDataClear = false }) { Text("取消") } },
        confirmButton = {
            TextButton(onClick = {
                confirmDataClear = false
                clearingData = true
                scope.launch {
                    val result = runCatching { repository.clearMediaDataCache() }
                    clearingData = false
                    if (result.isSuccess) dataSize = 0L
                    Toast.makeText(context, if (result.isSuccess) "数据缓存已清空" else "无法清空数据缓存", Toast.LENGTH_SHORT).show()
                }
            }) { Text("清空") }
        },
    )
    if (confirmImageClear) AlertDialog(
        onDismissRequest = { confirmImageClear = false },
        title = { Text("清空图片缓存") },
        text = { Text("下次浏览时会重新加载图片。") },
        dismissButton = { TextButton(onClick = { confirmImageClear = false }) { Text("取消") } },
        confirmButton = {
            TextButton(onClick = {
                confirmImageClear = false
                clearingImage = true
                scope.launch {
                    // long：清理首页与媒体库共用的 Coil 单例，并重置图片缓存的有效期起点。
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            loader.memoryCache?.clear()
                            loader.diskCache?.clear()
                            ImageCacheExpiryManager.markCacheCleared(context)
                            currentSizes()
                        }
                    }
                    clearingImage = false
                    result.onSuccess { imageSizes = it }
                    Toast.makeText(context, if (result.isSuccess) "图片缓存已清空" else "无法清空图片缓存", Toast.LENGTH_SHORT).show()
                }
            }) { Text("清空") }
        },
    )
}

private fun cacheTtlTitle(days: Int): String =
    mediaCacheTtlOptions.firstOrNull { it.first == days }?.second ?: "${days.coerceAtLeast(1)} 天（旧设置）"

@Composable
internal fun SubtitleAppearanceOptions(repository: EmbyRepository, appearance: SubtitleAppearance) {
    val scope = rememberCoroutineScope()
    fun update(transform: (SubtitleAppearance) -> SubtitleAppearance) {
        scope.launch {
            repository.updatePlaybackPrefs { prefs ->
                prefs.copy(options = prefs.options.copy(subtitles = transform(prefs.options.subtitles)))
            }
        }
    }
    val font = rememberSubtitleFontPicker(repository)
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
            TextButton(enabled = !font.loading, onClick = font.choose) {
                Text(if (font.loading) "正在读取字体…" else "选择字体文件")
            }
            if (appearance.fontUri != null) {
                TextButton(enabled = !font.loading, onClick = font.reset) { Text("恢复系统字体") }
            }
        }
    }
}
