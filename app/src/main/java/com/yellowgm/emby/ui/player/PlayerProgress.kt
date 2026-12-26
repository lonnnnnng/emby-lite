@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.ui.common.formatClock
import com.yellowgm.emby.ui.theme.AppTextStyles

@Composable
internal fun PlayerProgressHud(
    playbackTitle: String,
    transcodeLabel: String?,
    playbackInfoEnabled: Boolean,
    positionMs: Long,
    seekPreview: Long?,
    durationMs: Long,
    bufferedPositionMs: Long,
    gestureSafety: PlayerGestureSafety,
    onTitleClick: () -> Unit,
    onPreview: (Float?) -> Unit,
    onSeek: (Float) -> Boolean,
) {
    // long：系统字体放大时，左右计时列按比例增宽，避免长视频时间被压缩进度轨道或截掉。
    val timeColumnWidth = 48.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.8f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Text(
            text = playbackTitle,
            color = PlayerHudColors.primary,
            style = AppTextStyles.playerTitle,
            modifier = Modifier
                .weight(1f)
                .then(gestureSafety.control())
                .clickable(enabled = playbackInfoEnabled, onClick = onTitleClick),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (transcodeLabel != null) {
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Text(
                text = transcodeLabel,
                color = PlayerHudColors.secondary,
                style = AppTextStyles.badge,
                maxLines = 1,
            )
        }
    }
    // long：标题的无障碍点击区域会扩展到最小触控尺寸，额外留出间距避免与进度拖动区相交。
    Spacer(Modifier.height(24.dp))
    // long：片名放在进度条上方，进度与两侧操作组共享同一底栏对齐线。
    Row(
        modifier = Modifier.fillMaxWidth().then(gestureSafety.control()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val seekPositionMs = seekPreview ?: positionMs
        val playbackProgress = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else 0f
        val seekProgress = if (durationMs > 0L) {
            (seekPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else 0f
        val bufferedProgress = if (durationMs > 0L) {
            maxOf(
                playbackProgress,
                (bufferedPositionMs.coerceIn(0L, durationMs).toFloat() / durationMs.toFloat())
                    .coerceIn(0f, 1f),
            )
        } else seekProgress
        androidx.compose.material3.Text(
            text = formatClock(seekPreview ?: positionMs),
            color = PlayerHudColors.primary,
            style = AppTextStyles.playerTime,
            modifier = Modifier.width(timeColumnWidth),
        )
        SeekTrack(
            progress = seekProgress,
            buffered = bufferedProgress,
            enabled = durationMs > 0L,
            modifier = Modifier.weight(1f).height(44.dp).padding(horizontal = 4.dp),
            onPreview = onPreview,
            onSeek = onSeek,
        )
        androidx.compose.material3.Text(
            text = formatClock(durationMs),
            color = PlayerHudColors.secondary,
            style = AppTextStyles.playerTime,
            modifier = Modifier.width(timeColumnWidth),
            textAlign = TextAlign.End,
        )
    }
}

/** long：细轨道保留 44dp 触控区域，方便横屏拖动且不挤占画面。 */
@Composable
internal fun SeekTrack(
    progress: Float,
    buffered: Float,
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
                // long：拖动时只更新目标预览，释放时才请求定位，避免反复清空解码缓冲。
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val trackWidth = size.width.coerceAtLeast(1).toFloat()
                    currentOnPreview((down.position.x / trackWidth).coerceIn(0f, 1f))
                    down.consume()
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            val fraction = (change.position.x / trackWidth).coerceIn(0f, 1f)
                            if (!change.pressed) {
                                // long：抬手事件先结算定位，避免其他手势消费抬手后丢失最后一次 seek。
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
                contentDescription = "播放进度"
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                if (enabled) setProgress { onSeek(it.coerceIn(0f, 1f)) }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawSeekTrack(
                progress = progress,
                buffered = buffered,
                trackColor = Color.White.copy(alpha = 0.24f),
                bufferedColor = Color.White.copy(alpha = 0.38f),
                progressColor = Color.White,
                thumbColor = Color.White,
                trackHeight = 3.dp.toPx(),
                thumbRadius = 7.dp.toPx(),
            )
        }
    }
}
