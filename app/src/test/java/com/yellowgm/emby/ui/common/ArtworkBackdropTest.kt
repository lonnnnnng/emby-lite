package com.yellowgm.emby.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.yellowgm.emby.ui.theme.BackgroundStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkBackdropTest {
    private val lightBase = Color(0xFFE7E8EC)
    private val lightText = Color(0xFF545C67)

    @Test
    fun lightDynamicBackgroundUsesPosterColorWhileDefaultStaysNeutral() {
        val posterTone = Color(0xFF69448F)

        val defaultTop = resolveArtworkBackdropTop(BackgroundStyle.DEFAULT, posterTone, lightBase, lightText)
        val dynamicTop = resolveArtworkBackdropTop(BackgroundStyle.DYNAMIC, posterTone, lightBase, lightText)

        assertEquals(lightBase, defaultTop)
        assertNotEquals(defaultTop, dynamicTop)
        assertTrue(colorDistance(defaultTop, dynamicTop) > 0.04f)
        assertContrastAtLeast(dynamicTop, lightText, 4.5f)
    }

    @Test
    fun lightDynamicBackgroundKeepsReadableTextForDifferentPosterHues() {
        listOf(Color(0xFF8A3E4B), Color(0xFF386C45), Color(0xFF355C99)).forEach { tone ->
            val dynamicTop = resolveArtworkBackdropTop(BackgroundStyle.DYNAMIC, tone, lightBase, lightText)
            assertContrastAtLeast(dynamicTop, lightText, 4.5f)
        }
    }

    private fun assertContrastAtLeast(background: Color, foreground: Color, minimum: Float) {
        val lighter = maxOf(background.luminance(), foreground.luminance())
        val darker = minOf(background.luminance(), foreground.luminance())
        assertTrue((lighter + 0.05f) / (darker + 0.05f) >= minimum)
    }

    private fun colorDistance(first: Color, second: Color): Float =
        kotlin.math.abs(first.red - second.red) +
            kotlin.math.abs(first.green - second.green) +
            kotlin.math.abs(first.blue - second.blue)
}
