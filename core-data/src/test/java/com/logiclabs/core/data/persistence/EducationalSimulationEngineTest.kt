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

    @Test fun `rejects digital chips and non-integer or oversized step counts`() = runBlocking {
        val chipBoard = BreadboardCircuit().apply { addChip("7400", 1, 10, id = "gate") }
        val chipModel = LegacyProjectMigration.migrate(ProjectPersistence.serialize(chipBoard))
        val engine = EducationalSimulationEngine()
        assertEquals(FailureKind.NOT_SUPPORTED, (engine.analyze(chipModel, AnalysisRequest.Transient(0.001, 0.002, useInitialConditions = true)) as SimulationResult.Failure).kind)
        val model = LegacyProjectMigration.migrate(ProjectPersistence.serialize(BreadboardCircuit()))
        assertEquals(FailureKind.INVALID_INPUT, (engine.analyze(model, AnalysisRequest.Transient(0.0, 1.0, useInitialConditions = true)) as SimulationResult.Failure).kind)
        assertEquals(FailureKind.INVALID_INPUT, (engine.analyze(model, AnalysisRequest.Transient(0.3, 1.0, useInitialConditions = true)) as SimulationResult.Failure).kind)
        assertEquals(FailureKind.LIMIT, (engine.analyze(model, AnalysisRequest.Transient(0.001, 2.0, useInitialConditions = true)) as SimulationResult.Failure).kind)
    }
}
