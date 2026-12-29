package com.logiclabs.feature.tools.oscilloscope

import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import org.junit.Assert.*
import org.junit.Test

class ScopeAcquisitionTest {
    @Test fun probeChangesClearOnlyAffectedChannelAndIntervalClearsBoth() {
        val board = BreadboardCircuit()
        board.probe1Socket = 1
        board.probe2Socket = 2
        board.scopeCh1.sample(3f)
        board.scopeCh2.sample(4f)
        assertFalse(updateScopeAcquisition(board, 1, 2, false))
        assertTrue(updateScopeAcquisition(board, 3, 2, false))
        assertEquals(0L, board.scopeCh1.totalSamples)
        assertEquals(1L, board.scopeCh2.totalSamples)
        assertEquals(4f, board.scopeCh2.latestSample(), 0f)
        board.scopeCh1.sample(5f)
        assertTrue(updateScopeAcquisition(board, 3, 2, true))
        assertEquals(0L, board.scopeCh1.totalSamples)
        assertEquals(0L, board.scopeCh2.totalSamples)
        board.scopeCh1.sample(2f)
        board.scopeCh2.sample(3f)
        assertTrue(updateScopeAcquisition(board, 3, 2, false, circuitChanged = true))
        assertEquals(0L, board.scopeCh1.totalSamples)
        assertEquals(0L, board.scopeCh2.totalSamples)
    }
    @Test fun staleChannelIsHiddenUntilItsInputsAreApplied() {
        assertFalse(scopeChannelReady(false, 1, 1))
        assertFalse(scopeChannelReady(true, 1, 2))
        assertTrue(scopeChannelReady(true, 2, 2))
        assertTrue(scopeChannelReady(true, null, null))
    }

    @Test fun backgroundStopsSamplingWithoutChangingProbeSelections() {
        val settings = ScopeSettings(running = true, probe1Socket = 1, probe2Socket = 2)
        stopScopeAcquisition(settings)
        assertFalse(settings.running)
        assertEquals(1, settings.probe1Socket)
        assertEquals(2, settings.probe2Socket)
    }

}
