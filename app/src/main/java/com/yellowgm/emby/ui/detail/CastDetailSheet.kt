package com.yellowgm.emby.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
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
import com.yellowgm.emby.data.dlnaSpeedLabel
import com.yellowgm.emby.data.isDlnaPlayingState
import com.yellowgm.emby.data.shouldRetainDlnaPositionAfterReconnect
import com.yellowgm.emby.ui.common.formatClock
import com.yellowgm.emby.ui.theme.AppTextStyles
import com.yellowgm.emby.ui.player.PauseGlyph
import com.yellowgm.emby.ui.player.PlayGlyph
import com.yellowgm.emby.ui.player.PlayerHudButton
import com.yellowgm.emby.ui.player.PlayerHudColors
import com.yellowgm.emby.ui.player.StepSeekGlyph
import com.yellowgm.emby.ui.player.drawSeekTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class DetailCastSession(
    val owner: Session,
    val itemId: String,
    val device: DlnaDevice,
    val playSpeed: String = "1",
)

private const val RECEIVER_DISCONNECTED = "接收设备连接中断，可重新搜索设备"
private const val RECEIVER_SESSION_RESET = "接收端播放会话已重置，可重新搜索设备"
private const val CAST_SEEK_STEP_SECONDS = 10L

/**
 * 将 Emby 片源容器映射为 DLNA 接收端需要的 MIME。
 *
 * long：未知容器不能继续用 video/mpeg 冒充，否则部分电视会接受 URI 却在首帧处静默失败，
 * 面板应该尽早给出回本机播放入口。
 */
internal fun dlnaMimeType(container: String?): String? = when (container?.trim()?.lowercase()) {
    "mp4", "m4v", "mov" -> "video/mp4"
    "mkv", "matroska" -> "video/x-matroska"
    "ts", "m2ts", "mpegts" -> "video/mp2t"
    "webm" -> "video/webm"
    "avi" -> "video/x-msvideo"
    "mpeg", "mpg" -> "video/mpeg"
    else -> null
}

internal fun shouldOfferLocalCastRecovery(castFailed: Boolean, sourceAvailable: Boolean): Boolean =
    castFailed && sourceAvailable

@Composable
internal fun CastDetailSheet(
    repository: EmbyRepository,
    owner: Session,
    item: EmbyItem,
    source: MediaSource?,
    cast: DetailCastSession?,
    onCastChanged: (DetailCastSession?) -> Unit,
    onPlayLocally: (EmbyItem, MediaSource?) -> Unit,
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
    var lastKnownPosition by remember(item.id) { mutableStateOf<Long?>(null) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    var playing by remember(receiving?.controlUrl) { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var endCastConfirmation by remember { mutableStateOf(false) }
    var controlEpoch by remember { mutableStateOf(0L) }
    var castFailure by remember(item.id) { mutableStateOf(false) }
    val playSpeed = cast?.takeIf { it.owner == owner && it.itemId == item.id }?.playSpeed ?: "1"
    var connectionWasLost by remember(item.id) { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    fun scan() = task.run {
        controlEpoch += 1
        devices = DlnaCast.find(context)
    }
    fun applySeekConfirmation(target: Long, confirmation: DlnaSeekConfirmation) {
        position = confirmation.positionSeconds
        confirmation.positionSeconds?.let { lastKnownPosition = it }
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
                val epoch = controlEpoch
                val state = try {
                    DlnaCast.transportState(device)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                if (epoch == controlEpoch && !task.busy && dragging == null && state != null) {
                    playing = isDlnaPlayingState(state)
                }
                val actual = try {
                    DlnaCast.position(device)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (epoch == controlEpoch && !task.busy && dragging == null) {
                        connectionWasLost = true
                        if (pendingSeek == null) notice = RECEIVER_DISCONNECTED
                    }
                    null
                }
                // long：状态和位置是两次独立 SOAP 请求，控制指令可能在中间完成。迟到轮询不能覆盖新状态。
                if (epoch != controlEpoch || task.busy || dragging != null) {
                    delay(2_500)
                    continue
                }
                if (actual != null) {
                    val previous = lastKnownPosition
                    if (shouldRetainDlnaPositionAfterReconnect(connectionWasLost, previous, actual)) {
                        // long：重启后的空 AVTransport 会话常回报 1 秒，不能覆盖断线前已确认的进度。
                        position = previous
                        notice = RECEIVER_SESSION_RESET
                    } else {
                        position = actual
                        lastKnownPosition = actual
                        connectionWasLost = false
                        if (notice == RECEIVER_DISCONNECTED || notice == RECEIVER_SESSION_RESET) notice = null
                    }
                }
                val target = pendingSeek
                if (target != null && dlnaPositionMatches(actual, target)) {
                    pendingSeek = null
                    notice = null
                }
            }
            delay(2_500)
        }
    }
    DetailSheet(
        onDismiss,
        "投屏",
        busy = task.busy,
        titleAction = if (receiving != null) {
            {
                Button(
                    enabled = !task.busy,
                    onClick = { endCastConfirmation = true },
                    modifier = Modifier.height(38.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(Icons.Outlined.StopCircle, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("结束", style = MaterialTheme.typography.labelMedium)
                }
            }
        } else null,
    ) {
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
                            controlEpoch += 1
                            val mime = dlnaMimeType(source.container)
                            if (mime == null) {
                                castFailure = true
                                notice = "接收端不支持 ${source.container?.uppercase() ?: "未知"} 片源格式"
                                return@run
                            }
                            try {
                                val url = repository.handoffStream(owner, item, source)
                                DlnaCast.start(receiver, url, item.name, mime)
                                castFailure = false
                                onCastChanged(DetailCastSession(owner, item.id, receiver))
                                // long：设备短暂断网后可能丢失解码会话，优先用断线前回读的位置恢复同一集。
                                val resumeFrom = lastKnownPosition ?: resume
                                if (resumeFrom > 0) {
                                    position = resumeFrom
                                    lastKnownPosition = resumeFrom
                                    try {
                                        DlnaCast.seekForResume(receiver, resumeFrom)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        connectionWasLost = true
                                        castFailure = true
                                        notice = "接收端未能跳转到续播位置"
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // long：接收端拒绝格式或网络中断时保留当前详情页，给用户直接回本机播放的恢复路径。
                                castFailure = true
                                notice = "投屏失败，可回本机播放或重新搜索设备"
                            }
                        }
                    },
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(receiver.name, style = AppTextStyles.serverName)
                        Text(receiver.controlUrl.host, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (shouldOfferLocalCastRecovery(castFailure, source != null)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(onClick = {
                            castFailure = false
                            notice = null
                            scan()
                        }, enabled = !task.busy) { Text("重新搜索设备") }
                        TextButton(onClick = {
                            onPlayLocally(item, source)
                            onDismiss()
                        }, enabled = !task.busy) { Text("回本机播放") }
                    }
                }
                TextButton(onClick = ::scan, enabled = !task.busy) { Text("重新搜索") }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("接收设备 · ${device.name}", style = AppTextStyles.serverName)
                    Text(device.controlUrl.host, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (duration > 0 && (position != null || dragging != null)) {
                    val seekPosition = dragging ?: position?.toFloat()?.coerceIn(0f, duration.toFloat()) ?: 0f
                    CastSeekTrack(
                        progress = (seekPosition / duration.toFloat()).coerceIn(0f, 1f),
                        enabled = !task.busy,
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        onPreview = { fraction -> dragging = fraction?.times(duration.toFloat()) },
                        onSeek = { fraction ->
                            val seek = (fraction * duration.toFloat()).toLong().coerceIn(0L, duration)
                            task.run {
                                controlEpoch += 1
                                applySeekConfirmation(seek, DlnaCast.seekAndConfirm(device, seek))
                            }
                            true
                        },
                    )
                    Text("${formatClock((position ?: 0L) * 1000)} / ${formatClock(duration * 1000)}")
                }
                Text("关闭控制面板后，接收端继续播放。", style = MaterialTheme.typography.bodySmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayerHudButton(
                        description = "快退 ${CAST_SEEK_STEP_SECONDS} 秒",
                        enabled = !task.busy && (position ?: 0L) > 0L,
                        width = 52.dp,
                        height = 52.dp,
                        surface = PlayerHudColors.buttonSurface,
                        onClick = {
                            val target = ((position ?: 0L) - CAST_SEEK_STEP_SECONDS).coerceAtLeast(0L)
                            task.run {
                                controlEpoch += 1
                                applySeekConfirmation(target, DlnaCast.seekAndConfirm(device, target))
                            }
                        },
                    ) { tint -> StepSeekGlyph(Modifier.size(25.dp), tint, backward = true, seconds = CAST_SEEK_STEP_SECONDS.toInt()) }
                    PlayerHudButton(
                        description = if (playing) "暂停" else "播放",
                        enabled = !task.busy,
                        width = 52.dp,
                        height = 52.dp,
                        surface = PlayerHudColors.buttonSurface,
                        onClick = {
                            task.run {
                                controlEpoch += 1
                                if (playing) {
                                    DlnaCast.pause(device)
                                    playing = false
                                } else {
                                    DlnaCast.play(device, playSpeed)
                                    playing = true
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
                            }
                        },
                    ) { tint -> if (playing) PauseGlyph(Modifier.size(24.dp), tint) else PlayGlyph(Modifier.size(24.dp), tint) }
                    PlayerHudButton(
                        description = "快进 ${CAST_SEEK_STEP_SECONDS} 秒",
                        enabled = !task.busy && duration > 0 && (position ?: 0L) < duration,
                        width = 52.dp,
                        height = 52.dp,
                        surface = PlayerHudColors.buttonSurface,
                        onClick = {
                            val target = ((position ?: 0L) + CAST_SEEK_STEP_SECONDS).coerceAtMost(duration)
                            task.run {
                                controlEpoch += 1
                                applySeekConfirmation(target, DlnaCast.seekAndConfirm(device, target))
                            }
                        },
                    ) { tint -> StepSeekGlyph(Modifier.size(25.dp), tint, backward = false, seconds = CAST_SEEK_STEP_SECONDS.toInt()) }
                }
                if (device.playSpeeds.distinct().size > 1) {
                    Box(contentAlignment = Alignment.Center) {
                        PlayerHudButton(
                            description = "播放速度 ${dlnaSpeedLabel(playSpeed) ?: "1.0x"}",
                            enabled = !task.busy,
                            surface = PlayerHudColors.buttonSurface,
                            onClick = { speedMenuOpen = true },
                        ) { tint ->
                            Text(
                                dlnaSpeedLabel(playSpeed) ?: "1.0x",
                                color = tint,
                                style = AppTextStyles.playerTime,
                            )
                        }
                        DropdownMenu(
                            expanded = speedMenuOpen,
                            onDismissRequest = { speedMenuOpen = false },
                            containerColor = PlayerHudColors.panel,
                        ) {
                            device.playSpeeds.forEach { option ->
                                val label = dlnaSpeedLabel(option) ?: return@forEach
                                DropdownMenuItem(
                                    text = { Text(label, color = PlayerHudColors.primary) },
                                    onClick = {
                                        speedMenuOpen = false
                                        if (option == playSpeed) return@DropdownMenuItem
                                        task.run {
                                            controlEpoch += 1
                                            val wasPlaying = playing
                                            try {
                                                DlnaCast.play(device, option)
                                                if (!wasPlaying) {
                                                    delay(250)
                                                    DlnaCast.pause(device)
                                                }
                                                onCastChanged(cast.copy(playSpeed = option))
                                                notice = "已请求接收端切换到 $label"
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                notice = "接收端无法应用 $label 倍速播放"
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                if (notice == RECEIVER_DISCONNECTED || notice == RECEIVER_SESSION_RESET ||
                    notice == "接收端未能跳转到续播位置" || task.error != null
                ) {
                    TextButton(enabled = !task.busy, onClick = {
                        // long：无线重连后旧 DLNA 控制地址可能失效，重新发现可恢复接收端的投放会话。
                        onCastChanged(null)
                        position = null
                        pendingSeek = null
                        notice = null
                        devices = null
                        scan()
                    }) { Text("重新搜索设备") }
                }
                if (shouldOfferLocalCastRecovery(castFailure, source != null)) {
                    TextButton(enabled = !task.busy, onClick = {
                        task.run {
                            // long：续播跳转失败后接收端可能仍在从片头播放，切回本机前尽量停止它，避免两端同时消耗流量。
                            try {
                                DlnaCast.stop(device)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // 接收端已断线时停止请求可能失败，本机恢复仍应继续。
                            }
                            onCastChanged(null)
                            onPlayLocally(item, source)
                            onDismiss()
                        }
                    }) { Text("回本机播放") }
                }
            }
        }
        if (endCastConfirmation && receiving != null) {
            AlertDialog(
                onDismissRequest = { endCastConfirmation = false },
                title = { Text("结束投屏？") },
                text = { Text("将停止接收设备上的当前播放。") },
                confirmButton = {
                    TextButton(
                        enabled = !task.busy,
                        onClick = {
                            endCastConfirmation = false
                            task.run {
                                controlEpoch += 1
                                // long：结束投屏会停止电视端播放，先二次确认再释放当前投放会话。
                                DlnaCast.stop(receiving)
                                onCastChanged(null)
                                position = null
                                pendingSeek = null
                                notice = null
                            }
                        },
                    ) { Text("结束投屏", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(enabled = !task.busy, onClick = { endCastConfirmation = false }) {
                        Text("继续投屏")
                    }
                },
            )
        }
    }
}

@Composable
private fun CastSeekTrack(
    progress: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onPreview: (Float?) -> Unit,
    onSeek: (Float) -> Boolean,
) {
    val currentOnPreview by rememberUpdatedState(onPreview)
    val currentOnSeek by rememberUpdatedState(onSeek)
    Box(
        modifier = modifier
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val width = size.width.coerceAtLeast(1).toFloat()
                    currentOnPreview((down.position.x / width).coerceIn(0f, 1f))
                    down.consume()
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            val fraction = (change.position.x / width).coerceIn(0f, 1f)
                            if (!change.pressed) {
                                // long：手指抬起时才向接收端发定位，拖动过程仅更新本地预览。
                                change.consume()
                                currentOnSeek(fraction)
                                break
                            }
                            if (change.isConsumed) break
                            change.consume()
                            currentOnPreview(fraction)
                        }
                    } finally {
                        currentOnPreview(null)
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                contentDescription = "投屏播放进度"
                progressBarRangeInfo = ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f)
                if (enabled) setProgress { currentOnSeek(it.coerceIn(0f, 1f)) }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawSeekTrack(
                progress = progress,
                buffered = 0f,
                trackColor = Color.White.copy(alpha = 0.24f),
                bufferedColor = Color.White.copy(alpha = 0.38f),
                progressColor = Color.White,
                thumbColor = Color.White,
                trackHeight = 3.dp.toPx(),
                thumbRadius = 6.dp.toPx(),
            )
        }
    }
}
