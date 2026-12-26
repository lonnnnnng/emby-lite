package com.yellowgm.emby.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** long：集中维护文字角色，避免同一类信息在不同页面因局部字号而失去层级。 */
object AppTextStyles {
    val loginHeadline = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold)
    val artworkTitle = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold)
    val pageTitle = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
    val sectionTitle = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
    val primaryBody = TextStyle(fontSize = 16.sp, lineHeight = 24.sp)
    val longBody = TextStyle(fontSize = 15.sp, lineHeight = 22.sp)
    // long：搜索输入需要比普通辅助说明更醒目，同时为窄屏的清空按钮留出空间。
    val searchInput = TextStyle(fontSize = 15.sp, lineHeight = 22.sp)
    val cardTitle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val controlLabel = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val supporting = TextStyle(fontSize = 13.sp, lineHeight = 20.sp)
    val metadata = TextStyle(fontSize = 12.sp, lineHeight = 18.sp)
    val badge = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    val navigationLabel = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    val mediaSpecification = TextStyle(fontSize = 14.sp, lineHeight = 18.sp)
    val personName = TextStyle(fontSize = 12.sp, lineHeight = 18.sp)
    val serverName = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)

    val playerTitle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val playerTime = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    val playerSecondary = TextStyle(fontSize = 12.sp, lineHeight = 18.sp)
    val gestureFeedback = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
    val seekPreview = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
    val diagnostic = TextStyle(fontSize = 11.sp, lineHeight = 16.sp)
}

/**
 * long：Material 组件也使用明确字阶，避免弹窗、按钮或菜单退回库默认字号后与自绘文字不协调。
 */
val EmbyTypography = Typography(
    displayLarge = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    displayMedium = AppTextStyles.loginHeadline,
    displaySmall = AppTextStyles.artworkTitle,
    headlineLarge = AppTextStyles.artworkTitle,
    headlineMedium = AppTextStyles.loginHeadline,
    headlineSmall = AppTextStyles.artworkTitle,
    titleLarge = AppTextStyles.pageTitle,
    titleMedium = AppTextStyles.sectionTitle,
    titleSmall = AppTextStyles.cardTitle,
    bodyLarge = AppTextStyles.primaryBody,
    bodyMedium = AppTextStyles.supporting,
    bodySmall = AppTextStyles.metadata,
    labelLarge = AppTextStyles.controlLabel,
    labelMedium = AppTextStyles.metadata.copy(fontWeight = FontWeight.Medium),
    labelSmall = AppTextStyles.badge,
)
