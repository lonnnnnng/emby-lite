package com.yellowgm.emby.ui.common

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import kotlinx.coroutines.delay

@Composable
internal fun LoadingArtwork(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    onSuccess: (AsyncImagePainter.State.Success) -> Unit = {},
    onError: (AsyncImagePainter.State.Error) -> Unit = {},
    fallback: @Composable () -> Unit = {},
) {
    var loaded by remember(model) { mutableStateOf<Boolean?>(null) }
    var animate by remember(model) { mutableStateOf(false) }
    LaunchedEffect(model, loaded) {
        if (model != null && loaded == null) {
            // long：缓存命中时只过渡到成图，慢请求才启动动效，避免列表快速滑动时一闪一闪。
            delay(160)
            animate = true
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            model == null || loaded == false -> fallback()
            loaded == null -> ImageSkeleton(Modifier.fillMaxSize(), animated = animate)
        }
        if (model != null) AsyncImage(
            model = model,
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxSize(),
            alignment = alignment,
            contentScale = contentScale,
            onLoading = { loaded = null },
            onSuccess = {
                loaded = true
                onSuccess(it)
            },
            onError = {
                loaded = false
                onError(it)
            },
        )
    }
}

@Composable
internal fun ImageSkeleton(modifier: Modifier, animated: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val base = colors.surfaceVariant
    val highlight = colors.onSurface.copy(alpha = .065f)
    val phase = if (animated) {
        val transition = rememberInfiniteTransition(label = "图像加载")
        transition.animateFloat(
            initialValue = -0.4f, targetValue = 1.4f,
            animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Restart), label = "亮带位置",
        )
    } else null
    Canvas(modifier) {
        drawRect(base)
        if (phase != null) {
            val center = size.width * phase.value
            val width = size.width * .35f
            drawRect(Brush.linearGradient(
                colors = listOf(highlight.copy(alpha = 0f), highlight, highlight.copy(alpha = 0f)),
                start = Offset(center - width, 0f),
                end = Offset(center + width, size.height * .45f),
            ))
        }
    }
}
