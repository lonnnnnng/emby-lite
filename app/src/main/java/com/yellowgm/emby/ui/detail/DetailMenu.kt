package com.yellowgm.emby.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.data.EmbyException
import com.yellowgm.emby.R
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.Session
import com.yellowgm.emby.ui.common.MediaCover
import com.yellowgm.emby.ui.common.LoadingIndicator
import com.yellowgm.emby.ui.player.ExternalPlayer
import kotlinx.coroutines.CancellationException

internal data class DetailMenuTarget(
    val owner: Session,
    val page: EmbyItem,
    val playable: EmbyItem?,
    val managed: EmbyItem?,
    val source: MediaSource?,
    val canHideResume: Boolean,
)

private enum class MenuPanel { ACTIONS, CAST, EXTERNAL, CROSS_SERVER, METADATA, IMAGES, SUBTITLES, REFRESH, DELETE }

@Composable
internal fun DetailMenuFlow(
    repository: EmbyRepository,
    selection: DetailMenuTarget,
    onDismiss: () -> Unit,
    onRestart: (EmbyItem, MediaSource?) -> Unit,
    onDownload: ((EmbyItem, MediaSource?) -> Unit)?,
    onOpenCrossServer: (suspend (String, EmbyItem) -> Boolean)?,
    onHideFromResume: (String) -> Unit,
    onNotice: (String) -> Unit,
    onEdited: (EmbyItem) -> Unit,
    onDeleted: (EmbyItem) -> Unit,
    cast: DetailCastSession?,
    onCastChanged: (DetailCastSession?) -> Unit,
    onPlayLocally: (EmbyItem, MediaSource?) -> Unit,
) {
    val owner = selection.owner
    val target = selection.playable
    val managed = selection.managed
    val source = selection.source
    val media = repository.itemManagement
    val task = rememberDetailTask()
    var panel by remember { mutableStateOf(MenuPanel.ACTIONS) }
    var admin by remember { mutableStateOf(false) }
    var canDelete by remember { mutableStateOf(managed?.canDelete == true) }
    var permissionError by remember { mutableStateOf<String?>(null) }
    var permissionAttempt by remember { mutableStateOf(0) }
    var permissionLoading by remember { mutableStateOf(managed != null) }
    LaunchedEffect(owner, managed?.id, permissionAttempt) {
        if (managed == null) return@LaunchedEffect
        permissionLoading = true
        permissionError = null
        try {
            admin = media.isAdministrator(owner)
            if (managed.canDelete == null) canDelete = repository.item(managed.id, owner).canDelete == true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            permissionError = failure.detailOperationMessage()
        } finally {
            permissionLoading = false
        }
    }

    fun updated(item: EmbyItem, message: String) {
        onEdited(item)
        onNotice(message)
    }

    when (panel) {
        MenuPanel.ACTIONS -> DetailSheet(onDismiss) {
            val artwork = target ?: managed ?: selection.page
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MediaCover(artwork, repository.previewImageUrl(artwork, maxHeight = 180), Modifier.size(96.dp, 58.dp))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(selection.page.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (artwork.id != selection.page.id || artwork.episodeLabel != null) Text(
                        listOfNotNull(artwork.episodeLabel, artwork.name).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            if (target != null) {
                MenuRow("从头播放", rememberVectorPainter(Icons.Outlined.PlayArrow)) { onDismiss(); onRestart(target, source) }
                if (target.type != "Audio") {
                    MenuRow("投屏", painterResource(R.drawable.ic_detail_cast)) { panel = MenuPanel.CAST }
                    MenuRow("外部播放器播放", painterResource(R.drawable.ic_detail_external)) { panel = MenuPanel.EXTERNAL }
                }
                if (target.type in listOf("Movie", "Episode")) {
                    if (onOpenCrossServer != null) MenuRow("搜索其他播放源", rememberVectorPainter(Icons.Outlined.Search)) { panel = MenuPanel.CROSS_SERVER }
                    if (onDownload != null) MenuRow("下载", painterResource(R.drawable.ic_offline_download)) { onDismiss(); onDownload(target, source) }
                }
            }
            if (admin || canDelete || permissionLoading || permissionError != null) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            if (admin && managed != null) {
                MenuRow("编辑元数据", rememberVectorPainter(Icons.Outlined.Edit)) { panel = MenuPanel.METADATA }
                MenuRow("编辑图片", painterResource(R.drawable.ic_detail_image)) { panel = MenuPanel.IMAGES }
                if (target?.type in listOf("Movie", "Episode", "Video", "MusicVideo")) {
                    MenuRow("编辑字幕", painterResource(R.drawable.ic_detail_subtitles)) { panel = MenuPanel.SUBTITLES }
                }
                MenuRow("刷新元数据", rememberVectorPainter(Icons.Outlined.Refresh)) { panel = MenuPanel.REFRESH }
            }
            if (canDelete && managed != null) MenuRow("删除", rememberVectorPainter(Icons.Outlined.Delete), destructive = true) { panel = MenuPanel.DELETE }
            if (permissionLoading) LoadingIndicator(Modifier.fillMaxWidth().padding(8.dp))
            permissionError?.let { message ->
                TextButton(onClick = { permissionAttempt++ }, modifier = Modifier.padding(horizontal = 10.dp)) {
                    Text("$message · 重试权限检查")
                }
            }
            if (selection.canHideResume && target != null) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                MenuRow("从继续观看移除", painterResource(R.drawable.ic_detail_remove)) { onDismiss(); onHideFromResume(target.id) }
            }
        }
        MenuPanel.CROSS_SERVER -> if (target != null && onOpenCrossServer != null) {
            CrossServerMoviesDialog(repository, target, onOpenCrossServer, onDismiss)
        }
        MenuPanel.CAST -> if (target != null) CastDetailSheet(
            repository = repository,
            owner = owner,
            item = target,
            source = source,
            cast = cast,
            onCastChanged = onCastChanged,
            onPlayLocally = onPlayLocally,
            onDismiss = onDismiss,
        )
        MenuPanel.EXTERNAL -> if (target != null) ExternalDetailSheet(repository, owner, target, source, onDismiss)
        MenuPanel.METADATA -> if (managed != null) MetadataDetailSheet(media, owner, managed, onDismiss) {
            updated(managed, "元数据已保存")
        }
        MenuPanel.IMAGES -> if (managed != null) ImageDetailSheet(media, owner, managed, onDismiss) {
            updated(managed, "图片已更新")
        }
        MenuPanel.SUBTITLES -> if (target != null) SubtitleDetailSheet(media, owner, target, source, onDismiss) {
            updated(target, "字幕已更新")
        }
        MenuPanel.REFRESH -> if (managed != null) RefreshDetailDialog(media, owner, managed, onDismiss) {
            onNotice("服务器已接收刷新请求")
        }
        MenuPanel.DELETE -> if (managed != null) AlertDialog(
            onDismissRequest = { if (!task.busy) onDismiss() },
            title = { Text("删除媒体") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("删除「${managed.name}」会从服务器文件系统和媒体库移除该条目${if (managed.isFolder) "及其内容" else ""}。")
                    TaskFeedback(task)
                }
            },
            confirmButton = {
                TextButton(enabled = !task.busy, onClick = {
                    task.run {
                        media.delete(owner, managed.id)
                        onDismiss()
                        onDeleted(managed)
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = onDismiss, enabled = !task.busy) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailSheet(
    onDismiss: () -> Unit,
    title: String? = null,
    busy: Boolean = false,
    titleAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val canDismiss = androidx.compose.runtime.rememberUpdatedState(!busy)
    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || canDismiss.value }),
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 16.dp)
                .size(28.dp, 3.dp).background(MaterialTheme.colorScheme.onSurfaceVariant, CircleShape))
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 14.dp)) {
                title?.let {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            it,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        titleAction?.invoke()
                    }
                }
                content()
            }
        }
    }
}

@Composable
private fun MenuRow(label: String, icon: Painter, destructive: Boolean = false, onClick: () -> Unit) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(21.dp), tint = tint)
        Text(label, color = tint, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ExternalDetailSheet(
    repository: EmbyRepository,
    owner: Session,
    item: EmbyItem,
    source: MediaSource?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val players = remember(context) { ExternalPlayer.candidates(context, networkOnly = true) }
    val task = rememberDetailTask()
    DetailSheet(onDismiss, "外部播放器播放") {
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.name, style = MaterialTheme.typography.bodyMedium)
            when {
                source == null -> Text("暂无可用版本，请返回重试")
                players.isEmpty() -> Text("未找到可打开网络视频的播放器")
                else -> {
                    Text(
                        "播放地址包含 Emby 访问令牌，会交给所选播放器。请仅对可信应用继续。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    for (player in players) TextButton(onClick = {
                        task.run {
                            val url = repository.handoffStream(owner, item, source)
                            val opened = ExternalPlayer.launch(context, url, item.name,
                                (item.userData?.playbackPositionTicks ?: 0L) / 10_000,
                                packageName = player.packageName, activityName = player.activityName, allowFallback = false)
                            check(opened) { "这个播放器无法打开此版本" }
                            onDismiss()
                        }
                    }, enabled = !task.busy, modifier = Modifier.fillMaxWidth()) { Text(player.label) }
                }
            }
            TaskFeedback(task)
        }
    }
}

internal fun Throwable.detailOperationMessage(): String = when (this) {
    is EmbyException -> when (code) {
        401, 403 -> "当前账号无权执行此操作，或登录已失效"
        404 -> "服务器未找到条目或未提供此操作"
        else -> "服务器请求失败（HTTP $code）"
    }
    is java.io.IOException -> "连接失败，请检查网络和服务器"
    is IllegalStateException, is IllegalArgumentException -> message ?: "无法执行此操作"
    else -> "操作失败，请重试"
}
