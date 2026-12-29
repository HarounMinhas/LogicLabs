package com.logiclabs.core.spice

import com.logiclabs.core.circuit.FailureKind
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeStatusClassificationTest {
    @Test fun distinguishesConvergenceFromOtherNativeErrors() {
        assertEquals(FailureKind.CONVERGENCE, classifyNativeStatus(2, "Error: timestep too small").kind)
        assertEquals(FailureKind.CONVERGENCE, classifyNativeStatus(2, "NO CONVERGENCE").kind)
        assertEquals(FailureKind.ENGINE_ERROR, classifyNativeStatus(2, "Error on line 3").kind)
        assertEquals(FailureKind.ENGINE_ERROR, classifyNativeStatus(2, "").kind)
    }

    @Test fun distinguishesCancellationLimitsAndUnexpectedStates() {
        assertEquals(FailureKind.CANCELLED, classifyNativeStatus(4, "stopped").kind)
        assertEquals(FailureKind.LIMIT, classifyNativeStatus(3, "limit").kind)
        assertEquals(FailureKind.ENGINE_ERROR, classifyNativeStatus(5, "idle").kind)
        assertEquals(FailureKind.ENGINE_ERROR, classifyNativeStatus(99, "unknown").kind)
    }
}
