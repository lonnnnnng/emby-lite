package com.yellowgm.emby.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Typography

private val Accent = Color(0xFF7C5CFF)
private val AccentSoft = Color(0xFF9B84FF)
private val Teal = Color(0xFF3DDC97)
private val Background = Color(0xFF08090C)
private val Surface = Color(0xFF12141B)
private val SurfaceHigh = Color(0xFF1B1E27)

val EmbyColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    primaryContainer = AccentSoft,
    onPrimaryContainer = Color.White,
    secondary = Teal,
    onSecondary = Color(0xFF04110B),
    background = Background,
    onBackground = Color(0xFFECEDF2),
    surface = Surface,
    onSurface = Color(0xFFECEDF2),
    surfaceVariant = SurfaceHigh,
    onSurfaceVariant = Color(0xFFB4B8C6),
    outline = Color(0xFF3A3E4B),
    error = Color(0xFFFF6B6B),
    onError = Color.White,
)

private val EmbyTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun EmbyLiteTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EmbyColors,
        typography = EmbyTypography,
        content = content,
    )
}
