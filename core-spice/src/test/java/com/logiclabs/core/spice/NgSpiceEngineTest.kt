package com.logiclabs.core.spice

import com.logiclabs.core.circuit.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.PI

class NgSpiceEngineTest {
    private val engine = NgSpiceEngine()
    @Before fun requireNative() {
        if (System.getProperty("logiclabs.requireNative") == "true") assertTrue("native library missing", engine.isAvailable)
        else assumeTrue(engine.isAvailable)
    }
    private fun c(type: String, id: String, ref: String, a: String, b: String, vararg p: Pair<String, Double>) =
        ComponentInstance(id, type, ref, mapOf("a" to a, "b" to b), p.toMap())
    private fun divider() = CircuitModel(listOf("g", "in", "out").map(::ElectricalNode), emptyList(), listOf(
        c("voltage", "v", "V1", "in", "g", "dc" to 10.0, "ac" to 1.0),
        c("resistor", "r1", "R1", "in", "out"),
        c("resistor", "r2", "R2", "out", "g")
    ), "g")
    private fun rc() = CircuitModel(listOf("g", "in", "out").map(::ElectricalNode), emptyList(), listOf(
        c("voltage", "v", "V1", "in", "g", "dc" to 5.0, "ac" to 1.0),
        c("resistor", "r", "R1", "in", "out", "resistance" to 10000.0),
        c("capacitor", "c", "C1", "out", "g", "capacitance" to 100e-6)
    ), "g")

    private suspend fun result(circuit: CircuitModel, request: AnalysisRequest): SimulationResult.Success {
        val res = engine.analyze(circuit, request)
        assertTrue("Expected successful native result: $res", res is SimulationResult.Success)
        return res as SimulationResult.Success
    }
    private fun SimulationResult.Success.signal(name: String) = vectors.single { it.name == name }
    private fun output(circuit: CircuitModel, request: AnalysisRequest) =
        "v(${SpiceNetlistCompiler.compile(circuit, request).nodeNames.getValue("out")})"

    @Test fun dcOperatingPointAndRepeatedSession() = runBlocking {
        repeat(3) {
            val board = divider()
            val request = AnalysisRequest.OperatingPoint
            val res = result(board, request)
            assertEquals(5.0, res.signal(output(board, request)).real.single(), 1e-8)
            val name = SpiceNetlistCompiler.compile(board, request).componentNames.getValue("v")
            assertEquals(-0.005, res.signal("i($name)").real.single(), 1e-8)
        }
    }

    @Test fun rcTransientAtOneTimeConstant() = runBlocking {
        val board = rc()
        val request = AnalysisRequest.Transient(0.005, 1.0, 0.005, true)
        val res = result(board, request)
        assertEquals(1.0, res.signal("time").real.last(), 1e-10)
        assertEquals(5 * (1 - kotlin.math.exp(-1.0)), res.signal(output(board, request)).real.last(), 0.015)
    }

    @Test fun acCutoffAndComplexResults() = runBlocking {
        val board = rc()
        val fc = 1.0 / (2 * PI)
        val request = AnalysisRequest.AcSweep(SweepScale.LINEAR, 3, fc * 0.5, fc * 1.5)
        val res = result(board, request)
        val vector = res.signal(output(board, request))
        val i = res.signal("frequency").real.indices.minBy { kotlin.math.abs(res.signal("frequency").real[it] - fc) }
        assertEquals(1.0 / kotlin.math.sqrt(2.0), hypot(vector.real[i], requireNotNull(vector.imaginary)[i]), .002)
    }

    @Test fun dcSweepEndpoints() = runBlocking {
        val board = divider()
        val request = AnalysisRequest.DcSweep("v", 0.0, 10.0, 2.0)
        val res = result(board, request)
        val values = res.signal(output(board, request)).real
        assertEquals(0.0, values.first(), 1e-8)
        assertEquals(5.0, values.last(), 1e-8)
    }

    @Test fun invalidCircuitNeverReachesNative() = runBlocking {
        val result = engine.analyze(divider().copy(ground = null), AnalysisRequest.OperatingPoint)
        assertEquals(FailureKind.INVALID_INPUT, (result as SimulationResult.Failure).kind)
    }
    @Test fun sampleBudgetAndCleanup() = runBlocking {
        val n = SpiceNetlistCompiler.compile(rc(), AnalysisRequest.Transient(.001, 1.0, useInitialConditions = true))
        kotlinx.coroutines.withContext(NgSpiceEngine.nativeDispatcher) {
        try {
            assertTrue(NativeSpice.start(n.lines.toTypedArray(), 5))
            val deadline = System.nanoTime() + 5_000_000_000L
            while (NativeSpice.status() == 0 && System.nanoTime() < deadline) kotlinx.coroutines.delay(5)
            assertEquals(3, NativeSpice.status())
            assertTrue(NativeSpice.stop())
        } finally { assertTrue(NativeSpice.clear()) }
        }
        val board = divider()
        val r = result(board, AnalysisRequest.OperatingPoint)
        assertEquals(5.0, r.signal(output(board, AnalysisRequest.OperatingPoint)).real.single(), 1e-8)
    }

    @Test fun rlTransientAtOneTimeConstant() = runBlocking {
        val board = CircuitModel(listOf("g", "in", "out").map(::ElectricalNode), emptyList(), listOf(
            c("voltage", "v", "V1", "in", "g", "dc" to 5.0),
            c("resistor", "r", "R1", "in", "out", "resistance" to 100.0),
            c("inductor", "l", "L1", "out", "g", "inductance" to 1.0)
        ), "g")
        val request = AnalysisRequest.Transient(0.00005, .01, useInitialConditions = true)
        val r = result(board, request)
        val name = r.componentNames.getValue("v")
        assertEquals(-.05 * (1 - kotlin.math.exp(-1.0)), r.signal("i($name)").real.last(), 0.0002)
    }
    @Test fun importedDividerReachesNativeThroughCanonicalCompiler() = runBlocking {
        val imported = RestrictedSpiceImport.parse("Divider\nV1 in 0 10\nR1 in out 1k\nR2 out 0 1k\n.op\n.end")
        val res = result(imported.circuit, imported.analysis)
        assertEquals(5.0, res.signal("v(${res.nodeNames.getValue("out")})").real.single(), 1e-8)
    }
}
