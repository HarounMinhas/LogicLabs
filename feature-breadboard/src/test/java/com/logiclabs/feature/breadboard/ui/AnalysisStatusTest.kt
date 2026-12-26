package com.logiclabs.feature.breadboard.ui

import com.logiclabs.core.circuit.*
import org.junit.Assert.*
import org.junit.Test

class AnalysisStatusTest {
    @Test fun failureTitlesAreDistinctAndRetainTheRemedy() {
        val messages = FailureKind.entries.map {
            SimulationResult.Failure(it, "detail").displayMessage()
        }
        assertEquals(FailureKind.entries.size, messages.toSet().size)
        assertTrue(messages.all { it.endsWith(" — detail") })
        assertTrue("Native solver error — detail" in messages)
        assertTrue("Solver unavailable — detail" in messages)
        assertTrue("Solver did not converge — detail" in messages)
        assertTrue("Resource limit reached — detail" in messages)
    }

    @Test fun progressUsesElapsedTimeOnlyWhileRunning() {
        assertEquals("Preparing analysis", analysisProgress(SimulationStatus.Idle, 0))
        assertEquals("Running analysis · 3 s elapsed", analysisProgress(SimulationStatus.Running, 3))
        val failure = SimulationResult.Failure(FailureKind.CANCELLED, "Analysis cancelled")
        assertEquals("Finishing analysis", analysisProgress(SimulationStatus.Finished(failure), 3))
        assertEquals("Analysis cancelled", failure.displayMessage())
    }
}
