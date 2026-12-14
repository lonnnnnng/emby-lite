package com.yellowgm.emby.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * Small, dependency-free vector glyphs for the player controls. Kept as Canvas drawings
 * instead of the icon pack so the APK stays lean and the shapes match the control bar.
 */

@Composable
fun AudioTrackGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val barWidth = w * 0.13f
        val heights = listOf(0.45f, 0.78f, 0.60f, 0.92f)
        heights.forEachIndexed { index, ratio ->
            val x = w * 0.08f + index * (barWidth + w * 0.10f)
            val barHeight = h * ratio
            drawRoundRect(
                color = tint,
                topLeft = Offset(x, (h - barHeight) / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
fun SubtitleGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.height * 0.09f
        drawRoundRect(
            color = tint,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(size.height * 0.18f, size.height * 0.18f),
            style = Stroke(width = stroke),
        )
        val lineHeight = size.height * 0.12f
        val lineY = size.height * 0.66f
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.18f, lineY),
            size = Size(size.width * 0.28f, lineHeight),
            cornerRadius = CornerRadius(lineHeight / 2f, lineHeight / 2f),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.54f, lineY),
            size = Size(size.width * 0.28f, lineHeight),
            cornerRadius = CornerRadius(lineHeight / 2f, lineHeight / 2f),
        )
    }
}

@Composable
fun MiniWindowGlyph(modifier: Modifier = Modifier, tint: Color = Color.White, expanded: Boolean = false) {
    Canvas(modifier = modifier) {
        val stroke = size.height * 0.08f
        if (expanded) {
            // four corner arrows pointing outward
            val armX = size.width * 0.28f
            val armY = size.height * 0.28f
            val corners = listOf(
                Triple(Offset(0f, 0f), Offset(armX, 0f), Offset(0f, armY)),
                Triple(Offset(size.width, 0f), Offset(size.width - armX, 0f), Offset(size.width, armY)),
                Triple(Offset(0f, size.height), Offset(armX, size.height), Offset(0f, size.height - armY)),
                Triple(Offset(size.width, size.height), Offset(size.width - armX, size.height), Offset(size.width, size.height - armY)),
            )
            corners.forEach { (corner, hEnd, vEnd) ->
                drawLine(tint, corner, hEnd, strokeWidth = stroke)
                drawLine(tint, corner, vEnd, strokeWidth = stroke)
            }
        } else {
            // big frame with a small inner rectangle at the bottom-right
            drawRoundRect(
                color = tint,
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(size.height * 0.14f),
                style = Stroke(width = stroke),
            )
            drawRoundRect(
                color = tint,
                topLeft = Offset(size.width * 0.52f, size.height * 0.55f),
                size = Size(size.width * 0.38f, size.height * 0.30f),
                cornerRadius = CornerRadius(size.height * 0.06f),
            )
        }
    }
}

@Composable
fun PictureInPictureGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.height * 0.08f
        drawRoundRect(
            color = tint,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(size.height * 0.14f),
            style = Stroke(width = stroke),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.46f, size.height * 0.50f),
            size = Size(size.width * 0.44f, size.height * 0.36f),
            cornerRadius = CornerRadius(size.height * 0.06f),
        )
    }
}

@Composable
fun LockGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val bodyTop = size.height * 0.42f
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.16f, bodyTop),
            size = Size(size.width * 0.68f, size.height * 0.50f),
            cornerRadius = CornerRadius(size.width * 0.1f, size.width * 0.1f),
        )
        val arcPath = Path().apply {
            val left = size.width * 0.28f
            val right = size.width * 0.72f
            val bottom = bodyTop + size.height * 0.02f
            val top = size.height * 0.10f
            moveTo(left, bottom)
            cubicTo(left, top, right, top, right, bottom)
        }
        drawPath(arcPath, color = tint, style = Stroke(width = size.height * 0.09f))
    }
}

@Composable
fun PlayGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.12f, 0f)
            lineTo(size.width * 0.95f, size.height * 0.5f)
            lineTo(size.width * 0.12f, size.height)
            close()
        }
        drawPath(path, tint)
    }
}

@Composable
fun PauseGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val barWidth = size.width * 0.3f
        val radius = CornerRadius(2f, 2f)
        drawRoundRect(tint, Offset(size.width * 0.06f, 0f), Size(barWidth, size.height), radius)
        drawRoundRect(tint, Offset(size.width * 0.64f, 0f), Size(barWidth, size.height), radius)
    }
}

/** Thin rounded seek bar with a buffered track and a small thumb. */
fun DrawScope.drawSeekTrack(
    progress: Float,
    buffered: Float,
    trackColor: Color,
    bufferedColor: Color,
    progressColor: Color,
    thumbColor: Color,
    trackHeight: Float,
    thumbRadius: Float,
) {
    val y = size.height / 2f
    val radius = trackHeight / 2f
    drawRoundRect(
        color = trackColor,
        topLeft = Offset(0f, y - radius),
        size = Size(size.width, trackHeight),
        cornerRadius = CornerRadius(radius, radius),
    )
    if (buffered > 0f) {
        drawRoundRect(
            color = bufferedColor,
            topLeft = Offset(0f, y - radius),
            size = Size(size.width * buffered.coerceIn(0f, 1f), trackHeight),
            cornerRadius = CornerRadius(radius, radius),
        )
    }
    val progressWidth = size.width * progress.coerceIn(0f, 1f)
    drawRoundRect(
        color = progressColor,
        topLeft = Offset(0f, y - radius),
        size = Size(progressWidth, trackHeight),
        cornerRadius = CornerRadius(radius, radius),
    )
    if (progressWidth > 0f) {
        drawCircle(
            color = thumbColor,
            radius = thumbRadius,
            center = Offset(progressWidth.coerceAtLeast(thumbRadius), y),
        )
    }
}
