package com.yellowgm.emby.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerNoticeTest {
    @Test
    fun showsOnlyNonEmptyVisibleNotices() {
        // long：正常开播以空提示代表无提示，锁定面板期间的旧提示也不能挡住画面。
        assertFalse(shouldShowPlayerNotice("", true))
        assertFalse(shouldShowPlayerNotice("轨道已切换", false))
        assertTrue(shouldShowPlayerNotice("轨道已切换", true))
    }
}
