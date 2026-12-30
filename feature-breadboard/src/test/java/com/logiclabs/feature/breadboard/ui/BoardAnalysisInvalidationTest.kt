package com.logiclabs.feature.breadboard.ui

import com.logiclabs.core.circuit.*
import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class BoardAnalysisInvalidationTest {
    private val circuit = CircuitModel(emptyList(), emptyList(), emptyList(), null)

    @Test fun boardEditCancelsPreparationAndPreventsLatePublicationOrOverlap() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val cleaning = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = object : SimulationEngine {
            override val capabilities = SimulationCapabilities(setOf(AnalysisKind.OPERATING_POINT))
            override val isAvailable = true
            override suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest): SimulationResult {
                entered.complete(Unit)
                try { awaitCancellation() } finally { withContext(NonCancellable) {
                    cleaning.complete(Unit)
                    release.await()
                } }
            }
        }
        val controller = SimulationController(this, listOf(engine))
        val preparing = launch { awaitCancellation() }
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint))
        withTimeout(5000) { entered.await() }
        assertTrue(invalidateObsoleteBoardAnalysis(3, 4, controller) { preparing.cancel() })
        withTimeout(5000) { cleaning.await() }
        assertTrue(preparing.isCancelled)
        assertEquals(SimulationStatus.Idle, controller.status.value)
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint))
        release.complete(Unit)
        withTimeout(5000) { controller.invalidate() }
        assertEquals(SimulationStatus.Idle, controller.status.value)
        controller.close()
    }

    @Test fun importedAndUnchangedBoardAnalysesAreNotCancelled() = runBlocking {
        val controller = SimulationController(this, emptyList())
        var cancelled = false
        assertFalse(invalidateObsoleteBoardAnalysis(null, 2, controller) { cancelled = true })
        assertFalse(invalidateObsoleteBoardAnalysis(2, 2, controller) { cancelled = true })
        assertFalse(cancelled)
        controller.close()
    }

    @Test fun localModelChangeCancelsStaleBoardAnalysis() = runBlocking {
        val controller = SimulationController(this, emptyList())
        val initialKey = BoardAnalysisKey.capture(board = BreadboardCircuit(), revision = 1,
            localModels = listOf(CircuitLocalModel("m1", 1, "src", "content")),
            modelBindings = emptyMap(), projectSettings = ProjectSettings())
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint))
        val updatedKey = BoardAnalysisKey.capture(board = BreadboardCircuit(), revision = 2,
            localModels = listOf(CircuitLocalModel("m2", 1, "src2", "content2")),
            modelBindings = emptyMap(), projectSettings = ProjectSettings())
        assertTrue(invalidateObsoleteBoardAnalysis(2, 3, controller) { })
        assertEquals(SimulationStatus.Idle, controller.status.value)
        controller.close()
    }

    @Test fun modelBindingChangeCancelsStaleBoardAnalysis() = runBlocking {
        val controller = SimulationController(this, emptyList())
        val initialKey = BoardAnalysisKey.capture(board = BreadboardCircuit(), revision = 1,
            localModels = emptyList(),
            modelBindings = emptyMap(), projectSettings = ProjectSettings())
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint))
        val updatedKey = BoardAnalysisKey.capture(board = BreadboardCircuit(), revision = 2,
            localModels = emptyList(),
            modelBindings = mapOf("comp1" to com.logiclabs.core.data.persistence.ProjectModelKey("m1", 1)),
            projectSettings = ProjectSettings())
        assertTrue(invalidateObsoleteBoardAnalysis(2, 3, controller) { })
        assertEquals(SimulationStatus.Idle, controller.status.value)
        controller.close()
    }

    @Test fun projectSettingsChangeCancelsStaleBoardAnalysis() = runBlocking {
        val controller = SimulationController(this, emptyList())
        val initialSettings = ProjectSettings(scope = com.logiclabs.core.data.persistence.ProjectScopeSettings())
        val key1 = BoardAnalysisKey.capture(board = BreadboardCircuit(), revision = 1,
            localModels = emptyList(), modelBindings = emptyMap(), projectSettings = initialSettings)
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint))
        val updatedSettings = initialSettings.copy(scope = null)
        val key2 = BoardAnalysisKey.capture(board = BreadboardCircuit(), revision = 2,
            localModels = emptyList(), modelBindings = emptyMap(), projectSettings = updatedSettings)
        assertTrue(invalidateObsoleteBoardAnalysis(2, 3, controller) { })
        assertEquals(SimulationStatus.Idle, controller.status.value)
        controller.close()
    }

    @Test fun boardKeyTracksInputsWithoutInvalidatingForClockOutput() {
        val board = BreadboardCircuit()
        val original = BoardAnalysisKey.capture(board, 7)
        board.clockState = !board.clockState
        assertEquals(original, BoardAnalysisKey.capture(board, 7))
        board.clockRunning = false
        val stopped = BoardAnalysisKey.capture(board, 7)
        board.clockState = !board.clockState
        assertNotEquals(stopped, BoardAnalysisKey.capture(board, 7))
        board.switches[0] = true
        val switched = BoardAnalysisKey.capture(board, 7)
        assertNotEquals(original, switched)
        board.masterPower = false
        assertNotEquals(switched, BoardAnalysisKey.capture(board, 7))
        assertNotEquals(original, BoardAnalysisKey.capture(BreadboardCircuit(), 8))
    }

}
