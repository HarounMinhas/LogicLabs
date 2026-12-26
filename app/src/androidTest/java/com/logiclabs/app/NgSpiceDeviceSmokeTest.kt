package com.logiclabs.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.logiclabs.core.circuit.AnalysisRequest
import com.logiclabs.core.circuit.CircuitModel
import com.logiclabs.core.circuit.ComponentInstance
import com.logiclabs.core.circuit.ElectricalNode
import com.logiclabs.core.circuit.SimulationResult
import com.logiclabs.core.spice.NgSpiceEngine
import com.logiclabs.core.spice.IsolatedSpiceEngine
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs against the actual Android packaged JNI and shared engine, never a fake. */
@RunWith(AndroidJUnit4::class)
class NgSpiceDeviceSmokeTest {
    @Test fun androidNativeOhmsLawAndRc() = runBlocking {
        verifyEngine(NgSpiceEngine())
    }

    @Test fun installedWorkerOhmsLawAndRc() = runBlocking {
        verifyEngine(IsolatedSpiceEngine(InstrumentationRegistry.getInstrumentation().targetContext))
    }

    private suspend fun verifyEngine(engine: com.logiclabs.core.circuit.SimulationEngine) {
        assertTrue("This test requires an arm64-v8a/x86_64 APK with native libraries", engine.isAvailable)
        val nodes = listOf("0", "in", "out").map { ElectricalNode(it) }
        fun component(id: String, type: String, reference: String, a: String, b: String, params: Map<String, Double>) =
            ComponentInstance(id, type, reference, mapOf("a" to a, "b" to b), params)
        val voltage = component("v", "voltage", "V1", "in", "0", mapOf("dc" to 5.0))
        val resistor = component("r", "resistor", "R1", "in", "0", mapOf("resistance" to 1000.0))
        val dc = engine.analyze(CircuitModel(nodes, emptyList(), listOf(voltage, resistor), "0"), AnalysisRequest.OperatingPoint)
        assertTrue("DC result: $dc", dc is SimulationResult.Success)
        val point = dc as SimulationResult.Success
        val source = point.componentNames.getValue("v")
        assertEquals(-0.005, point.vectors.single { it.name == "i($source)" }.real.single(), 1e-8)

        val rc = CircuitModel(nodes, emptyList(), listOf(voltage,
            component("r", "resistor", "R1", "in", "out", mapOf("resistance" to 10000.0)),
            component("c", "capacitor", "C1", "out", "0", mapOf("capacitance" to 1e-4))),
            "0")
        val response = engine.analyze(rc, AnalysisRequest.Transient(.005, 1.0, useInitialConditions = true))
        assertTrue("Transient result: $response", response is SimulationResult.Success)
        val curve = response as SimulationResult.Success
        assertEquals(5.0 * (1.0 - kotlin.math.exp(-1.0)),
            curve.vectors.single { it.name == "v(${curve.nodeNames.getValue("out")})" }.real.last(), 0.015)
    }
}
