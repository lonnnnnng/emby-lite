package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.data.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHandleTest {

    @Test
    fun finishReportsExactlyOnceWithTheOwningSessionAndPlan() {
        val session = session("account-a")
        val plan = plan("play-session-a")
        val finalized = mutableListOf<List<Any>>()
        val handle = PlaybackHandle(1, session, plan) { owner, ownedPlan, position, reportStop ->
            finalized += listOf(owner, ownedPlan, position, reportStop)
        }

        assertTrue(handle.reportStarted(10_000))
        assertFalse(handle.reportStarted(11_000))
        assertTrue(handle.finish(12_345))
        assertFalse(handle.finish(99_999))

        assertEquals(listOf(listOf(session, plan, 12_345L, true)), finalized)
    }

    @Test
    fun sameUrlAttemptsRetainIndependentCleanupOwnership() {
        val first = plan("first-session")
        val second = plan("second-session")
        val finalized = mutableListOf<PlaybackPlan>()
        val firstHandle = PlaybackHandle(1, session("a"), first) { _, owned, _, _ -> finalized += owned }
        val secondHandle = PlaybackHandle(2, session("b"), second) { _, owned, _, _ -> finalized += owned }

        assertEquals(first.url, second.url)
        firstHandle.finish(1_000)

        assertEquals(listOf(first), finalized)
        assertFalse(secondHandle.isFinished)
    }

    @Test
    fun transferredStreamIsNotStoppedWhenTheLocalPlayerLeaves() {
        val finalized = mutableListOf<PlaybackPlan>()
        val handle = PlaybackHandle(1, session("external"), plan("external-session")) { _, owned, _, _ ->
            finalized += owned
        }

        assertTrue(handle.transferOwnership())
        assertFalse(handle.finish(5_000))
        assertTrue(finalized.isEmpty())
    }

    @Test
    fun discardedUnadoptedPlanRequestsCleanupWithoutReportingStop() {
        var reportStop = true
        val handle = PlaybackHandle(3, session("discarded"), plan("discarded-session")) { _, _, _, shouldReportStop ->
            reportStop = shouldReportStop
        }

        assertTrue(handle.discard())

        assertFalse(reportStop)
        assertFalse(handle.finish(1_000))
    }

    @Test
    fun closingBeforeReadyCleansResourcesWithoutReportingStop() {
        var reportStop = true
        val handle = PlaybackHandle(4, plan("not-ready"), session("not-ready"),
            onFinish = { _, shouldReportStop -> reportStop = shouldReportStop })

        assertFalse(handle.reportProgress(500, paused = false))
        assertTrue(handle.finish(500))

        assertFalse(reportStop)
        assertFalse(handle.reportStarted(600))
    }

    @Test
    fun activeHandleQueuesStartProgressAndStopInOrderAndRejectsLateProgress() {
        val events = mutableListOf<String>()
        val handle = PlaybackHandle(
            id = 5,
            plan = plan("ordered"),
            session = session("ordered"),
            onFinish = { position, reportStop -> events += "stop:$position:$reportStop" },
            onStarted = { position -> events += "start:$position" },
            onProgress = { position, _ -> events += "progress:$position" },
        )

        assertTrue(handle.reportStarted(100))
        assertTrue(handle.reportProgress(200, paused = false))
        assertTrue(handle.finish(300))
        assertFalse(handle.reportProgress(400, paused = false))
        assertEquals(listOf("start:100", "progress:200", "stop:300:true"), events)
    }

    private fun session(account: String) = Session(
        serverUrl = "https://$account.example",
        userId = "user-$account",
        userName = account,
        token = "token-$account",
        deviceId = "device-$account",
    )

    private fun plan(playSessionId: String) = PlaybackPlan(
        itemId = "item",
        title = "Example",
        url = "https://media.example/video?api_key=secret",
        isHls = false,
        transcode = true,
        mediaSourceId = "source-$playSessionId",
        playSessionId = playSessionId,
        startPositionMs = 0,
        durationMs = 100_000,
        videoLabel = null,
    )
}
