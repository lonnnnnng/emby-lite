@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.yellowgm.emby.data.SubtitleAppearance
import com.yellowgm.emby.data.SubtitleStyle

internal fun loadSubtitleFont(context: Context, uri: Uri): Typeface? = runCatching {
    context.contentResolver.openFileDescriptor(uri, "r")?.use {
        Typeface.Builder(it.fileDescriptor).build()
    }
}.getOrNull()

internal fun SubtitleView.applyAppearance(appearance: SubtitleAppearance, font: Typeface?) {
    // long：文本字幕共用 Media3 渲染层，外置字体和字号只覆盖对应的内嵌样式，保留系统默认的其他字段。
    // long：保留 Media3 默认的 8% 底边距，用户调整位置时仅影响没有固定行坐标的字幕。
    setBottomPaddingFraction(appearance.bottomPaddingPercent.coerceIn(0, 50) / 100f)
    setApplyEmbeddedStyles(appearance.style == SubtitleStyle.SYSTEM && font == null)
    setApplyEmbeddedFontSizes(appearance.scalePercent == 100)
    val system = CaptionStyleCompat.createFromCaptionStyle(
        (context.getSystemService(Context.CAPTIONING_SERVICE) as android.view.accessibility.CaptioningManager).userStyle,
    )
    val style = when (appearance.style) {
        SubtitleStyle.SYSTEM -> CaptionStyleCompat(
            system.foregroundColor, system.backgroundColor, system.windowColor, system.edgeType, system.edgeColor,
            font ?: system.typeface,
        )
        SubtitleStyle.OUTLINE, SubtitleStyle.YELLOW -> CaptionStyleCompat(
            if (appearance.style == SubtitleStyle.YELLOW) Color.YELLOW else Color.WHITE,
            Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, font,
        )
        SubtitleStyle.BACKGROUND -> CaptionStyleCompat(
            Color.WHITE, Color.BLACK, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_NONE, Color.BLACK, font,
        )
    }
    if (appearance.style == SubtitleStyle.SYSTEM && font == null) setUserDefaultStyle() else setStyle(style)
    if (appearance.scalePercent == 100) {
        setUserDefaultTextSize()
    } else {
        setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * appearance.scalePercent.coerceIn(60, 200) / 100f)
    }
}
