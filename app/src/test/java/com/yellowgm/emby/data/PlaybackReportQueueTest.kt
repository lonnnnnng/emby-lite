package com.yellowgm.emby.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackReportQueueTest {

    @Test
    fun aSlowStartCannotBeOvertakenByProgressOrStop() = runBlocking {
        val events = mutableListOf<String>()
        val startEntered = CompletableDeferred<Unit>()
        val allowStartToFinish = CompletableDeferred<Unit>()
        val stopFinished = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val queue = PlaybackReportQueue(scope) { event ->
                when (event) {
                    is PlaybackReportEvent.Start -> {
                        events += "start-begin"
                        startEntered.complete(Unit)
                        allowStartToFinish.await()
                        events += "start-end"
                    }
                    is PlaybackReportEvent.Progress -> events += "progress"
                    is PlaybackReportEvent.Finish -> {
                        events += "stop:${event.reportStop}"
                        stopFinished.complete(Unit)
                    }
                }
            }

            queue.start(100)
            startEntered.await()
            queue.progress(200, paused = false)
            queue.finish(300, reportStop = true)
            queue.progress(400, paused = false)
            allowStartToFinish.complete(Unit)
            withTimeout(2_000) { stopFinished.await() }

            assertEquals(listOf("start-begin", "start-end", "progress", "stop:true"), events)
        } finally {
            scope.cancel()
        }
    }
}
