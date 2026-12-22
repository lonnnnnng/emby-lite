package com.yellowgm.emby.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.data.DlnaCast
import com.yellowgm.emby.data.DlnaDevice
import com.yellowgm.emby.data.DlnaSeekConfirmation
import com.yellowgm.emby.data.DlnaSeekOutcome
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.Session
import com.yellowgm.emby.data.dlnaPositionMatches
import com.yellowgm.emby.ui.common.formatClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class DetailCastSession(val owner: Session, val itemId: String, val device: DlnaDevice)

@Composable
internal fun CastDetailSheet(
    repository: EmbyRepository,
    owner: Session,
    item: EmbyItem,
    source: MediaSource?,
    cast: DetailCastSession?,
    onCastChanged: (DetailCastSession?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val task = rememberDetailTask()
    val server = owner.serverUrl.toHttpUrlOrNull()
    val loopback = server?.host?.let {
        it == "localhost" || it.endsWith(".localhost") || it == "::1" || it == "0.0.0.0" || it.startsWith("127.")
    } != false
    val duration = ((source?.runTimeTicks ?: item.runTimeTicks ?: 0L) / 10_000_000).coerceAtLeast(0)
    val resume = ((item.userData?.playbackPositionTicks ?: 0L) / 10_000_000).coerceAtLeast(0)
        .takeIf { duration <= 0 || it <= duration * .95 } ?: 0L
    var devices by remember { mutableStateOf<List<DlnaDevice>?>(null) }
    val receiving = cast?.takeIf { it.owner == owner && it.itemId == item.id }?.device
    var position by remember { mutableStateOf<Long?>(null) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    fun scan() = task.run { devices = DlnaCast.find(context) }
    fun applySeekConfirmation(target: Long, confirmation: DlnaSeekConfirmation) {
        position = confirmation.positionSeconds
        when (confirmation.outcome) {
            DlnaSeekOutcome.CONFIRMED -> {
                pendingSeek = null
                notice = null
            }
            DlnaSeekOutcome.DEFERRED -> {
                pendingSeek = target
                notice = "接收端将在继续播放时应用跳转"
            }
            DlnaSeekOutcome.UNCONFIRMED -> {
                pendingSeek = target
                notice = "接收端暂未确认跳转，继续播放时会重试"
            }
        }
    }
    LaunchedEffect(Unit) { if (receiving == null) scan() }
    LaunchedEffect(receiving) {
        val device = receiving ?: return@LaunchedEffect
        while (true) {
            if (!task.busy && dragging == null) {
                val actual = try {
                    DlnaCast.position(device)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                position = actual
                val target = pendingSeek
                if (target != null && dlnaPositionMatches(actual, target)) {
                    pendingSeek = null
                    notice = null
                }
            }
            delay(2_500)
        }
    }
    DetailSheet(onDismiss, "投屏", busy = task.busy) {
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleSmall)
            TaskFeedback(task)
            notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            val device = receiving
            if (device == null) {
                if (loopback) Text("当前 Emby 地址仅本机可访问。请切换到电视也能访问的服务器线路。")
                if (source == null) Text("暂无可投送的播放版本")
                if (task.busy && devices == null) Text("正在搜索局域网播放设备…")
                if (devices?.isEmpty() == true) Text("未找到 DLNA 设备。请确认手机和接收端在同一局域网。")
                for (receiver in devices.orEmpty()) TextButton(
                    enabled = !task.busy && !loopback && source != null,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (source != null) task.run {
                            val url = repository.handoffStream(owner, item, source)
                            val mime = when (source.container?.lowercase()) {
                                "mp4", "m4v", "mov" -> "video/mp4"
                                "mkv", "matroska" -> "video/x-matroska"
                                "ts", "mpegts" -> "video/mp2t"
                                else -> "video/mpeg"
                            }
                            DlnaCast.start(receiver, url, item.name, mime)
                            onCastChanged(DetailCastSession(owner, item.id, receiver))
                            if (resume > 0) try {
                                DlnaCast.seekForResume(receiver, resume)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                notice = "接收端未能跳转到续播位置"
                            }
                        }
                    },
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(receiver.name, style = MaterialTheme.typography.bodyMedium)
                        Text(receiver.controlUrl.host, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                TextButton(onClick = ::scan, enabled = !task.busy) { Text("重新搜索") }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("接收设备 · ${device.name}", style = MaterialTheme.typography.bodyMedium)
                    Text(device.controlUrl.host, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (duration > 0 && (position != null || dragging != null)) {
                    Slider(
                        value = dragging ?: position?.toFloat()?.coerceIn(0f, duration.toFloat()) ?: 0f,
                        onValueChange = { dragging = it },
                        valueRange = 0f..duration.toFloat(),
                        enabled = !task.busy,
                        onValueChangeFinished = {
                            val seek = dragging?.toLong()
                            dragging = null
                            if (seek != null) task.run {
                                applySeekConfirmation(seek, DlnaCast.seekAndConfirm(device, seek))
                            }
                        },
                    )
                    Text("${formatClock((position ?: 0L) * 1000)} / ${formatClock(duration * 1000)}")
                }
                Text("关闭控制面板后，接收端继续播放。", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !task.busy, onClick = {
                        task.run {
                            DlnaCast.play(device)
                            val target = pendingSeek
                            if (target != null) {
                                delay(500)
                                val actual = DlnaCast.position(device)
                                if (dlnaPositionMatches(actual, target)) {
                                    position = actual
                                    pendingSeek = null
                                    notice = null
                                } else {
                                    applySeekConfirmation(target, DlnaCast.seekAndConfirm(device, target))
                                }
                            }
                        }
                    }) { Text("播放") }
                    TextButton(enabled = !task.busy, onClick = { task.run { DlnaCast.pause(device) } }) { Text("暂停") }
                    TextButton(enabled = !task.busy, onClick = {
                        task.run {
                            DlnaCast.stop(device)
                            onCastChanged(null)
                            position = null
                            pendingSeek = null
                            notice = null
                        }
                    }) { Text("停止投屏") }
                }
            }
        }
    }
}
