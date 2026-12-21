package com.yellowgm.emby.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class DetailRuntimeLabelTest {
    @Test
    fun formatsChineseRuntimeThroughSeconds() {
        assertEquals("2时34分56秒", detailRuntimeLabel((2 * 3_600L + 34 * 60L + 56) * 10_000_000L))
        assertEquals("4分35秒", detailRuntimeLabel((4 * 60L + 35) * 10_000_000L))
    }

    @Test
    fun padsInnerMinuteAndSecondComponentsToTwoDigits() {
        assertEquals("2时04分05秒", detailRuntimeLabel((2 * 3_600L + 4 * 60L + 5) * 10_000_000L))
        assertEquals("4分05秒", detailRuntimeLabel((4 * 60L + 5) * 10_000_000L))
        assertEquals("05秒", detailRuntimeLabel(5 * 10_000_000L))
    }

    @Test
    fun omitsUnknownOrSubSecondRuntime() {
        assertEquals("", detailRuntimeLabel(0))
        assertEquals("", detailRuntimeLabel(-10_000_000L))
        assertEquals("", detailRuntimeLabel(9_999_999L))
    }
}
