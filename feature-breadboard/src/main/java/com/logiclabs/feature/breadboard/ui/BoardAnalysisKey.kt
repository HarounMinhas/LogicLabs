package com.logiclabs.feature.breadboard.ui

import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.bridge.model.SimulationMode
import com.logiclabs.core.circuit.CircuitLocalModel
import com.logiclabs.core.data.persistence.ProjectSettings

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
    val simulationMode: SimulationMode,
    val localModels: List<CircuitLocalModel> = emptyList(),
    val modelBindings: Map<String, String> = emptyMap(),
    val projectSettings: ProjectSettings = ProjectSettings()
) {
    companion object {
        fun capture(board: BreadboardCircuit, revision: Int, localModels: List<CircuitLocalModel> = emptyList(),
            modelBindings: Map<String, String> = emptyMap(), projectSettings: ProjectSettings = ProjectSettings()) = BoardAnalysisKey(
            revision, board.masterPower, board.switches.toList(), board.clockFrequencyHz,
            board.clockRunning, !board.clockRunning && board.clockState, board.pulserAPressed, board.pulserBPressed, board.simulationMode,
            localModels, modelBindings, projectSettings
        )
    }
}
