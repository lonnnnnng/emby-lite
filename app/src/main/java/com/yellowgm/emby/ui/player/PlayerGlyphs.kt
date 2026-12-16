package com.yellowgm.emby.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.sp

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

@Composable
fun StepSeekGlyph(
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    backward: Boolean,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.075f
            val diameter = size.minDimension * 0.78f
            val left = (size.width - diameter) / 2f
            val top = (size.height - diameter) / 2f
            drawArc(
                color = tint,
                startAngle = -90f,
                sweepAngle = if (backward) 300f else -300f,
                useCenter = false,
                topLeft = Offset(left, top),
                size = Size(diameter, diameter),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            val centerX = size.width / 2f
            val direction = if (backward) -1f else 1f
            val path = Path().apply {
                moveTo(centerX + direction * diameter * 0.21f, top)
                lineTo(centerX - direction * diameter * 0.04f, top - diameter * 0.17f)
                lineTo(centerX - direction * diameter * 0.04f, top + diameter * 0.17f)
                close()
            }
            drawPath(path, tint)
        }
        Text("10", color = tint, fontSize = 8.sp, lineHeight = 10.sp)
    }
}

@Composable
fun TimerGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.09f
        val diameter = size.minDimension * 0.78f
        val left = (size.width - diameter) / 2f
        val top = (size.height - diameter) / 2f + stroke
        drawCircle(
            color = tint,
            radius = diameter * 0.38f,
            center = Offset(size.width / 2f, size.height / 2f + stroke * 0.35f),
            style = Stroke(width = stroke),
        )
        drawLine(
            tint,
            Offset(size.width / 2f, size.height / 2f),
            Offset(size.width / 2f, top + diameter * 0.31f),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        drawLine(
            tint,
            Offset(size.width / 2f, size.height / 2f),
            Offset(size.width / 2f + diameter * 0.20f, size.height / 2f + diameter * 0.10f),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        drawLine(
            tint,
            Offset(size.width / 2f, top),
            Offset(size.width / 2f, top - stroke),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
    }
}

@Composable
fun AspectGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.09f
        val margin = size.minDimension * 0.13f
        val corner = size.minDimension * 0.28f
        val right = size.width - margin
        val bottom = size.height - margin
        val points = listOf(
            Offset(margin, margin + corner), Offset(margin, margin), Offset(margin + corner, margin),
            Offset(right - corner, margin), Offset(right, margin), Offset(right, margin + corner),
            Offset(margin, bottom - corner), Offset(margin, bottom), Offset(margin + corner, bottom),
            Offset(right - corner, bottom), Offset(right, bottom), Offset(right, bottom - corner),
        )
        for (index in points.indices step 3) {
            drawLine(tint, points[index], points[index + 1], strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(tint, points[index + 1], points[index + 2], strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

@Composable
fun ChapterGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.height * 0.09f
        val ys = listOf(0.22f, 0.50f, 0.78f)
        ys.forEach { ratio ->
            drawCircle(tint, radius = stroke * 0.65f, center = Offset(size.width * 0.18f, size.height * ratio))
            drawRoundRect(
                color = tint,
                topLeft = Offset(size.width * 0.36f, size.height * ratio - stroke / 2f),
                size = Size(size.width * 0.54f, stroke),
                cornerRadius = CornerRadius(stroke / 2f),
            )
        }
    }
}

@Composable
fun SkipGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.08f
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.08f, size.height * 0.24f),
            size = Size(size.width * 0.84f, size.height * 0.58f),
            cornerRadius = CornerRadius(size.height * 0.08f),
            style = Stroke(width = stroke),
        )
        val x = size.width * 0.24f
        val y = size.height * 0.18f
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + size.width * 0.18f, y)
            lineTo(x + size.width * 0.32f, y + size.height * 0.18f)
            lineTo(x + size.width * 0.48f, y)
            lineTo(x + size.width * 0.66f, y)
            lineTo(x + size.width * 0.66f, y + size.height * 0.12f)
            lineTo(x, y + size.height * 0.12f)
            close()
        }
        drawPath(path, tint)
    }
}

@Composable
fun ExternalPlayerGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.08f
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.12f, size.height * 0.24f),
            size = Size(size.width * 0.68f, size.height * 0.64f),
            cornerRadius = CornerRadius(size.minDimension * 0.08f),
            style = Stroke(width = stroke),
        )
        val start = Offset(size.width * 0.48f, size.height * 0.50f)
        val end = Offset(size.width * 0.88f, size.height * 0.12f)
        drawLine(tint, start, end, strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(tint, end, Offset(end.x - size.width * 0.03f, end.y + size.height * 0.26f), strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(tint, end, Offset(end.x - size.width * 0.26f, end.y + size.height * 0.03f), strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

@Composable
fun StatsGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.08f
        drawCircle(tint, radius = size.minDimension * 0.42f, center = Offset(size.width / 2f, size.height / 2f), style = Stroke(width = stroke))
        drawLine(tint, Offset(size.width / 2f, size.height * 0.42f), Offset(size.width / 2f, size.height * 0.72f), strokeWidth = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawCircle(tint, radius = stroke, center = Offset(size.width / 2f, size.height * 0.28f))
    }
}

@Composable
fun ScreenshotGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.075f
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.10f, size.height * 0.24f),
            size = Size(size.width * 0.80f, size.height * 0.62f),
            cornerRadius = CornerRadius(size.minDimension * 0.12f),
            style = Stroke(width = stroke),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.28f, size.height * 0.12f),
            size = Size(size.width * 0.24f, size.height * 0.16f),
            cornerRadius = CornerRadius(stroke),
        )
        drawCircle(
            color = tint,
            radius = size.minDimension * 0.16f,
            center = Offset(size.width * 0.52f, size.height * 0.55f),
            style = Stroke(width = stroke),
        )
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
