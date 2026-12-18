package com.yellowgm.emby.ui.detail

import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.ItemManagement
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.MediaStream
import com.yellowgm.emby.data.ManagedImage
import com.yellowgm.emby.data.RemoteImage
import com.yellowgm.emby.data.RemoteSubtitle
import com.yellowgm.emby.data.Session
import com.yellowgm.emby.data.value
import com.yellowgm.emby.data.versionLabel
import com.yellowgm.emby.ui.common.HillsChoiceRow
import com.yellowgm.emby.ui.common.MediaCover
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.OffsetDateTime

internal class DetailTask(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.detailOperationMessage()
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun rememberDetailTask(): DetailTask {
    val scope = rememberCoroutineScope()
    return remember(scope) { DetailTask(scope) }
}

@Composable
internal fun TaskFeedback(task: DetailTask) {
    if (task.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    task.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
internal fun MetadataDetailSheet(
    media: ItemManagement,
    owner: Session,
    item: EmbyItem,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val task = rememberDetailTask()
    var original by remember { mutableStateOf<JsonObject?>(null) }
    val fields = remember(item.type) {
        buildMap {
            put("Name", "标题")
            put("OriginalTitle", "原标题")
            put("ForcedSortName", "排序标题")
            put("DateCreated", "加入日期（ISO 8601）")
            if (item.type == "Episode") {
                put("ParentIndexNumber", "季编号")
                put("IndexNumber", "集编号")
            }
            if (item.type in setOf("Movie", "Series")) put("ProductionYear", "年份")
            put("CommunityRating", "公众评分")
            put("Overview", "简介")
        }
    }
    val values = remember { mutableStateMapOf<String, String>() }
    fun load() = task.run {
        val data = media.metadata(owner, item.id)
        fields.keys.forEach { values[it] = data.value(it).orEmpty() }
        original = data
    }
    LaunchedEffect(Unit) { load() }
    DetailSheet(onDismiss, "编辑元数据", busy = task.busy) {
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleSmall)
            TaskFeedback(task)
            val saved = original
            if (saved == null) {
                if (!task.busy) TextButton(onClick = ::load) { Text("重新读取") }
            } else {
                saved.value("Path")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                for ((key, label) in fields) {
                    OutlinedTextField(
                        value = values[key].orEmpty(),
                        onValueChange = { values[key] = it },
                        label = { Text(label) },
                        singleLine = key != "Overview",
                        minLines = if (key == "Overview") 3 else 1,
                        keyboardOptions = KeyboardOptions(keyboardType = when (key) {
                            "ParentIndexNumber", "IndexNumber", "ProductionYear" -> KeyboardType.Number
                            "CommunityRating" -> KeyboardType.Decimal
                            else -> KeyboardType.Text
                        }),
                        enabled = !task.busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Button(onClick = {
                    task.run {
                        require(values["Name"].orEmpty().isNotBlank()) { "请输入标题" }
                        val changed = mutableMapOf<String, JsonElement>()
                        values.forEach { (key, value) ->
                            if (value != saved.value(key).orEmpty()) {
                                changed[key] = metadataValue(key, value)
                                if (key == "ForcedSortName") changed["SortName"] = changed.getValue(key)
                            }
                        }
                        media.updateMetadata(owner, item.id, changed)
                        if (changed.isNotEmpty()) onSaved()
                        onDismiss()
                    }
                }, enabled = !task.busy, modifier = Modifier.fillMaxWidth()) { Text("保存") }
            }
        }
    }
}

private fun metadataValue(key: String, raw: String): JsonElement = when (key) {
    "ParentIndexNumber", "IndexNumber", "ProductionYear" -> if (raw.isBlank()) JsonNull else {
        val value = raw.trim().toIntOrNull()?.takeIf { it >= 0 } ?: throw IllegalArgumentException("季、集和年份须为非负整数")
        JsonPrimitive(value)
    }
    "CommunityRating" -> if (raw.isBlank()) JsonNull else {
        val rating = raw.trim().toDoubleOrNull()?.takeIf { it in 0.0..10.0 } ?: throw IllegalArgumentException("评分范围为 0 至 10")
        JsonPrimitive(rating)
    }
    "DateCreated" -> if (raw.isBlank()) JsonNull else {
        try {
            JsonPrimitive(OffsetDateTime.parse(raw.trim()).toString())
        } catch (_: java.time.format.DateTimeParseException) {
            throw IllegalArgumentException("请填写含时区的日期，例如 2026-01-01T12:00:00+08:00")
        }
    }
    else -> JsonPrimitive(raw.trim())
}

@Composable
internal fun RefreshDetailDialog(
    media: ItemManagement,
    owner: Session,
    item: EmbyItem,
    onDismiss: () -> Unit,
    onSubmitted: () -> Unit,
) {
    val task = rememberDetailTask()
    var replaceMetadata by remember { mutableStateOf(false) }
    var replaceImages by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!task.busy) onDismiss() },
        title = { Text("刷新元数据") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name)
                Text("默认补充缺失的资料和图片。开启替换后，已有内容可能被服务器改写。")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(replaceMetadata, { replaceMetadata = it }, enabled = !task.busy)
                    Text("替换所有元数据")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(replaceImages, { replaceImages = it }, enabled = !task.busy)
                    Text("替换现有图片")
                }
                TaskFeedback(task)
            }
        },
        confirmButton = {
            TextButton(enabled = !task.busy, onClick = {
                task.run {
                    media.refresh(owner, item.id, replaceMetadata, replaceImages)
                    onSubmitted()
                    onDismiss()
                }
            }) { Text("刷新") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !task.busy) { Text("取消") } },
    )
}

private val imageTypes = linkedMapOf("Primary" to "海报", "Backdrop" to "背景图", "Logo" to "标题图", "Thumb" to "缩略图", "Banner" to "横幅")

@Composable
internal fun ImageDetailSheet(
    media: ItemManagement,
    owner: Session,
    item: EmbyItem,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val task = rememberDetailTask()
    val context = LocalContext.current
    var type by remember { mutableStateOf("Primary") }
    var images by remember { mutableStateOf<List<ManagedImage>?>(null) }
    var results by remember { mutableStateOf<List<RemoteImage>?>(null) }
    var deleting by remember { mutableStateOf<ManagedImage?>(null) }
    var choosing by remember { mutableStateOf<RemoteImage?>(null) }
    fun load() = task.run { images = media.images(owner, item.id) }
    LaunchedEffect(Unit) { load() }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val chosenType = type
            task.run {
                val (mime, base64) = withContext(Dispatchers.IO) {
                    val content = context.contentResolver
                    val mime = content.getType(uri)?.takeIf { it in setOf("image/jpeg", "image/png", "image/webp", "image/gif") }
                        ?: throw IllegalArgumentException("请选择 JPEG、PNG、WebP 或 GIF 图片")
                    // long：Emby 要求 Base64 请求体，先限制文件大小，避免大图转码占满进程内存。
                    val max = 10 * 1024 * 1024
                    val bytes = content.openInputStream(uri)?.use { input ->
                        val buffer = ByteArray(16 * 1024)
                        val output = java.io.ByteArrayOutputStream()
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            require(output.size() + read <= max) { "图片不得大于 10 MB" }
                            output.write(buffer, 0, read)
                        }
                        output.toByteArray()
                    } ?: error("无法读取图片")
                    require(bytes.isNotEmpty()) { "图片文件为空" }
                    mime to Base64.encodeToString(bytes, Base64.NO_WRAP)
                }
                media.uploadImage(owner, item.id, chosenType, mime, base64)
                onSaved()
                images = media.images(owner, item.id)
            }
        }
    }
    DetailSheet(onDismiss, "编辑图片", busy = task.busy) {
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleSmall)
            if (!task.busy) HillsChoiceRow("图片类型", imageTypes.getValue(type), imageTypes.values.toList()) { index ->
                type = imageTypes.keys.elementAt(index)
                results = null
            }
            TaskFeedback(task)
            val shown = images.orEmpty().filter { it.type == type }
            if (shown.isEmpty() && images != null) Text("此类型暂无图片")
            for (image in shown) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    MediaCover(item, media.imageUrl(owner, item.id, image), Modifier.size(100.dp, 70.dp))
                    Text("${imageTypes[image.type] ?: image.type} ${image.index + 1}", Modifier.weight(1f).padding(start = 10.dp))
                    TextButton(onClick = { deleting = image }, enabled = !task.busy) { Text("删除") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { filePicker.launch("image/*") }, enabled = !task.busy) { Text("上传图片") }
                TextButton(onClick = { task.run { results = media.remoteImages(owner, item.id, type) } }, enabled = !task.busy) { Text("搜索图片") }
                if (images == null && !task.busy) TextButton(onClick = ::load) { Text("重试") }
            }
            results?.let { matches ->
                if (matches.isEmpty()) Text("服务器图片源未返回结果")
                for (match in matches) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        MediaCover(item, match.url, Modifier.size(100.dp, 70.dp))
                        Text(listOfNotNull(match.provider, match.width?.let { "$it × ${match.height.orEmpty()}" })
                            .joinToString(" · "), Modifier.weight(1f).padding(start = 10.dp))
                        TextButton(onClick = { choosing = match }, enabled = !task.busy) { Text("使用") }
                    }
                }
            }
        }
    }
    deleting?.let { image ->
        ChangeConfirmation("删除图片", "从服务器上的「${item.name}」移除此图片？", "删除", { deleting = null }) {
            deleting = null
            task.run {
                media.deleteImage(owner, item.id, image)
                onSaved()
                images = media.images(owner, item.id)
            }
        }
    }
    choosing?.let { image ->
        val chosenType = type
        ChangeConfirmation("使用图片", "将此图片保存为「${item.name}」的${imageTypes[chosenType]}？", "使用", { choosing = null }) {
            choosing = null
            task.run {
                media.applyImage(owner, item.id, chosenType, image)
                onSaved()
                images = media.images(owner, item.id)
            }
        }
    }
}

@Composable
internal fun SubtitleDetailSheet(
    media: ItemManagement,
    owner: Session,
    item: EmbyItem,
    initialSource: MediaSource?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val task = rememberDetailTask()
    val sources = item.mediaSources.filter { !it.id.isNullOrBlank() }
    var source by remember { mutableStateOf(initialSource?.takeIf { it in sources } ?: sources.firstOrNull()) }
    var streams by remember { mutableStateOf<List<MediaStream>?>(null) }
    var results by remember { mutableStateOf<List<RemoteSubtitle>?>(null) }
    var deleting by remember { mutableStateOf<MediaStream?>(null) }
    val languages = linkedMapOf("zho" to "中文", "eng" to "英语", "jpn" to "日语", "kor" to "韩语")
    var language by remember { mutableStateOf("zho") }
    fun load(selected: MediaSource) = task.run { streams = media.subtitles(owner, item.id, requireNotNull(selected.id)) }
    LaunchedEffect(Unit) { source?.let(::load) }
    DetailSheet(onDismiss, "编辑字幕", busy = task.busy) {
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleSmall)
            TaskFeedback(task)
            val selected = source
            val selectedId = selected?.id
            if (selected == null || selectedId == null) Text("没有可管理字幕的播放版本") else {
                if (!task.busy) HillsChoiceRow("版本", selected.versionLabel(sources.indexOf(selected)), sources.mapIndexed { i, it -> it.versionLabel(i) }) { index ->
                    source = sources[index]
                    streams = null
                    results = null
                    load(sources[index])
                }
                if (streams?.isEmpty() == true) Text("此版本暂无字幕")
                for (stream in streams.orEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stream.displayTitle ?: stream.title ?: stream.language ?: "字幕 ${stream.index}")
                            Text(if (stream.isExternal) "外挂字幕" else "内嵌字幕", style = MaterialTheme.typography.bodySmall)
                        }
                        if (stream.isExternal) TextButton(onClick = { deleting = stream }, enabled = !task.busy) { Text("删除") }
                    }
                }
                if (!task.busy) HillsChoiceRow("搜索语言", languages.getValue(language), languages.values.toList()) { index ->
                    language = languages.keys.elementAt(index)
                    results = null
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !task.busy, onClick = {
                        task.run { results = media.findSubtitles(owner, item.id, selectedId, language) }
                    }) { Text("搜索字幕") }
                    if (streams == null && !task.busy) TextButton(onClick = { load(selected) }) { Text("重试") }
                }
                results?.let { matches ->
                    if (matches.isEmpty()) Text("服务器字幕源未返回结果")
                    for (match in matches) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(match.name.ifBlank { "字幕" })
                                Text(listOfNotNull(match.provider, match.format).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(enabled = !task.busy, onClick = {
                                task.run {
                                    media.applySubtitle(owner, item.id, selectedId, match)
                                    onSaved()
                                    streams = media.subtitles(owner, item.id, selectedId)
                                }
                            }) { Text("下载") }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { stream ->
        val sourceId = source?.id ?: return@let
        ChangeConfirmation("删除外挂字幕", "从当前播放版本移除这条外挂字幕？", "删除", { deleting = null }) {
            deleting = null
            task.run {
                media.deleteSubtitle(owner, item.id, sourceId, stream)
                onSaved()
                streams = media.subtitles(owner, item.id, sourceId)
            }
        }
    }
}

@Composable
private fun ChangeConfirmation(title: String, message: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(message) },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
        confirmButton = { TextButton(onClick = confirm) { Text(action) } })
}
