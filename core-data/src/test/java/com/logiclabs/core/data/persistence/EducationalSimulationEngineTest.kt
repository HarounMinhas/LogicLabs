package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.bridge.topology.AD200Topology
import com.logiclabs.core.circuit.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class EducationalSimulationEngineTest {
    @Test fun `transient returns calculated voltages and explicit approximation`() = runBlocking {
        val board = BreadboardCircuit().apply {
            clockRunning = false
            addBattery(0, 5, 5.0, "battery")
            addResistor(0, 5, 1000, "r")
            addWire(5, AD200Topology.TERM_POWER_GND, id = "ground")
        }
        val circuit = LegacyProjectMigration.migrate(ProjectPersistence.serialize(board))
        val result = EducationalSimulationEngine().analyze(circuit, AnalysisRequest.Transient(0.001, 0.002, useInitialConditions = true)) as SimulationResult.Success
        assertArrayEquals(doubleArrayOf(0.001, 0.002), result.vectors.first { it.name == "time" }.real, 1e-12)
        assertArrayEquals(doubleArrayOf(5.0, 5.0), result.vectors.first { it.name == "socket0" }.real, 1e-6)
        assertTrue(result.diagnostics.any { it.contains("approximation") })
    }

    @Test fun `rejects unsupported request and mismatched step`() = runBlocking {
        val engine = EducationalSimulationEngine()
        val model = LegacyProjectMigration.migrate(ProjectPersistence.serialize(BreadboardCircuit()))
        assertEquals(FailureKind.NOT_SUPPORTED, (engine.analyze(model, AnalysisRequest.OperatingPoint) as SimulationResult.Failure).kind)
        assertEquals(FailureKind.INVALID_INPUT, (engine.analyze(model, AnalysisRequest.Transient(0.1, 1.0, 0.2, true)) as SimulationResult.Failure).kind)
        assertEquals(FailureKind.INVALID_INPUT, (engine.analyze(model, AnalysisRequest.Transient(0.1, 1.0)) as SimulationResult.Failure).kind)
    }
}
