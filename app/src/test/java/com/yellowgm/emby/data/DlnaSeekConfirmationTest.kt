package com.yellowgm.emby.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaSeekConfirmationTest {
    @Test
    fun acceptsOnlyPositionReadbackWithinFiveSeconds() {
        // long：接收端位置按整秒返回，验证边界容差不会把旧位置或缺失位置误判成跳转成功。
        assertTrue(dlnaPositionMatches(95, 100))
        assertTrue(dlnaPositionMatches(105, 100))
        assertFalse(dlnaPositionMatches(94, 100))
        assertFalse(dlnaPositionMatches(106, 100))
        assertFalse(dlnaPositionMatches(null, 100))
    }
}
