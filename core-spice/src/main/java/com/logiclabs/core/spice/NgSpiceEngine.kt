package com.logiclabs.core.spice

import com.logiclabs.core.circuit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The only JNI callers are in this module; raw imported netlists are not accepted. */
internal object NativeSpice {
    val loaded: Boolean = try {
        System.loadLibrary("logiclabs_spice")
        true
    } catch (_: UnsatisfiedLinkError) { false }
    external fun start(lines: Array<String>, maxPoints: Int): Boolean
    external fun status(): Int // 0 pending/running, 1 complete, 2 failed, 3 limit
    external fun stop(): Boolean
    external fun vector(name: String, imaginary: Boolean): DoubleArray?
    external fun diagnostics(): String
    external fun clear(): Boolean
}

/** Process-global ngspice session, not a simulator per UI object. */
class NgSpiceEngine : SimulationEngine {
    override val capabilities = SimulationCapabilities(setOf(
        AnalysisKind.OPERATING_POINT, AnalysisKind.TRANSIENT, AnalysisKind.AC, AnalysisKind.DC_SWEEP
    ))
    override val isAvailable: Boolean get() = NativeSpice.loaded && !poisoned

    override suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest): SimulationResult =
        withContext(nativeDispatcher) {
            if (!isAvailable) return@withContext SimulationResult.Failure(FailureKind.NOT_AVAILABLE, "ngspice native library unavailable")
            val netlist = try { SpiceNetlistCompiler.compile(circuit, request) }
            catch (e: IllegalArgumentException) {
                return@withContext SimulationResult.Failure(FailureKind.INVALID_INPUT, e.message ?: "Invalid circuit")
            }
            session.withLock {
                if (poisoned) return@withLock SimulationResult.Failure(FailureKind.NOT_AVAILABLE, "Native session requires process restart")
                val start = System.nanoTime()
                try {
                    // Bound retained samples and the product of samples and output vectors.
                    val maxPoints = minOf(SpiceNetlistCompiler.MAX_SAMPLES, 2_000_000 / (netlist.vectors.size + 1))
                    if (!NativeSpice.start(netlist.lines.toTypedArray(), maxPoints))
                        return@withLock SimulationResult.Failure(FailureKind.ENGINE_ERROR, NativeSpice.diagnostics())
                    var state = NativeSpice.status()
                    while (state == 0) {
                        if ((System.nanoTime() - start) / 1e9 >= 30.0) {
                            if (!NativeSpice.stop()) poisoned = true
                            return@withLock SimulationResult.Failure(FailureKind.LIMIT, "Native analysis timed out")
                        }
                        delay(10)
                        state = NativeSpice.status()
                    }
                    if (state == 3) {
                        if (!NativeSpice.stop()) poisoned = true
                        return@withLock SimulationResult.Failure(FailureKind.LIMIT, "Native result sample limit reached")
                    }
                    if (state != 1)
                        return@withLock SimulationResult.Failure(FailureKind.CONVERGENCE, NativeSpice.diagnostics())
                    val axis = when (request) {
                        AnalysisRequest.OperatingPoint -> emptyList()
                        is AnalysisRequest.Transient -> listOf("time")
                        is AnalysisRequest.AcSweep -> listOf("frequency")
                        is AnalysisRequest.DcSweep -> listOf(if (circuit.components.single { it.id == request.sourceId }.typeId == "current") "i-sweep" else "v-sweep")
                    }
                    val result = mutableListOf<SignalVector>()
                    for (name in axis + netlist.vectors) {
                        val real = NativeSpice.vector(name, false)
                            ?: return@withLock SimulationResult.Failure(FailureKind.ENGINE_ERROR, "Missing vector $name: ${NativeSpice.diagnostics()}")
                        val imaginary = NativeSpice.vector(name, true)
                        if (real.isEmpty() || real.size > maxPoints || real.any { !it.isFinite() } ||
                            (imaginary != null && (imaginary.size != real.size || imaginary.any { !it.isFinite() })))
                            return@withLock SimulationResult.Failure(FailureKind.ENGINE_ERROR, "Invalid native vector $name")
                        result.add(SignalVector(name, real, imaginary))
                    }
                    if (result.map { it.real.size }.distinct().size != 1)
                        return@withLock SimulationResult.Failure(FailureKind.ENGINE_ERROR, "Mismatched vector lengths")
                    SimulationResult.Success(result, netlist.diagnostics, netlist.nodeNames, netlist.componentNames)
                } catch (e: CancellationException) {
                    withContext(NonCancellable) {
                        if (!NativeSpice.stop()) poisoned = true
                    }
                    throw e
                } finally {
                    // Do not touch global state if ngspice could not stop.
                    if (!poisoned && !NativeSpice.clear()) poisoned = true
                }
            }
        }

    companion object {
        // The shared API stores the caller's native thread ID. Serialization alone
        // is not enough across coroutine suspensions on a multi-thread dispatcher.
        internal val nativeDispatcher = Executors.newSingleThreadExecutor {
            Thread(it, "LogicLabs-ngspice").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        private val session = Mutex()
        @Volatile private var poisoned = false
    }
}
