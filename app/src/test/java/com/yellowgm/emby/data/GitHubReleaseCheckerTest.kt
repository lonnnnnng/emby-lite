package com.yellowgm.emby.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseCheckerTest {
    @Test
    fun comparesReleaseTagsAgainstInstalledVersion() {
        assertTrue(isVersionNewer("v1.16.0", "1.15.0-debug"))
        assertTrue(isVersionNewer("1.15.1", "v1.15.0"))
        assertFalse(isVersionNewer("v1.15.0", "1.15.0-debug"))
        assertFalse(isVersionNewer("1.14.9", "1.15.0"))
    }
}
