package com.yellowgm.emby.ui.common

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.BitmapImage
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.ui.theme.BackgroundStyle
import com.yellowgm.emby.ui.theme.LocalAppearance
import com.yellowgm.emby.ui.theme.AppTextStyles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ArtworkBackdrop(val top: Color, val brush: Brush)

@Composable
internal fun artworkBackdrop(tone: Color?): ArtworkBackdrop {
    val colors = MaterialTheme.colorScheme
    val base = colors.background
    val dark = base.luminance() < 0.5f
    val top = resolveArtworkBackdropTop(
        style = LocalAppearance.current.background,
        tone = tone,
        base = base,
        text = colors.onSurfaceVariant,
    )
    val animatedTop by animateColorAsState(top, tween(320), label = "artwork-background")
    val brush = remember(animatedTop, base, dark) {
        // long：渐变固定在视口，列表滚过海报之后也能延续这张图的色调。
        Brush.verticalGradient(
            0f to animatedTop,
            0.58f to lerp(base, animatedTop, if (dark) 0.80f else 0.68f),
            1f to lerp(base, animatedTop, if (dark) 0.42f else 0.27f),
        )
    }
    return ArtworkBackdrop(animatedTop, brush)
}

@Composable
internal fun ArtworkPageBackground(artwork: String?) {
    if (artwork == null || LocalAppearance.current.background != BackgroundStyle.ARTWORK) return
    val context = LocalContext.current
    val base = MaterialTheme.colorScheme.background
    val dark = base.luminance() < 0.5f
    val request = remember(context, artwork) {
        // long：背景只需要低分辨率的色块，用同一头图 URL，避免再请求不同的服务器图片规格。
        ImageRequest.Builder(context).data(artwork).size(48, 96).build()
    }
    Box(Modifier.fillMaxSize()) {
        AsyncImage(request, null, Modifier.fillMaxSize().blur(28.dp), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            // long：浅色画布使用较薄的底色蒙层，让背景图仍可辨认，同时保留标题和按钮的可读性。
            0f to base.copy(alpha = if (dark) .73f else .62f),
            .55f to base.copy(alpha = if (dark) .83f else .76f),
            1f to base,
        )))
    }
}

internal fun resolveArtworkBackdropTop(
    style: BackgroundStyle,
    tone: Color?,
    base: Color,
    text: Color,
): Color {
    val dark = base.luminance() < 0.5f
    val target = when (style) {
        BackgroundStyle.DYNAMIC -> tone?.let {
            // long：浅色背景先把海报主色提亮成柔和色，再做对比度校验，避免深色主色被压回默认底色。
            if (dark) it else lerp(it, Color.White, 0.82f)
        } ?: base
        BackgroundStyle.DEFAULT, BackgroundStyle.ARTWORK -> base
    }
    return readableTint(base, target, text, if (dark) 0.92f else 0.82f)
}

private fun readableTint(base: Color, target: Color, text: Color, strength: Float): Color {
    val foreground = text.luminance()
    var low = 0f
    var high = strength
    // long：深浅主题的现有正文用色保持可读，只降低实际底色会超出对比度的染色幅度。
    repeat(8) {
        val amount = (low + high) / 2f
        val background = lerp(base, target, amount).luminance()
        val ratio = (maxOf(foreground, background) + 0.05f) / (minOf(foreground, background) + 0.05f)
        if (ratio >= 4.5f) low = amount else high = amount
    }
    return lerp(base, target, low)
}

@Composable
internal fun ArtworkHero(
    item: EmbyItem,
    url: String?,
    modifier: Modifier,
    onTone: (Color?) -> Unit,
    onUnavailable: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val base = MaterialTheme.colorScheme.background
    val extractTone = LocalAppearance.current.background == BackgroundStyle.DYNAMIC
    var image by remember(url) { mutableStateOf<Bitmap?>(null) }
    val deliverTone by rememberUpdatedState(onTone)
    LaunchedEffect(image, url, extractTone) {
        val artwork = image?.takeIf { extractTone } ?: return@LaunchedEffect
        // long：从已经解码的头图取色，避免为背景额外发图片请求或在主线程遍历像素。
        deliverTone(withContext(Dispatchers.Default) { sampleArtworkTone(artwork) })
    }

    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val mask = Brush.verticalGradient(
                    0f to Color.Black,
                    0.49f to Color.Black,
                    0.82f to Color.Black.copy(alpha = 0.22f),
                    1f to Color.Transparent,
                )
                onDrawWithContent {
                    drawContent()
                    // long：淡出的是图层本身，透出的始终是同一块页面底色，滚动时也不会在边缘出现色带。
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            },
    ) {
        val request = remember(context, url) {
            url?.let { ImageRequest.Builder(context).data(it).allowHardware(false).build() }
        }
        LoadingArtwork(
            model = request,
            contentDescription = null,
            alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize(),
            onSuccess = { image = (it.result.image as? BitmapImage)?.bitmap },
            onError = { if (url != null) onUnavailable(url) },
        ) { ArtPlaceholder(item, Modifier.fillMaxSize(), fontSize = 40.sp) }
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(0f to base.copy(alpha = 0.58f), 0.21f to Color.Transparent),
            ),
        )
    }
}

@Composable
internal fun ArtworkTitle(title: String, logoUrl: String?, logoHeight: Dp, modifier: Modifier = Modifier) {
    var logoLoaded by remember(logoUrl) { mutableStateOf(false) }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        // long：透明标题图沿用文字占位，标识缺失或加载失败时读者仍能辨认作品。
        if (logoUrl != null) AsyncImage(
            model = logoUrl,
            contentDescription = title.takeIf { logoLoaded },
            modifier = Modifier.fillMaxWidth(.82f).height(logoHeight),
            alignment = Alignment.BottomCenter,
            contentScale = ContentScale.Fit,
            onSuccess = { logoLoaded = true },
            onError = { logoLoaded = false },
        )
        if (!logoLoaded) Text(
            title,
            Modifier.padding(horizontal = 4.dp),
            style = AppTextStyles.artworkTitle,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun sampleArtworkTone(source: Bitmap): Color? {
    val side = 32
    val sample = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(side * side)
    try {
        Canvas(sample).drawBitmap(source, null, Rect(0, 0, side, side), Paint(Paint.FILTER_BITMAP_FLAG))
        sample.getPixels(pixels, 0, side, 0, 0, side, side)
    } finally {
        sample.recycle()
    }

    val weights = FloatArray(12)
    val saturations = FloatArray(12)
    val hsv = FloatArray(3)
    pixels.forEachIndexed { index, pixel ->
        AndroidColor.colorToHSV(pixel, hsv)
        if (AndroidColor.alpha(pixel) >= 128 && hsv[1] > 0.14f && hsv[2] > 0.14f) {
            // long：分组统计主色，避免互补色直接平均成灰；靠近海报底部的颜色略优先。
            val band = ((hsv[0] + 15f) / 30f).toInt() % weights.size
            val weight = hsv[1] * hsv[2] * (1f + (index / side) / (2f * side))
            weights[band] += weight
            saturations[band] += hsv[1] * weight
        }
    }
    val strongest = weights.indices.maxBy { weights[it] }
    if (weights[strongest] < 4f) return null
    return Color.hsv(
        hue = strongest * 30f,
        saturation = (saturations[strongest] / weights[strongest]).coerceIn(0.32f, 0.70f),
        value = 0.52f,
    )
}
