package com.logiclabs.feature.breadboard.ui

import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.bridge.model.SimulationMode

/** Values consumed by the snapshot mapping in addition to the editor's project revision. */
internal data class BoardAnalysisKey(
    val projectRevision: Int,
    val masterPower: Boolean,
    val switches: List<Boolean>,
    val clockFrequencyHz: Double,
    val clockRunning: Boolean,
    val stoppedClockHigh: Boolean,
    val pulserA: Boolean,
    val pulserB: Boolean,
    val simulationMode: SimulationMode
) {
    companion object {
        fun capture(board: BreadboardCircuit, revision: Int) = BoardAnalysisKey(
            revision, board.masterPower, board.switches.toList(), board.clockFrequencyHz,
            board.clockRunning, !board.clockRunning && board.clockState, board.pulserAPressed, board.pulserBPressed, board.simulationMode
        )
    }
}
