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
import androidx.compose.ui.text.font.FontWeight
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
        val stemWidth = size.minDimension * 0.10f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.58f, h * 0.13f),
            size = Size(stemWidth, h * 0.64f),
            cornerRadius = CornerRadius(stemWidth / 2f),
        )
        val flag = Path().apply {
            moveTo(w * 0.62f, h * 0.13f)
            cubicTo(w * 0.90f, h * 0.20f, w * 0.86f, h * 0.40f, w * 0.62f, h * 0.50f)
            lineTo(w * 0.62f, h * 0.39f)
            cubicTo(w * 0.77f, h * 0.31f, w * 0.77f, h * 0.23f, w * 0.62f, h * 0.21f)
            close()
        }
        drawPath(flag, tint)
        drawOval(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.62f),
            size = Size(w * 0.44f, h * 0.28f),
        )
    }
}

@Composable
fun SubtitleGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.height * 0.085f
            drawRoundRect(
                color = tint,
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(size.height * 0.18f),
                style = Stroke(width = stroke),
            )
        }
        Text("CC", color = tint, fontSize = 9.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun FullscreenGlyph(modifier: Modifier = Modifier, tint: Color = Color.White, filled: Boolean = false) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.09f
        val horizontalInset = size.width * if (filled) 0.28f else 0.10f
        val verticalInset = size.height * if (filled) 0.30f else 0.14f
        val arm = size.minDimension * if (filled) -0.17f else 0.19f
        val left = horizontalInset
        val right = size.width - horizontalInset
        val top = verticalInset
        val bottom = size.height - verticalInset
        val outline = Path().apply {
            moveTo(left + arm, top)
            lineTo(left, top)
            lineTo(left, top + arm)
            moveTo(right - arm, top)
            lineTo(right, top)
            lineTo(right, top + arm)
            moveTo(left + arm, bottom)
            lineTo(left, bottom)
            lineTo(left, bottom - arm)
            moveTo(right - arm, bottom)
            lineTo(right, bottom)
            lineTo(right, bottom - arm)
        }
        drawPath(outline, tint, style = Stroke(width = stroke, cap = StrokeCap.Round))
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.35f, size.height * 0.35f),
            size = Size(size.width * 0.30f, size.height * 0.30f),
            cornerRadius = CornerRadius(stroke / 2),
            style = Stroke(width = stroke * 0.8f),
        )
    }
}

@Composable
fun PictureInPictureGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.height * 0.115f
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.08f, size.height * 0.12f),
            size = Size(size.width * 0.84f, size.height * 0.76f),
            cornerRadius = CornerRadius(stroke),
            style = Stroke(width = stroke),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(size.width * 0.53f, size.height * 0.29f),
            size = Size(size.width * 0.24f, size.height * 0.30f),
            cornerRadius = CornerRadius(size.height * 0.06f),
        )
    }
}

@Composable
fun LockGlyph(modifier: Modifier = Modifier, tint: Color = Color.White, locked: Boolean) {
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
            val shoulder = size.height * 0.28f
            val top = size.height * 0.08f
            moveTo(left, bodyTop)
            lineTo(left, shoulder)
            cubicTo(left, top, right, top, right, shoulder)
            if (locked) lineTo(right, bodyTop)
        }
        drawPath(arcPath, color = tint, style = Stroke(width = size.height * 0.09f, cap = StrokeCap.Round))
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
    seconds: Int,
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
        Text(seconds.toString(), color = tint, fontSize = 8.sp, lineHeight = 10.sp)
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

@Composable
fun EpisodeNavigationGlyph(
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    backward: Boolean,
) {
    Canvas(modifier = modifier) {
        val barWidth = size.width * 0.08f
        val inset = size.width * 0.14f
        val middle = size.height / 2f
        val barX = if (backward) inset else size.width - inset - barWidth
        drawRoundRect(
            color = tint,
            topLeft = Offset(barX, size.height * 0.18f),
            size = Size(barWidth, size.height * 0.64f),
            cornerRadius = CornerRadius(barWidth / 2f),
        )
        val triangle = Path().apply {
            if (backward) {
                moveTo(size.width * 0.24f, middle)
                lineTo(size.width * 0.72f, size.height * 0.18f)
                lineTo(size.width * 0.72f, size.height * 0.82f)
            } else {
                moveTo(size.width * 0.76f, middle)
                lineTo(size.width * 0.28f, size.height * 0.18f)
                lineTo(size.width * 0.28f, size.height * 0.82f)
            }
            close()
        }
        drawPath(triangle, tint)
    }
}

@Composable
fun DanmuGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val stroke = size.height * 0.08f
        listOf(0.24f, 0.50f, 0.76f).forEach { ratio ->
            drawCircle(tint, radius = stroke * 0.65f, center = Offset(size.width * 0.15f, size.height * ratio))
            drawRoundRect(
                color = tint,
                topLeft = Offset(size.width * 0.34f, size.height * ratio - stroke / 2f),
                size = Size(size.width * 0.56f, stroke),
                cornerRadius = CornerRadius(stroke / 2f),
            )
        }
    }
}

@Composable
fun PlaylistGlyph(modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        // long：第三条缩短，为右下角的播放三角留出空间，小尺寸下也能区分普通列表。
        val w = size.width
        val h = size.height
        listOf(.22f, .46f, .70f).forEachIndexed { index, y ->
            drawLine(tint, Offset(w * .08f, h * y), Offset(w * if (index == 2) .43f else .72f, h * y),
                strokeWidth = h * .095f)
        }
        val path = Path().apply {
            moveTo(w * .58f, h * .56f)
            lineTo(w * .94f, h * .76f)
            lineTo(w * .58f, h * .96f)
            close()
        }
        drawPath(path, tint)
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
    if (size.width > 0f) {
        drawCircle(
            color = thumbColor,
            radius = thumbRadius,
            center = Offset(seekThumbCenterX(progress, size.width, thumbRadius), y),
        )
    }
}

internal fun seekThumbCenterX(progress: Float, width: Float, thumbRadius: Float): Float {
    val safeWidth = width.coerceAtLeast(0f)
    val safeRadius = thumbRadius.coerceAtLeast(0f).coerceAtMost(safeWidth / 2f)
    val maxCenter = (safeWidth - safeRadius).coerceAtLeast(safeRadius)
    // long：进度刚从零开始时也要看见滑块，且两端都留出半径避免圆点被裁掉。
    return (safeWidth * progress.coerceIn(0f, 1f)).coerceIn(safeRadius, maxCenter)
}
