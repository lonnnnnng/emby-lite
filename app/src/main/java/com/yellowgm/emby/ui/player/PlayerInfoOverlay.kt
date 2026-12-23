package com.yellowgm.emby.ui.player

import androidx.compose.runtime.Composable
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository

/** long：播放信息弹层单独保留，避免详情数据和播放器控制栏状态进入同一个 Compose 函数。 */
@Composable
internal fun PlayerInfoOverlay(
    item: EmbyItem?,
    repository: EmbyRepository,
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    if (visible) {
        item?.let { PlaybackItemInfoDialog(it, repository, onDismiss) }
    }
}
