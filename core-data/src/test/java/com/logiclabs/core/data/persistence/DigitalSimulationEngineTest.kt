package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.bridge.topology.AD200Topology
import com.logiclabs.core.circuit.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class DigitalSimulationEngineTest {
    @Test fun `preserves high and floating levels as distinct codes`() = runBlocking {
        val board = BreadboardCircuit().apply {
            clockRunning = false
            switches[0] = true
            addWire(0, AD200Topology.TERM_SW0, id = "switch")
            addWire(5, 10, id = "floating")
        }
        val model = LegacyProjectMigration.migrate(ProjectPersistence.serialize(board))
        val result = DigitalSimulationEngine().analyze(model, AnalysisRequest.DigitalSteps(2)) as SimulationResult.Success
        assertArrayEquals(doubleArrayOf(1.0, 1.0), result.vectors.first { it.name == "socket0" }.real, 0.0)
        assertArrayEquals(doubleArrayOf(2.0, 2.0), result.vectors.first { it.name == "socket5" }.real, 0.0)
    }

    @Test fun `evaluates a powered NAND gate`() = runBlocking {
        val board = BreadboardCircuit().apply {
            clockRunning = false
            val chip = addChip("7400", 1, 10, id = "gate")
            addWire(chip.getPinSocket(14), AD200Topology.TERM_POWER_VCC, id = "power")
            addWire(chip.getPinSocket(7), AD200Topology.TERM_POWER_GND, id = "ground")
            addWire(chip.getPinSocket(1), AD200Topology.TERM_SW0, id = "in1")
            addWire(chip.getPinSocket(2), AD200Topology.TERM_SW1, id = "in2")
        }
        val output = board.placedChips.single().getPinSocket(3)
        val model = LegacyProjectMigration.migrate(ProjectPersistence.serialize(board))
        val result = DigitalSimulationEngine().analyze(model, AnalysisRequest.DigitalSteps(1)) as SimulationResult.Success
        assertArrayEquals(doubleArrayOf(1.0), result.vectors.first { it.name == "socket$output" }.real, 0.0)
    }

    @Test fun `controller routes discrete request to registered digital engine`() = runBlocking {
        val board = BreadboardCircuit().apply { clockRunning = false; addWire(0, AD200Topology.TERM_SW0, id = "w") }
        val model = LegacyProjectMigration.migrate(ProjectPersistence.serialize(board))
        val digital = DigitalSimulationEngine()
        val educational = EducationalSimulationEngine()
        assertEquals(setOf(AnalysisKind.DIGITAL_STEPS), digital.capabilities.analyses)
        assertEquals(setOf(AnalysisKind.TRANSIENT), educational.capabilities.analyses)
        val controller = SimulationController(this, listOf(educational, digital))
        assertTrue(controller.start(model, AnalysisRequest.DigitalSteps(1)))
        val finished = withTimeout(5000) { controller.status.first { it is SimulationStatus.Finished } } as SimulationStatus.Finished
        assertTrue(finished.result is SimulationResult.Success)
        controller.close()
    }

    @Test fun `explicit selection never substitutes another engine or mutates the live board`() = runBlocking {
        val board = BreadboardCircuit().apply {
            clockRunning = false
            switches[0] = true
            addWire(0, AD200Topology.TERM_SW0, id = "w")
        }
        val before = ProjectPersistence.serialize(board)
        val model = LegacyProjectMigration.migrate(before)
        val digital = DigitalSimulationEngine()
        val educational = EducationalSimulationEngine()
        val controller = SimulationController(this, listOf(digital, educational))
        assertFalse(controller.start(model, AnalysisRequest.DigitalSteps(1), educational))
        val failure = (controller.status.value as SimulationStatus.Finished).result as SimulationResult.Failure
        assertEquals(FailureKind.NOT_SUPPORTED, failure.kind)
        assertTrue(controller.start(model, AnalysisRequest.DigitalSteps(1), digital))
        val result = (withTimeout(5000) { controller.status.first { it is SimulationStatus.Finished } } as SimulationStatus.Finished).result
        assertTrue(result is SimulationResult.Success)
        assertEquals(before, ProjectPersistence.serialize(board).copy(timestampMillis = before.timestampMillis))
        controller.close()
    }

    @Test fun `distinguishes invalid tick counts from resource limits`() = runBlocking {
        val engine = DigitalSimulationEngine()
        val model = LegacyProjectMigration.migrate(ProjectPersistence.serialize(BreadboardCircuit()))
        for (ticks in listOf(Int.MIN_VALUE, -1, 0)) {
            assertEquals(FailureKind.INVALID_INPUT, (engine.analyze(model, AnalysisRequest.DigitalSteps(ticks)) as SimulationResult.Failure).kind)
        }
        assertEquals(FailureKind.LIMIT, (engine.analyze(model, AnalysisRequest.DigitalSteps(1001)) as SimulationResult.Failure).kind)
    }

    @Test fun `rejects unsupported request kind`() = runBlocking {
        val engine = DigitalSimulationEngine()
        val model = LegacyProjectMigration.migrate(ProjectPersistence.serialize(BreadboardCircuit()))
        assertEquals(FailureKind.NOT_SUPPORTED, (engine.analyze(model, AnalysisRequest.Transient(0.001, 0.002, useInitialConditions = true)) as SimulationResult.Failure).kind)
    }

    @Test fun `controller routes transient request to registered educational engine`() = runBlocking {
        val board = BreadboardCircuit().apply {
            clockRunning = false
            addBattery(0, 5, 5.0, "battery")
            addResistor(0, 5, 1000, "r")
            addWire(5, AD200Topology.TERM_POWER_GND, id = "ground")
        }
        val model = LegacyProjectMigration.migrate(ProjectPersistence.serialize(board))
        val digital = DigitalSimulationEngine()
        val educational = EducationalSimulationEngine()
        val controller = SimulationController(this, listOf(digital, educational))
        assertTrue(controller.start(model, AnalysisRequest.Transient(0.001, 0.002, useInitialConditions = true)))
        val finished = withTimeout(5000) { controller.status.first { it is SimulationStatus.Finished } } as SimulationStatus.Finished
        assertTrue(finished.result is SimulationResult.Success)
        val router = SimulationController(this, listOf(digital, educational))
        assertFalse(router.start(model, AnalysisRequest.OperatingPoint))
        val failure = (router.status.value as SimulationStatus.Finished).result as SimulationResult.Failure
        assertEquals(FailureKind.NOT_SUPPORTED, failure.kind)
        controller.close()
        router.close()
    }

    @Test fun `rejects timed clock and analog components`() = runBlocking {
        val engine = DigitalSimulationEngine()
        val board = BreadboardCircuit()
        val running = LegacyProjectMigration.migrate(ProjectPersistence.serialize(board))
        assertEquals(FailureKind.NOT_SUPPORTED, (engine.analyze(running, AnalysisRequest.DigitalSteps(1)) as SimulationResult.Failure).kind)
        board.clockRunning = false
        board.addResistor(0, 5, 1000, "r")
        val analog = LegacyProjectMigration.migrate(ProjectPersistence.serialize(board))
        assertEquals(FailureKind.NOT_SUPPORTED, (engine.analyze(analog, AnalysisRequest.DigitalSteps(1)) as SimulationResult.Failure).kind)
    }
}
