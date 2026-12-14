package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Touch lock overlay: while locked, gestures are swallowed and only the unlock chip
 * responds. Rendered above the gesture surface inside the player Box.
 */
@Composable
fun LockOverlay(
    modifier: Modifier = Modifier,
    onUnlock: () -> Unit,
) {
    Box(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.30f))
            .clickable(enabled = true, onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(onClick = onUnlock)
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
            Text(
                text = "已锁定 · 点击解锁",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
