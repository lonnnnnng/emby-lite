@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** long：视频表面和无视频时的占位独立组合，播放器状态层只负责把当前 PlayerView 引用交给截图与字幕设置。 */
@Composable
internal fun BoxScope.PlayerVideoSurface(
    player: ExoPlayer,
    resizeMode: Int,
    audioOnly: Boolean,
    inPip: Boolean,
    isPortrait: Boolean,
    cutoutTop: androidx.compose.ui.unit.Dp,
    statusBarTop: androidx.compose.ui.unit.Dp,
    onPlayerView: (PlayerView) -> Unit,
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                this.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                keepScreenOn = true
                this.player = player
                onPlayerView(this)
            }
        },
        onRelease = { it.player = null },
        update = { view ->
            onPlayerView(view)
            view.player = player
            view.resizeMode = resizeMode
        },
    )

    if (audioOnly && !inPip) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            AudioTrackGlyph(Modifier.size(44.dp), PlayerHudColors.secondary)
            Text("仅音频播放", color = PlayerHudColors.secondary, modifier = Modifier.padding(top = 8.dp))
        }
    }

    if (isPortrait && !inPip) {
        // long：竖屏填充后视频可能延伸到系统时间下方，顶部渐变保留系统图标的对比度。
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(maxOf(cutoutTop, statusBarTop) + 12.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent))),
        )
    }
}
