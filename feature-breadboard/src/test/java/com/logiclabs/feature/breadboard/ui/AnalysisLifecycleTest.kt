package com.logiclabs.feature.breadboard.ui

import com.logiclabs.core.circuit.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class AnalysisLifecycleTest {
    @Test fun backgroundCancelsPendingAndWaitsForEngineCleanupBeforeRestart() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val cleaning = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val engine = object : SimulationEngine {
            override val capabilities = SimulationCapabilities(setOf(AnalysisKind.OPERATING_POINT))
            override val isAvailable = true
            override suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest): SimulationResult {
                entered.complete(Unit)
                try { awaitCancellation() } finally { withContext(NonCancellable) { cleaning.complete(Unit); release.await() } }
            }
        }
        val controller = SimulationController(this, listOf(engine))
        val circuit = CircuitModel(emptyList(), emptyList(), emptyList(), null)
        val preparation = launch { awaitCancellation() }
        var pendingCancelled = false
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint))
        withTimeout(5000) { entered.await() }
        stopAnalysis(controller, preparation) { pendingCancelled = true }
        withTimeout(5000) { cleaning.await() }
        assertTrue(pendingCancelled)
        assertTrue(preparation.isCancelled)
        assertEquals(SimulationStatus.Idle, controller.status.value)
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint))
        release.complete(Unit)
        withTimeout(5000) { controller.invalidate() }
        controller.close()
    }
}
