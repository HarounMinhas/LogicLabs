package com.logiclabs.feature.breadboard.ui

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class SnapshotDebouncerTest {
    @Test fun burstCoalescesAndCancelPreventsExecution() = runBlocking {
        val debouncer = SnapshotDebouncer(this, 30)
        val calls = mutableListOf<Int>()
        debouncer.schedule { calls.add(1) }
        val completed = CompletableDeferred<Unit>()
        debouncer.schedule { calls.add(2); completed.complete(Unit) }
        withTimeout(5000) { completed.await() }
        assertEquals(listOf(2), calls)
        debouncer.schedule { calls.add(3) }
        debouncer.cancel()
        delay(100)
        assertEquals(listOf(2), calls)
    }
}
