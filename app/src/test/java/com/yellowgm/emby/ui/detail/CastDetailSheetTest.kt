package com.yellowgm.emby.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastDetailSheetTest {
    @Test
    fun mapsCommonDlnaContainersToReceiverMimeTypes() {
        assertEquals("video/mp4", dlnaMimeType("MP4"))
        assertEquals("video/x-matroska", dlnaMimeType("matroska"))
        assertEquals("video/mp2t", dlnaMimeType("m2ts"))
        assertEquals("video/webm", dlnaMimeType("webm"))
    }

    @Test
    fun rejectsUnknownContainerInsteadOfSendingMisleadingMpegMime() {
        assertNull(dlnaMimeType(null))
        assertNull(dlnaMimeType("iso"))
    }

    @Test
    fun offersLocalRecoveryWhenReceiverStartedButResumeSeekFailed() {
        assertEquals(true, shouldOfferLocalCastRecovery(castFailed = true, sourceAvailable = true))
        assertEquals(false, shouldOfferLocalCastRecovery(castFailed = true, sourceAvailable = false))
        assertEquals(false, shouldOfferLocalCastRecovery(castFailed = false, sourceAvailable = true))
    }
}
