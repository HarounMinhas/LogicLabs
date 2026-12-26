package com.logiclabs.core.circuit

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class SimulationControllerTest {
    private val circuit = CircuitModel(emptyList(), emptyList(), emptyList(), null)

    private fun engine(available: Boolean = true, run: suspend () -> SimulationResult) =
        object : SimulationEngine {
            override val capabilities = SimulationCapabilities(setOf(AnalysisKind.OPERATING_POINT))
            override val isAvailable = available
            override suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest) = run()
        }

    @Test fun unsupportedAndUnavailableAreDistinct() = runBlocking {
        val controller = SimulationController(this, listOf(engine(false) { error("must not run") }))
        assertFalse(controller.start(circuit, AnalysisRequest.Transient(0.1, 1.0)))
        fun failure() = (controller.status.value as SimulationStatus.Finished).result as SimulationResult.Failure
        assertEquals(FailureKind.NOT_SUPPORTED, failure().kind)
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint))
        assertEquals(FailureKind.NOT_AVAILABLE, failure().kind)
    }

    @Test fun explicitSelectionNeverFallsBackAndAmbiguityRequiresSelection() = runBlocking {
        val firstResult = SimulationResult.Success(listOf(SignalVector("first", doubleArrayOf(1.0))))
        val first = engine { firstResult }
        val unavailable = engine(false) { error("must not run") }
        val controller = SimulationController(this, listOf(first, unavailable))
        fun failure() = (controller.status.value as SimulationStatus.Finished).result as SimulationResult.Failure
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint))
        assertEquals(FailureKind.NOT_SUPPORTED, failure().kind)
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint, unavailable))
        assertEquals(FailureKind.NOT_AVAILABLE, failure().kind)
        assertFalse(controller.start(circuit, AnalysisRequest.Transient(0.1, 1.0), first))
        assertEquals(FailureKind.NOT_SUPPORTED, failure().kind)
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint, engine { error("unregistered") }))
        assertEquals(FailureKind.NOT_SUPPORTED, failure().kind)
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint, first))
        val finished = withTimeout(5000) { controller.status.first { it is SimulationStatus.Finished } }
        assertEquals(SimulationStatus.Finished(firstResult), finished)
    }

    @Test fun cancellationWaitsForCleanupAndInvalidatesResult() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val cleaned = CompletableDeferred<Unit>()
        val controller = SimulationController(this, listOf(engine {
            entered.complete(Unit)
            try { awaitCancellation() } finally { cleaned.complete(Unit) }
        }))
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint))
        withTimeout(5000) { entered.await() }
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint))
        withTimeout(5000) { controller.invalidate() }
        assertTrue(cleaned.isCompleted)
        assertEquals(SimulationStatus.Idle, controller.status.value)
    }

    @Test fun finishedResultCanBeInvalidated() = runBlocking {
        val success = SimulationResult.Success(emptyList())
        val controller = SimulationController(this, listOf(engine { success }))
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint))
        val finished = withTimeout(5000) { controller.status.first { it is SimulationStatus.Finished } }
        assertEquals(SimulationStatus.Finished(success), finished)
        controller.invalidate()
        assertEquals(SimulationStatus.Idle, controller.status.value)
    }

    @Test fun invalidationClearsImmediatelyAndSuppressesLateCancellation() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val cleanupStarted = CompletableDeferred<Unit>()
        val releaseCleanup = CompletableDeferred<Unit>()
        val controller = SimulationController(this, listOf(engine {
            entered.complete(Unit)
            try { awaitCancellation() } finally {
                withContext(NonCancellable) {
                    cleanupStarted.complete(Unit)
                    releaseCleanup.await()
                }
            }
        }))
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint))
        withTimeout(5000) { entered.await() }
        val invalidation = launch { controller.invalidate() }
        withTimeout(5000) { cleanupStarted.await() }
        assertEquals(SimulationStatus.Idle, controller.status.value)
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint))
        releaseCleanup.complete(Unit)
        withTimeout(5000) { invalidation.join() }
        assertEquals(SimulationStatus.Idle, controller.status.value)
    }

    @Test fun closeWaitsForCleanupAndPermanentlyRejectsStarts() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val cleaned = CompletableDeferred<Unit>()
        val controller = SimulationController(this, listOf(engine {
            entered.complete(Unit)
            try { awaitCancellation() } finally { cleaned.complete(Unit) }
        }))
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint))
        withTimeout(5000) { entered.await() }
        withTimeout(5000) { controller.close() }
        assertTrue(cleaned.isCompleted)
        assertEquals(SimulationStatus.Idle, controller.status.value)
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint))
        controller.close()
    }

    @Test fun requestCloseRejectsImmediatelyAndCloseJoinsCleanup() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val cleaned = CompletableDeferred<Unit>()
        val controller = SimulationController(this, listOf(engine {
            entered.complete(Unit)
            try { awaitCancellation() } finally { cleaned.complete(Unit) }
        }))
        assertTrue(controller.start(circuit, AnalysisRequest.OperatingPoint))
        withTimeout(5000) { entered.await() }
        controller.requestClose()
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint))
        withTimeout(5000) { controller.close() }
        assertTrue(cleaned.isCompleted)
        assertEquals(SimulationStatus.Idle, controller.status.value)
    }

    @Test fun refusesAlreadyCancelledScope() = runBlocking {
        val scope = CoroutineScope(Job())
        scope.cancel()
        val controller = SimulationController(scope, listOf(engine { error("must not run") }))
        assertFalse(controller.start(circuit, AnalysisRequest.OperatingPoint))
        assertEquals(SimulationStatus.Idle, controller.status.value)
    }
}
