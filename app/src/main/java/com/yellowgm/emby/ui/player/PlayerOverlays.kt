package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

@Composable
internal fun PlayerSideControls(
    locked: Boolean,
    screenshotEnabled: Boolean,
    modifier: Modifier = Modifier,
    onScreenshot: () -> Unit,
    onToggleLock: () -> Unit,
) {
    Box(
        // long：为两种锁定状态保留相同的布局高度，胶囊收起后解锁按钮仍停在原处。
        modifier = modifier.height(PlayerHudButtonHeight * 2),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .clip(CircleShape)
                .background(PlayerHudColors.buttonSurface),
        ) {
            if (!locked) {
                PlayerHudButton(
                    description = "截取播放器画面",
                    enabled = screenshotEnabled,
                    onClick = onScreenshot,
                ) { tint -> ScreenshotGlyph(Modifier.size(18.dp), tint) }
            }
            PlayerHudButton(
                description = if (locked) "解锁播放控制" else "锁定播放控制",
                onClick = onToggleLock,
            ) { tint -> LockGlyph(Modifier.size(18.dp), tint, locked) }
        }
    }
}
