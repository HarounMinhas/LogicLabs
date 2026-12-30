package com.logiclabs.core.spice

import com.logiclabs.core.circuit.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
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
    @Test fun importedSubcircuitReachesNativeAndMatchesAnalyticalDivider() = runBlocking {
        val imported = RestrictedSpiceImport.parse("""
Subcircuit divider
.subckt divider in out
Rtop in mid 1k
Rbot mid out 2k
.ends divider
V1 src 0 DC 10
Xload src load divider
Rload load 0 1k
.op
.end
""".trimIndent())
        val res = result(imported.circuit, imported.analysis)
        assertEquals(2.5, res.signal("v(${res.nodeNames.getValue("load")})").real.single(), 1e-8)
    }
    @Test fun currentSourceSweepUsesAmpereAxis() = runBlocking {
        val board = CircuitModel(listOf("g", "out").map(::ElectricalNode), emptyList(), listOf(
            c("current", "i", "I1", "g", "out", "dc" to 0.0),
            c("resistor", "r", "R1", "out", "g", "resistance" to 1000.0)
        ), "g")
        val request = AnalysisRequest.DcSweep("i", 0.0, .005, .001)
        val res = result(board, request)
        assertEquals(.005, res.signal("i-sweep").real.last(), 1e-10)
        assertEquals(5.0, res.signal(output(board, request)).real.last(), 1e-8)
    }

    @Test fun rcDischargeAtOneTimeConstant() = runBlocking {
        val board = CircuitModel(listOf("g", "out").map(::ElectricalNode), emptyList(), listOf(
            c("capacitor", "c", "C1", "out", "g", "capacitance" to 1e-4, "initialVoltage" to 5.0),
            c("resistor", "r", "R1", "out", "g", "resistance" to 10000.0)
        ), "g")
        val request = AnalysisRequest.Transient(.005, 1.0, useInitialConditions = true)
        val res = result(board, request)
        assertEquals(5.0 * kotlin.math.exp(-1.0), res.signal(output(board, request)).real.last(), .015)
    }
    @Test fun genericLedOperatingPointSatisfiesKirchhoffAndModel() = runBlocking {
        val board = CircuitModel(listOf("g", "in", "out").map(::ElectricalNode), emptyList(), listOf(
            c("voltage", "v", "V1", "in", "g", "dc" to 5.0),
            c("resistor", "r", "R1", "in", "out", "resistance" to 330.0),
            c("led", "d", "D1", "out", "g")
        ), "g")
        val request = AnalysisRequest.OperatingPoint
        val res = result(board, request)
        val voltage = res.signal(output(board, request)).real.single()
        val current = -res.signal("i(${res.componentNames.getValue("v")})").real.single()
        assertEquals((5.0 - voltage) / 330.0, current, 1e-8)
        // The catalog's illustrative model uses IS=1e-20, N=2, RS=10 Ω.
        // At nominal 27 °C, Vd = N*Vt*ln(1+I/IS) + I*RS.
        val thermalVoltage = 1.380649e-23 * 300.15 / 1.602176634e-19
        val expected = 2 * thermalVoltage * kotlin.math.ln1p(current / 1e-20) + current * 10
        assertEquals(expected, voltage, .01)
    }

    @Test fun boundLocalModelReachesNativeAndMatchesAnalyticalDiodeSolution() = runBlocking {
        val board = CircuitModel(listOf("g", "in", "out").map(::ElectricalNode), emptyList(), listOf(
            c("voltage", "v", "V1", "in", "g", "dc" to 5.0),
            c("resistor", "r", "R1", "in", "out", "resistance" to 330.0),
            ComponentInstance("d", "diode", "D1", mapOf("a" to "out", "b" to "g"),
                model = ModelReference("custom", 2, ModelOrigin.PROJECT))
        ), "g", localModels = listOf(
            CircuitLocalModel("custom", 2, "Analytical test", ".model DM D(IS=1e-14 N=2 RS=10)")
        ))
        val request = AnalysisRequest.OperatingPoint
        val res = result(board, request)
        val voltage = res.signal(output(board, request)).real.single()
        val current = res.vectors.single { it.name.startsWith("i(") }.real.single()
        assertTrue(current < 0 && current > -0.02)
        val forward = -current
        assertEquals((5.0 - voltage) / 330.0, forward, 1e-8)
        // Solve Vj = N*Vt*ln(1 + I/IS) with I = (5 - Vj)/(Rseries + Rs) at 300.15 K.
        val vt = 1.380649e-23 * 300.15 / 1.602176634e-19
        var low = 0.0; var high = 5.0
        repeat(80) {
            val vj = (low + high) / 2
            val i = (5.0 - vj) / (330.0 + 10.0)
            if (vj > 2 * vt * kotlin.math.ln1p(i / 1e-14)) high = vj else low = vj
        }
        val vj = (low + high) / 2
        val expected = vj + (5.0 - vj) / (330.0 + 10.0) * 10.0
        assertEquals(expected, voltage, 0.01)
        assertEquals("Local models are user-supplied and not independently calibrated",
            res.diagnostics.single { it.startsWith("Local models") })
    }

    @Test fun seriesRlcResonanceHasUnityResistorGain() = runBlocking {
        val board = CircuitModel(listOf("g", "in", "mid", "out").map(::ElectricalNode), emptyList(), listOf(
            c("voltage", "v", "V1", "in", "g", "dc" to 0.0, "ac" to 1.0),
            c("inductor", "l", "L1", "in", "mid", "inductance" to .01),
            c("capacitor", "c", "C1", "mid", "out", "capacitance" to 1e-6),
            c("resistor", "r", "R1", "out", "g", "resistance" to 100.0)
        ), "g")
        val f0 = 1 / (2 * PI * kotlin.math.sqrt(.01 * 1e-6))
        val request = AnalysisRequest.AcSweep(SweepScale.LINEAR, 3, f0 * .9, f0 * 1.1)
        val res = result(board, request)
        val axis = res.signal("frequency").real
        val index = axis.indices.minBy { kotlin.math.abs(axis[it] - f0) }
        val trace = res.signal(output(board, request))
        assertEquals(f0, axis[index], 1e-6)
        assertEquals(1.0, trace.real[index], .002)
        assertEquals(0.0, requireNotNull(trace.imaginary)[index], .002)
    }

    private suspend fun checkRecovery() {
        val board = divider()
        val request = AnalysisRequest.OperatingPoint
        assertEquals(5.0, result(board, request).signal(output(board, request)).real.single(), 1e-8)
    }

    private fun longDeck() = arrayOf("LogicLabs circuit", "V1 in 0 5", "R1 in out 1000",
        "C1 out 0 1e-6", ".save v(out)", ".tran 1e-8 1 0 1e-8 UIC", ".end")

    @Test fun repeatedInvalidLoadsResetAndCloseDoNotRetainOldPlots() = runBlocking {
        repeat(30) {
            checkRecovery()
            withContext(NgSpiceEngine.nativeDispatcher) {
                assertEquals(5, NativeSpice.status())
                assertNull(NativeSpice.vector("v(n1)", false))
                val bad = arrayOf("LogicLabs circuit", "V1 in 0 5", "R1 in", ".op", ".end")
                if (NativeSpice.start(bad, 100)) {
                    withTimeout(5000) { while (NativeSpice.status() == 0) delay(1) }
                }
                assertEquals(NativeSpice.diagnostics(), 2, NativeSpice.status())
                assertNull(NativeSpice.vector("v(in)", false))
            }
            assertTrue(engine.reset())
            assertTrue(engine.reset())
        }
        checkRecovery()
        repeat(3) {
            val client = NgSpiceEngine()
            assertTrue(client.close())
            assertTrue(client.close())
            assertFalse(client.isAvailable)
            assertEquals(FailureKind.NOT_AVAILABLE,
                (client.analyze(divider(), AnalysisRequest.OperatingPoint) as SimulationResult.Failure).kind)
            checkRecovery()
        }
    }

    @Test fun liveNativeStopJoinsBeforeClearAndNextAnalysis() = runBlocking {
        repeat(10) {
            withContext(NgSpiceEngine.nativeDispatcher) {
                assertTrue(NativeSpice.start(longDeck(), 100000))
                try {
                    withTimeout(5000) { while (NativeSpice.points() == 0 && NativeSpice.status() == 0) yield() }
                    assertTrue(NativeSpice.points() > 0)
                    assertEquals(0, NativeSpice.status())
                    assertFalse(NativeSpice.clear())
                    assertTrue(NativeSpice.stop())
                    assertEquals(4, NativeSpice.status())
                    val stopped = NativeSpice.points()
                    delay(5)
                    assertEquals(stopped, NativeSpice.points())
                    assertNull(NativeSpice.vector("v(out)", false))
                } finally {
                    NativeSpice.stop()
                    assertTrue(NativeSpice.clear())
                }
            }
            checkRecovery()
        }
    }

    @Test fun coroutineCancellationReleasesTheSessionBeforeReturning() = runBlocking {
        val work = async { engine.analyze(rc(), AnalysisRequest.Transient(1e-5, 1.0, useInitialConditions = true)) }
        withTimeout(5000) { while (!work.isCompleted && NativeSpice.points() == 0) yield() }
        assertFalse(work.isCompleted)
        work.cancelAndJoin()
        assertTrue(work.isCancelled)
        withContext(NgSpiceEngine.nativeDispatcher) { assertEquals(5, NativeSpice.status()) }
        checkRecovery()
    }

    @Test fun callbackStopsExcessSamplesAndDeadlineWithoutPolling() = runBlocking {
        withContext(NgSpiceEngine.nativeDispatcher) {
            for ((maxPoints, timeout) in listOf(5 to 30000, 100000 to 2)) {
                try {
                    val started = NativeSpice.start(longDeck(), maxPoints, timeout)
                    if (started) delay(100)
                    assertEquals(3, NativeSpice.status())
                    if (maxPoints == 5) assertEquals(6, NativeSpice.points())
                    else assertTrue(NativeSpice.points() < maxPoints)
                    assertNull(NativeSpice.vector("v(out)", false))
                } finally {
                    NativeSpice.stop()
                    assertTrue(NativeSpice.clear())
                }
            }
        }
        checkRecovery()
    }

    @Test fun oversizedDeckAndVectorSetFailBeforeSimulation() = runBlocking {
        withContext(NgSpiceEngine.nativeDispatcher) {
            val deck = arrayOf("LogicLabs circuit", *Array(9) { "*" + "x".repeat(32000) }, ".op", ".end")
            assertFalse(NativeSpice.start(deck, 1))
            assertEquals(3, NativeSpice.status())
            assertEquals(0, NativeSpice.points())
            assertTrue(NativeSpice.clear())
        }
        val nodes = (0..512).map { ElectricalNode("p$it") }
        val circuit = CircuitModel(nodes, emptyList(), (1..512).map {
            c("voltage", "v$it", "V$it", "p$it", "p0")
        }, "p0")
        assertEquals(FailureKind.LIMIT,
            (engine.analyze(circuit, AnalysisRequest.OperatingPoint) as SimulationResult.Failure).kind)
        checkRecovery()
    }

    @Test fun aggregateCopyLimitCannotBeBypassedByRepeatedReads() = runBlocking {
        val board = divider()
        val netlist = SpiceNetlistCompiler.compile(board, AnalysisRequest.AcSweep(SweepScale.LINEAR, 10000, 1.0, 10000.0))
        withContext(NgSpiceEngine.nativeDispatcher) {
            try {
                assertTrue(NativeSpice.start(netlist.lines.toTypedArray(), 10000))
                withTimeout(5000) { while (NativeSpice.status() == 0) delay(1) }
                assertEquals(1, NativeSpice.status())
                val trace = "v(${netlist.nodeNames.getValue("out")})"
                repeat(200) { assertEquals(10000, NativeSpice.vector(trace, it % 2 == 1)!!.size) }
                assertNull(NativeSpice.vector(trace, false))
                assertEquals(3, NativeSpice.status())
            } finally {
                NativeSpice.stop()
                assertTrue(NativeSpice.clear())
            }
        }
        checkRecovery()
    }
}
