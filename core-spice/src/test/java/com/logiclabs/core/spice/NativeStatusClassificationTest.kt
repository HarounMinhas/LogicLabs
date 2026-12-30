package com.logiclabs.core.spice

import com.logiclabs.core.circuit.*
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeStatusClassificationTest {
    @Test fun unsupportedAnalysisIsReportedBeforeUnavailableNativeEngine() = runBlocking {
        val circuit = CircuitModel(emptyList(), emptyList(), emptyList(), null)
        val request = AnalysisRequest.DigitalSteps(1)
        val engines = listOf(NgSpiceEngine(), IsolatedSpiceEngine(File("missing-worker"), File(".")))
        engines.forEach { engine ->
            assertEquals(FailureKind.NOT_SUPPORTED, (engine.analyze(circuit, request) as SimulationResult.Failure).kind)
        }
    }

    @Test fun distinguishesConvergenceFromOtherNativeErrors() {
        assertEquals(FailureKind.CONVERGENCE, classifyNativeStatus(2, "Error: timestep too small").kind)
        assertEquals(FailureKind.CONVERGENCE, classifyNativeStatus(2, "NO CONVERGENCE").kind)
        assertEquals(FailureKind.ENGINE_ERROR, classifyNativeStatus(2, "Error on line 3").kind)
        assertEquals(FailureKind.ENGINE_ERROR, classifyNativeStatus(2, "").kind)
    }

    @Test fun killedWorkerDoesNotClaimAResourceLimit() {
        val failure = workerKilled()
        assertEquals(FailureKind.ENGINE_ERROR, failure.kind)
        org.junit.Assert.assertTrue(failure.message.contains("possible cause"))
    }

    @Test fun distinguishesCancellationLimitsAndUnexpectedStates() {
        assertEquals(FailureKind.CANCELLED, classifyNativeStatus(4, "stopped").kind)
        assertEquals(FailureKind.LIMIT, classifyNativeStatus(3, "limit").kind)
        assertEquals(FailureKind.ENGINE_ERROR, classifyNativeStatus(5, "idle").kind)
        assertEquals(FailureKind.ENGINE_ERROR, classifyNativeStatus(99, "unknown").kind)
    }
}
