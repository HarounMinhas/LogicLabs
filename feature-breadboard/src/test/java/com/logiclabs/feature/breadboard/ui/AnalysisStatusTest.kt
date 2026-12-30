package com.logiclabs.feature.breadboard.ui

import com.logiclabs.core.circuit.*
import com.logiclabs.core.bridge.model.SimulationMode
import org.junit.Assert.*
import org.junit.Test

class AnalysisStatusTest {
    @Test fun failureTitlesAreDistinctAndRetainTheRemedy() {
        val messages = FailureKind.entries.map {
            SimulationResult.Failure(it, "detail").displayMessage()
        }
        assertEquals(FailureKind.entries.size, messages.toSet().size)
        assertTrue(messages.all { it.endsWith(" — detail") })
        assertTrue("Solver error — detail" in messages)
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
    @Test fun preparationErrorsDistinguishInputFromEngineAndPreserveCancellation() {
        assertEquals(FailureKind.INVALID_INPUT, preparationFailure(NumberFormatException("bad number")).kind)
        assertEquals(FailureKind.ENGINE_ERROR, preparationFailure(IllegalStateException("unexpected")).kind)
        assertEquals(FailureKind.LIMIT, preparationFailure(AnalysisLimitException("too many steps")).kind)
        try {
            preparationFailure(kotlinx.coroutines.CancellationException("cancelled"))
            fail("cancellation must propagate")
        } catch (_: kotlinx.coroutines.CancellationException) { }
    }

    @Test fun engineMetadataFailuresRemainTypedAndRecoverable() {
        var fail = true
        var failAvailability = true
        val engine = object : SimulationEngine {
            override val capabilities: SimulationCapabilities get() {
                if (fail) throw UnsatisfiedLinkError("missing symbol")
                return SimulationCapabilities(setOf(AnalysisKind.OPERATING_POINT))
            }
            override val isAvailable: Boolean get() {
                if (failAvailability) throw IllegalStateException("availability failed")
                return true
            }
            override suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest) = SimulationResult.Success(emptyList())
        }
        assertEquals(FailureKind.ENGINE_ERROR, readEngineUiState(engine).failure?.kind)
        assertFalse(readEngineUiState(engine).available)
        fail = false
        assertEquals(FailureKind.ENGINE_ERROR, readEngineUiState(engine).failure?.kind)
        failAvailability = false
        assertTrue(readEngineUiState(engine).available)
        assertNull(readEngineUiState(engine).failure)
    }

    @Test fun pressedMomentaryPulserIsNotSilentlyLostFromSnapshot() {
        validateSnapshotInputs(false, false, false, SimulationMode.IDEAL)
        for ((a, b) in listOf(true to false, false to true, true to true)) {
            try {
                validateSnapshotInputs(a, b, false, SimulationMode.IDEAL)
                fail("pressed pulser must be rejected")
            } catch (e: UnsupportedSnapshotException) {
                assertEquals(FailureKind.NOT_SUPPORTED, preparationFailure(e).kind)
            }
        }
    }

    @Test fun unsupportedLiveClockAndPracticalModeAreNotSilentlyLost() {
        for ((clock, mode) in listOf(true to SimulationMode.IDEAL, false to SimulationMode.PRACTICAL)) {
            try {
                validateSnapshotInputs(false, false, clock, mode)
                fail("unrepresentable input must be rejected")
            } catch (e: UnsupportedSnapshotException) {
                assertEquals(FailureKind.NOT_SUPPORTED, preparationFailure(e).kind)
            }
        }
    }

    @Test fun onlyConnectedUnrepresentableClockIsRejected() {
        assertFalse(snapshotClockUnsupported(false, true, 1.0, true))
        assertTrue(snapshotClockUnsupported(true, true, 1.0, false))
        assertTrue(snapshotClockUnsupported(true, false, 1.0, true))
        assertFalse(snapshotClockUnsupported(true, false, 1.0, false))
    }

}
