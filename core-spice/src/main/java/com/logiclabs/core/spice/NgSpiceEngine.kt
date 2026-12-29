package com.logiclabs.core.spice

import com.logiclabs.core.circuit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    external fun start(lines: Array<String>, maxPoints: Int, timeoutMs: Int = 30_000): Boolean
    external fun status(): Int // 0 pending/running, 1 complete, 2 failed, 3 limit, 4 cancelled, 5 idle
    external fun points(): Int
    external fun close(): Boolean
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
    @Volatile private var closed = false
    override val isAvailable: Boolean get() = NativeSpice.loaded && !poisoned && !closed

    /** Wait for any active analysis and discard its native data without invalidating other clients. */
    suspend fun reset(): Boolean = withContext(nativeDispatcher) {
        session.withLock {
            isAvailable && NativeSpice.clear().also { if (!it) poisoned = true }
        }
    }

    /** Close this handle. A different handle can lazily initialize the process session again. */
    suspend fun close(): Boolean = withContext(nativeDispatcher) {
        session.withLock {
            if (closed) return@withLock !poisoned
            closed = true
            !poisoned && (!NativeSpice.loaded || NativeSpice.close().also { if (!it) poisoned = true })
        }
    }

    override suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest): SimulationResult =
        withContext(nativeDispatcher) {
            if (request.kind !in capabilities.analyses)
                return@withContext SimulationResult.Failure(FailureKind.NOT_SUPPORTED, "Analysis is not supported by ngspice")
            if (!isAvailable) return@withContext SimulationResult.Failure(FailureKind.NOT_AVAILABLE, "ngspice native library unavailable")
            val netlist = try { SpiceNetlistCompiler.compile(circuit, request) }
            catch (e: IllegalArgumentException) {
                return@withContext SimulationResult.Failure(FailureKind.INVALID_INPUT, e.message ?: "Invalid circuit")
            }
            session.withLock {
                if (!isAvailable) return@withLock SimulationResult.Failure(FailureKind.NOT_AVAILABLE, "Native session closed or unavailable")
                val start = System.nanoTime()
                val result = try {
                    execute(circuit, request, netlist, start)
                } catch (e: CancellationException) {
                    withContext(NonCancellable) {
                        if (!NativeSpice.stop()) poisoned = true
                    }
                    if (poisoned) throw IllegalStateException("Native stop unconfirmed. Restart required", e)
                    throw e
                } finally {
                    if (!poisoned && !NativeSpice.clear()) poisoned = true
                }
                if (poisoned) SimulationResult.Failure(FailureKind.ENGINE_ERROR,
                    "Native cleanup unconfirmed. Restart required") else result
            }
        }

    private suspend fun execute(
        circuit: CircuitModel, request: AnalysisRequest, netlist: SpiceNetlist, start: Long
    ): SimulationResult {
        // Bound retained samples and the product of samples and output vectors.
        val vectorCount = netlist.vectors.size + if (request is AnalysisRequest.OperatingPoint) 0 else 1
        if (vectorCount > 512) return SimulationResult.Failure(FailureKind.LIMIT, "Native vector limit exceeded")
        val width = if (request is AnalysisRequest.AcSweep) 2 else 1
        val maxPoints = minOf(SpiceNetlistCompiler.MAX_SAMPLES, 2_000_000 / (vectorCount * width))
        currentCoroutineContext().ensureActive()
        if (!NativeSpice.start(netlist.lines.toTypedArray(), maxPoints))
            return if (NativeSpice.status() == 3) SimulationResult.Failure(FailureKind.LIMIT, "Native load limit reached")
            else SimulationResult.Failure(FailureKind.ENGINE_ERROR, NativeSpice.diagnostics())
        var state = NativeSpice.status()
        while (state == 0) {
            if ((System.nanoTime() - start) / 1e9 >= 30.0) {
                if (!NativeSpice.stop()) poisoned = true
                return SimulationResult.Failure(FailureKind.LIMIT, "Native analysis timed out")
            }
            delay(10)
            state = NativeSpice.status()
        }
        if (state == 3) {
            if (!NativeSpice.stop()) poisoned = true
            return SimulationResult.Failure(FailureKind.LIMIT, "Native sample, vector or time limit reached")
        }
        if (state != 1) return classifyNativeStatus(state, NativeSpice.diagnostics())
        val axis = when (request) {
            is AnalysisRequest.DigitalSteps -> error("Digital steps cannot be compiled as SPICE")
            AnalysisRequest.OperatingPoint -> emptyList()
            is AnalysisRequest.Transient -> listOf("time")
            is AnalysisRequest.AcSweep -> listOf("frequency")
            is AnalysisRequest.DcSweep -> listOf(if (circuit.components.single { it.id == request.sourceId }.typeId == "current") "i-sweep" else "v-sweep")
        }
        val result = mutableListOf<SignalVector>()
        for (name in axis + netlist.vectors) {
            currentCoroutineContext().ensureActive()
            val real = NativeSpice.vector(name, false)
            val imaginary = if (real != null) NativeSpice.vector(name, true) else null
            if (NativeSpice.status() == 3) return SimulationResult.Failure(FailureKind.LIMIT, "Native copy limit reached")
            if (real == null) return SimulationResult.Failure(FailureKind.ENGINE_ERROR,
                "Missing vector $name: ${NativeSpice.diagnostics()}")
            if (real.isEmpty() || real.size > maxPoints || real.any { !it.isFinite() } ||
                (imaginary != null && (imaginary.size != real.size || imaginary.any { !it.isFinite() })))
                return SimulationResult.Failure(FailureKind.ENGINE_ERROR, "Invalid native vector $name")
            result.add(SignalVector(name, real, imaginary))
        }
        if (result.map { it.real.size }.distinct().size != 1)
            return SimulationResult.Failure(FailureKind.ENGINE_ERROR, "Mismatched vector lengths")
        if (System.nanoTime() - start >= 30_000_000_000L)
            return SimulationResult.Failure(FailureKind.LIMIT, "Native analysis timed out")
        return SimulationResult.Success(result, netlist.diagnostics, netlist.nodeNames, netlist.componentNames)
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

/** Native FAILED covers parser and runtime errors as well as convergence failures. */
internal fun classifyNativeStatus(state: Int, diagnostics: String): SimulationResult.Failure {
    val message = diagnostics.ifBlank { "Native solver failed (status $state)" }
    val kind = when (state) {
        3 -> FailureKind.LIMIT
        4 -> FailureKind.CANCELLED
        2 -> if (listOf("timestep too small", "no convergence", "iteration limit reached",
                "failed to converge", "dc solution failed").any { diagnostics.contains(it, ignoreCase = true) })
            FailureKind.CONVERGENCE else FailureKind.ENGINE_ERROR
        else -> FailureKind.ENGINE_ERROR
    }
    return SimulationResult.Failure(kind, message)
}
