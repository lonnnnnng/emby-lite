package com.yellowgm.emby.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale

@Composable
internal fun ServerIcon(
    iconUrl: String?,
    modifier: Modifier = Modifier,
) {
    val customIcon = iconUrl?.takeIf(String::isNotBlank)
    Box(modifier, contentAlignment = Alignment.Center) {
        if (customIcon == null) {
            EmbyBrandMark(Modifier.fillMaxSize())
        } else {
            LoadingArtwork(
                model = customIcon,
                contentDescription = "服务器图标",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                fallback = { EmbyBrandMark(Modifier.fillMaxSize()) },
            )
        }
    }
}

@Composable
private fun EmbyBrandMark(modifier: Modifier) {
    Canvas(modifier) {
        // long：无自定义图片时显示 Emby 品牌标记，避免服务器身份入口退化成通用播放按钮。
        val mark = Path().apply {
            moveTo(size.width * .50f, size.height * .01f)
            lineTo(size.width * .73f, size.height * .23f)
            lineTo(size.width * .82f, size.height * .14f)
            lineTo(size.width * .99f, size.height * .35f)
            lineTo(size.width * .76f, size.height * .58f)
            lineTo(size.width * .82f, size.height * .66f)
            lineTo(size.width * .56f, size.height * .99f)
            lineTo(size.width * .31f, size.height * .77f)
            lineTo(size.width * .27f, size.height * .82f)
            lineTo(size.width * .01f, size.height * .56f)
            lineTo(size.width * .23f, size.height * .32f)
            lineTo(size.width * .19f, size.height * .28f)
            close()
        }
        drawPath(mark, Color(0xFF52B54B))

        val play = Path().apply {
            moveTo(size.width * .39f, size.height * .32f)
            lineTo(size.width * .73f, size.height * .50f)
            lineTo(size.width * .39f, size.height * .68f)
            close()
        }
        drawPath(play, Color.White)
    }
}
