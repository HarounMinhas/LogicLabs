package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.bridge.model.WireColor
import com.logiclabs.core.circuit.CircuitModel

/** Creates a fresh, unstepped board only when the shared model is exactly representable. */
object Ad200SimulationMapping {
    fun createBoard(model: CircuitModel): BreadboardCircuit {
        val project = LegacyProjectMigration.exportLegacy(model)
        // The legacy loader pads switch arrays and substitutes unknown wire colours.
        // Neither transformation is acceptable at the simulation boundary.
        require(project.switches.size == 8) { "Simulation requires eight console switches" }
        require(project.wires.all { wire -> WireColor.entries.any { it.name == wire.colorName } }) {
            "Unsupported wire colour"
        }
        val board = BreadboardCircuit()
        ProjectPersistence.deserialize(project, board, initializeSimulation = false)
        val actual = ProjectPersistence.serialize(board, project.title, project.activeLabId)
        require(actual.chips == project.chips && actual.wires == project.wires &&
            actual.components == project.components && actual.switches == project.switches &&
            actual.masterPower == project.masterPower && actual.clockFrequencyHz == project.clockFrequencyHz &&
            actual.clockRunning == project.clockRunning) { "Board conversion would lose simulation data" }
        return board
    }
}
