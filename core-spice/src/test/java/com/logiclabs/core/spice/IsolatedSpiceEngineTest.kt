package com.logiclabs.core.spice

import com.logiclabs.core.circuit.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class IsolatedSpiceEngineTest {
    @get:Rule val temp = TemporaryFolder()
    private val directory = File(System.getenv("LOGICLABS_HOST_JNI") ?: "missing-host-worker")
    private fun worker(fault: Int = 0, timeout: Long = 5000) =
        IsolatedSpiceEngine(File(directory, "worker-$fault"), temp.root, timeout)

    @Before fun requireWorker() {
        if (System.getProperty("logiclabs.requireNative") == "true") assertTrue(worker().isAvailable)
        else assumeTrue(worker().isAvailable)
    }

    private fun part(id: String, kind: String, a: String, b: String, vararg values: Pair<String, Double>) =
        ComponentInstance(id, kind, id, mapOf("a" to a, "b" to b), values.toMap())
    private val board = CircuitModel(listOf("g", "in", "out").map(::ElectricalNode), emptyList(), listOf(
        part("V1", "voltage", "in", "g", "dc" to 10.0, "ac" to 1.0),
        part("R1", "resistor", "in", "out"), part("R2", "resistor", "out", "g")
    ), "g")
    private val op = AnalysisRequest.OperatingPoint
    private suspend fun run(request: AnalysisRequest, circuit: CircuitModel = board): SimulationResult.Success {
        val result = worker().analyze(circuit, request)
        assertTrue(result.toString(), result is SimulationResult.Success)
        return result as SimulationResult.Success
    }
    private fun SimulationResult.Success.output() = vectors.single { it.name == "v(${nodeNames.getValue("out")})" }
    private suspend fun recover() {
        val result = run(op)
        assertEquals(5.0, result.output().real.single(), 1e-8)
        assertEquals(-0.005, result.vectors.single { it.name.startsWith("i(") }.real.single(), 1e-8)
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun allAnalysesPreserveValuesAndTraceIdentity() = runBlocking {
        recover()
        val ac = run(AnalysisRequest.AcSweep(SweepScale.LINEAR, 2048, 1.0, 2048.0))
        assertEquals(2048, ac.output().real.size)
        assertEquals(0.5, ac.output().real.last(), 1e-8)
        assertEquals(0.0, ac.output().imaginary!!.last(), 1e-8)
        val dc = run(AnalysisRequest.DcSweep("V1", 0.0, 10.0, 1.0))
        assertEquals(5.0, dc.output().real.last(), 1e-8)
        val rc = board.copy(components = board.components.take(2) +
            part("C1", "capacitor", "out", "g", "capacitance" to 1e-6))
        val response = run(AnalysisRequest.Transient(1e-6, .001, useInitialConditions = true), rc)
        assertEquals(10 * (1 - kotlin.math.exp(-1.0)), response.output().real.last(), 0.015)
    }

    @Test fun importedSubcircuitReachesWorkerAndMatchesAnalyticalDivider() = runBlocking {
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
        val res = worker().analyze(imported.circuit, imported.analysis)
        assertTrue(res.toString(), res is SimulationResult.Success)
        val success = res as SimulationResult.Success
        assertEquals(2.5, success.vectors.single {
            it.name == "v(${success.nodeNames.getValue("load")})"
        }.real.single(), 1e-8)
    }

    @Test fun localModelBindingReachesWorkerAndMatchesAnalyticalDiodeSolution() = runBlocking {
        val circuit = CircuitModel(listOf("g", "in", "out").map(::ElectricalNode), emptyList(), listOf(
            part("V1", "voltage", "in", "g", "dc" to 5.0),
            part("R1", "resistor", "in", "out", "resistance" to 330.0),
            ComponentInstance("D1", "diode", "D1", mapOf("a" to "out", "b" to "g"),
                model = ModelReference("custom", 2, ModelOrigin.PROJECT))
        ), "g", localModels = listOf(
            CircuitLocalModel("custom", 2, "Analytical test", ".model DM D(IS=1e-14 N=2 RS=10)")
        ))
        val res = run(AnalysisRequest.OperatingPoint, circuit)
        val voltage = res.output().real.single()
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
        assertTrue(res.diagnostics.any { it.startsWith("Local models") })
    }

    @Test fun stalledWorkerTimesOutAndReleasesSession() = runBlocking {
        val start = System.nanoTime()
        repeat(3) {
            val result = worker(1, 150).analyze(board, op)
            assertEquals(FailureKind.LIMIT, (result as SimulationResult.Failure).kind)
            assertTrue(result.message.contains("150 ms"))
            recover()
        }
        assertTrue(System.nanoTime() - start < 5_000_000_000L)
    }

    @Test fun memoryExhaustionAndCrashesAreContained() = runBlocking {
        repeat(3) {
            assertEquals(FailureKind.LIMIT, (worker(2).analyze(board, op) as SimulationResult.Failure).kind)
            assertEquals(FailureKind.ENGINE_ERROR, (worker(3).analyze(board, op) as SimulationResult.Failure).kind)
            recover()
        }
    }

    @Test fun nativeDiagnosticsRemainDistinctAndAllowRecovery() = runBlocking {
        suspend fun check(fault: Int, expected: FailureKind, detail: String) {
            val result = worker(fault, 1000).analyze(board, op) as SimulationResult.Failure
            assertEquals(expected, result.kind)
            assertTrue(result.message, result.message.contains(detail))
            recover()
        }
        check(-1, FailureKind.NOT_AVAILABLE, "unavailable")
        check(2, FailureKind.LIMIT, "memory")
        check(4, FailureKind.ENGINE_ERROR, "early exit")
        check(5, FailureKind.CONVERGENCE, "initial conditions")
        check(6, FailureKind.ENGINE_ERROR, "worker failed")
    }

    @Test fun cancellationReapsStalledWorkerAndDeletesFiles() = runBlocking {
        val job = async { worker(1).analyze(board, op) }
        withTimeout(2000) { while (temp.root.listFiles()!!.size < 2) delay(5) }
        delay(50)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        recover()
    }

    @Test fun invalidInputNeverLaunchesTheStallFixture() = runBlocking {
        val invalid = worker(1, 100).analyze(board.copy(ground = null), op) as SimulationResult.Failure
        assertEquals(FailureKind.INVALID_INPUT, invalid.kind)
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun workerRejectsControlDirectivesAndExcessSamples() = runBlocking {
        suspend fun checkDeck(line: String, analysis: String, expected: Int) {
            val process = ProcessBuilder(File(directory, "worker-0").absolutePath).start()
            try {
                java.io.DataOutputStream(process.outputStream).use { out ->
                    out.writeInt(5)
                    val lines = listOf("LogicLabs circuit", "V1 in 0 5", line, ".save v(in)", analysis, ".end")
                    for (fields in listOf(listOf("v(in)"), lines)) {
                        out.writeInt(fields.size)
                        for (field in fields) {
                            out.writeInt(field.length)
                            out.writeBytes(field)
                        }
                    }
                }
                assertTrue(process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS))
                assertEquals(expected, process.exitValue())
                assertEquals(-1, process.inputStream.read())
            } finally {
                if (process.isAlive) process.destroyForcibly()
                process.waitFor()
            }
        }
        checkDeck(".control", ".op", 22)
        checkDeck("V2 in 0 7", ".op", 23)
        checkDeck("R1 in 0 abc", ".op", 21)
        checkDeck("R1 in 0 1000", ".tran 1e-3 1 0 1e-3 UIC", 20)
        recover()
    }
}
