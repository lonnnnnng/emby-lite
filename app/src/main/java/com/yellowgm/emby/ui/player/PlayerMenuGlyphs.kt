package com.yellowgm.emby.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

@Composable
internal fun ChevronGlyph(modifier: Modifier, tint: Color) {
    Canvas(modifier) {
        val u = size.minDimension / 24
        drawLine(tint, Offset(9*u, 7*u), Offset(14*u, 12*u), 2*u, StrokeCap.Round)
        drawLine(tint, Offset(14*u, 12*u), Offset(9*u, 17*u), 2*u, StrokeCap.Round)
    }
}

internal enum class MenuIcon { DECODER, BITRATE, ROTATE, AUDIO, CLOCK, FILE }

@Composable
internal fun MenuGlyph(icon: MenuIcon, tint: Color) {
    Canvas(Modifier.size(18.dp)) {
        val u = size.minDimension / 24
        val stroke = Stroke(1.9f*u, cap = StrokeCap.Round)
        fun point(x: Int, y: Int) = Offset(x*u, y*u)
        fun line(x: Int, y: Int, right: Int, bottom: Int) {
            drawLine(tint, point(x, y), point(right, bottom), stroke.width, StrokeCap.Round)
        }
        fun rect(x: Int, y: Int, w: Int, h: Int) {
            drawRoundRect(tint, point(x, y), Size(w*u, h*u), CornerRadius(1.4f*u), style = stroke)
        }
        when (icon) {
            MenuIcon.DECODER -> {
                rect(5, 5, 14, 14)
                rect(9, 9, 6, 6)
                for (pin in listOf(9, 15)) {
                    line(3, pin, 5, pin)
                    line(19, pin, 21, pin)
                    line(pin, 3, pin, 5)
                    line(pin, 19, pin, 21)
                }
            }
            MenuIcon.BITRATE -> {
                drawArc(tint, 155f, 136f, false, point(3, 6), Size(18*u, 18*u), style = stroke)
                drawArc(tint, -22f, 47f, false, point(3, 6), Size(18*u, 18*u), style = stroke)
                line(4, 19, 20, 19)
                line(12, 14, 20, 6)
                drawCircle(tint, 1.8f*u, point(12, 14))
            }
            MenuIcon.ROTATE -> {
                rotate(-45f) { rect(7, 3, 10, 18) }
                drawArc(tint, 101f, 66f, false, point(1, 1), Size(22*u, 22*u), style = stroke)
                drawArc(tint, 281f, 66f, false, point(1, 1), Size(22*u, 22*u), style = stroke)
            }
            MenuIcon.AUDIO -> {
                drawArc(tint, 180f, 180f, false, point(3, 3), Size(18*u, 18*u), style = stroke)
                rect(3, 12, 4, 8)
                rect(17, 12, 4, 8)
            }
            MenuIcon.CLOCK -> {
                drawCircle(tint, 9.5f*u, style = stroke)
                line(12, 6, 12, 12)
                line(12, 12, 16, 15)
            }
            MenuIcon.FILE -> {
                line(5, 3, 14, 3)
                line(14, 3, 19, 8)
                line(5, 3, 5, 21)
                line(5, 21, 12, 21)
                line(19, 8, 19, 12)
                line(14, 3, 14, 8)
                line(14, 8, 19, 8)
                line(14, 18, 22, 18)
                line(18, 14, 18, 22)
            }
        }
    }
}
