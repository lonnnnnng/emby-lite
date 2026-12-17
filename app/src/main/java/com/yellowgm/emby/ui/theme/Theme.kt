package com.yellowgm.emby.ui.theme

import android.app.Activity
import android.content.Context
import androidx.core.content.edit
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Typography

val HillsDarkColors = darkColorScheme(
    primary = Color(0xFFF5F7FA), onPrimary = Color(0xFF11151A),
    primaryContainer = Color(0xFF35393E), onPrimaryContainer = Color(0xFFF5F7FA),
    secondary = Color(0xFFF5F7FA), onSecondary = Color(0xFF11151A),
    secondaryContainer = Color(0xFF464B4F), onSecondaryContainer = Color(0xFFF5F7FA),
    background = Color(0xFF0C1117), onBackground = Color(0xFFF5F7FA),
    surface = Color(0xFF15191F), onSurface = Color(0xFFF5F7FA),
    surfaceVariant = Color(0xFF25282E), onSurfaceVariant = Color(0xFFBCC1C8),
    surfaceContainer = Color(0xFF1E2228), surfaceContainerHigh = Color(0xFF25282E),
    outline = Color(0xFF8E969F), outlineVariant = Color(0xFF25282E),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

private val HillsLightColors = lightColorScheme(
    primary = Color(0xFF21252C), onPrimary = Color(0xFFF5F7FA),
    primaryContainer = Color(0xFFDBDCE0), onPrimaryContainer = Color(0xFF21252C),
    secondary = Color(0xFF21252C), onSecondary = Color(0xFFF5F7FA),
    secondaryContainer = Color(0xFFDBDCE0), onSecondaryContainer = Color(0xFF21252C),
    background = Color(0xFFE7E8EC), onBackground = Color(0xFF21252C),
    surface = Color(0xFFF1F2F5), onSurface = Color(0xFF21252C),
    surfaceVariant = Color(0xFFDDDFE2), onSurfaceVariant = Color(0xFF545C67),
    surfaceContainer = Color(0xFFF4F4F8), surfaceContainerHigh = Color(0xFFF1F2F5),
    outline = Color(0xFF777F89), outlineVariant = Color(0xFFE1E3E6),
    error = Color(0xFFBA1A1A), onError = Color.White,
)

enum class Appearance(val title: String) { SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色") }
enum class BackgroundStyle(val title: String) { DEFAULT("默认颜色"), DYNAMIC("动态颜色"), ARTWORK("背景图") }
enum class PageTransition(val title: String) { PARALLAX("视差滑入"), DEPTH("景深缩放") }

data class AppearanceState(
    val mode: Appearance = Appearance.SYSTEM,
    val background: BackgroundStyle = BackgroundStyle.DYNAMIC,
    val transition: PageTransition = PageTransition.PARALLAX,
    val select: (Appearance) -> Unit = {},
    val selectBackground: (BackgroundStyle) -> Unit = {},
    val selectTransition: (PageTransition) -> Unit = {},
)

val LocalAppearance = compositionLocalOf { AppearanceState() }

private val EmbyTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
)

@Composable
fun EmbyLiteTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("appearance", Context.MODE_PRIVATE) }
    var mode by remember {
        mutableStateOf(Appearance.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: Appearance.SYSTEM)
    }
    var background by remember {
        mutableStateOf(BackgroundStyle.entries.firstOrNull { it.name == prefs.getString("background_style", null) }
            ?: BackgroundStyle.DYNAMIC)
    }
    var transition by remember {
        mutableStateOf(PageTransition.entries.firstOrNull { it.name == prefs.getString("page_transition", null) }
            ?: PageTransition.PARALLAX)
    }
    val dark = when (mode) {
        Appearance.SYSTEM -> isSystemInDarkTheme()
        Appearance.LIGHT -> false
        Appearance.DARK -> true
    }
    // long: 外观单独保存在本机，不混入账号密文或随服务器切换，重启后仍沿用个人选择。
    CompositionLocalProvider(LocalAppearance provides AppearanceState(
        mode = mode,
        background = background,
        transition = transition,
        select = { value ->
            mode = value
            prefs.edit { putString("theme", value.name) }
        },
        selectBackground = { value ->
            background = value
            prefs.edit { putString("background_style", value.name) }
        },
        selectTransition = { value ->
            transition = value
            prefs.edit { putString("page_transition", value.name) }
        },
    )) {
        MaterialTheme(
            colorScheme = if (dark) HillsDarkColors else HillsLightColors,
            typography = EmbyTypography,
            shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(10.dp), large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(26.dp)),
            content = content,
        )
    }
}

@Composable
fun PlayerTheme(content: @Composable () -> Unit) {
    // long：全屏控制层位于黑色视频画布上，选中态需要保持深色模式的反差。
    MaterialTheme(colorScheme = HillsDarkColors, typography = EmbyTypography, content = content)
}

@Composable
internal fun SystemBarAppearance(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        // long: 浅底用深色状态栏图标，海报与播放器沉浸区反向切为浅色图标保持可读。
        (view.context as? Activity)?.window?.let { window ->
            androidx.core.view.WindowInsetsControllerCompat(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
}
