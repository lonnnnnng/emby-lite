package com.yellowgm.emby.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaSpecificationLabelTest {
    @Test
    fun usesCompactBinaryMediaSizes() {
        assertEquals("1.0 MB", mediaFileSizeLabel(1_048_576L))
        assertEquals("1.5 GB", mediaFileSizeLabel(1_610_612_736L))
        assertEquals("1.1 GB", mediaFileSizeLabel(1_234_567_890L))
    }

    @Test
    fun formatsMediaBitrateInReadableUnits() {
        assertEquals("2.5 Mbps", mediaBitrateLabel(2_621_440L))
        assertEquals("768.0 Kbps", mediaBitrateLabel(786_432L))
    }
}
