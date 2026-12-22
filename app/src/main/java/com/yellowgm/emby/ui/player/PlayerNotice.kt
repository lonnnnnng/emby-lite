package com.yellowgm.emby.ui.player

import androidx.annotation.Keep
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

internal fun shouldShowPlayerNotice(text: String, visible: Boolean): Boolean =
    visible && text.isNotEmpty()

@Keep
@Composable
internal fun PlayerNotice(text: String, visible: Boolean, modifier: Modifier = Modifier) {
    // long：播放器主体组合函数寄存器数量较多，可选提示在独立保留的方法内判断，避免 Release 优化器误用高位空值分支。
    if (!shouldShowPlayerNotice(text, visible)) return

    Text(
        text = text,
        color = MaterialTheme.colorScheme.secondary,
        style = MaterialTheme.typography.labelSmall,
        modifier = modifier,
    )
}
