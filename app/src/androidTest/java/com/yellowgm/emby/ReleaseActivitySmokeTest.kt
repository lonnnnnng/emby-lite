package com.yellowgm.emby

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Test

/** long：正式变体在目标真机上至少完成一次 Activity 冷启动，尽早捕获 Release DEX 的加载错误。 */
class ReleaseActivitySmokeTest {
    @Test
    fun mainActivityStartsWithoutFinishing() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val activity = instrumentation.startActivitySync(intent)
        try {
            assertFalse("MainActivity 启动后立即结束", activity.isFinishing)
        } finally {
            activity.finish()
        }
    }
}
