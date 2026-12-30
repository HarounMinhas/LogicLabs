package com.logiclabs.feature.instruments.ui

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ClockLifecycleTest {
    @Test fun noTickIsPublishedAfterOwnerStops() = runBlocking {
        var started = true
        var ticks = 0
        val first = CompletableDeferred<Unit>()
        val job = launch { runClockTicks(20, { started }) { ticks++; first.complete(Unit) } }
        withTimeout(5000) { first.await() }
        started = false
        withTimeout(5000) { job.join() }
        assertEquals(1, ticks)
    }
}
