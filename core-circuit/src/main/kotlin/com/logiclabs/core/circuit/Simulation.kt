package com.logiclabs.core.circuit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AnalysisKind { OPERATING_POINT, TRANSIENT, AC, DC_SWEEP, PARAMETER_SWEEP, NOISE, TEMPERATURE_SWEEP, MONTE_CARLO, DIGITAL_STEPS }
enum class SweepScale { LINEAR, DECADE, OCTAVE }

sealed interface AnalysisRequest {
    val kind: AnalysisKind
    data object OperatingPoint : AnalysisRequest { override val kind = AnalysisKind.OPERATING_POINT }
    /** Discrete legacy engine evaluations; ticks have no implied physical duration. */
    data class DigitalSteps(val ticks: Int) : AnalysisRequest { override val kind = AnalysisKind.DIGITAL_STEPS }
    data class Transient(val step: Double, val stop: Double, val maxStep: Double = step, val useInitialConditions: Boolean = false) : AnalysisRequest {
        override val kind = AnalysisKind.TRANSIENT
    }
    data class AcSweep(val scale: SweepScale, val points: Int, val startHz: Double, val stopHz: Double) : AnalysisRequest {
        override val kind = AnalysisKind.AC
    }
    data class DcSweep(val sourceId: String, val start: Double, val stop: Double, val step: Double) : AnalysisRequest {
        override val kind = AnalysisKind.DC_SWEEP
    }
}

data class SimulationCapabilities(val analyses: Set<AnalysisKind>, val mixedSignal: Boolean = false)
enum class FailureKind { NOT_SUPPORTED, NOT_AVAILABLE, INVALID_INPUT, CONVERGENCE, LIMIT, CANCELLED, ENGINE_ERROR }
data class SignalVector(val name: String, val real: DoubleArray, val imaginary: DoubleArray? = null)
sealed interface SimulationResult {
    data class Success(
        val vectors: List<SignalVector>,
        val diagnostics: List<String> = emptyList(),
        val nodeNames: Map<String, String> = emptyMap(),
        val componentNames: Map<String, String> = emptyMap()
    ) : SimulationResult
    data class Failure(val kind: FailureKind, val message: String) : SimulationResult
}

interface SimulationEngine {
    val capabilities: SimulationCapabilities
    val isAvailable: Boolean
    suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest): SimulationResult
}

sealed interface SimulationStatus {
    data object Idle : SimulationStatus
    data object Running : SimulationStatus
    data class Finished(val result: SimulationResult) : SimulationStatus
}

/** Caller owns the scope and must stop on lifecycle exit. One request at a time; no implicit ticking. */
class SimulationController(private val scope: CoroutineScope, private val engines: List<SimulationEngine>) {
    private val mutableStatus = MutableStateFlow<SimulationStatus>(SimulationStatus.Idle)
    val status = mutableStatus.asStateFlow()
    private var active: Job? = null
    private var closed = false
    private var generation = 0L

    @Synchronized
    private fun publishIfCurrent(version: Long, status: SimulationStatus) {
        if (generation == version && !closed) mutableStatus.value = status
    }

    /** Call on the owning UI/scheduler thread. Returns false if an analysis is already running. */
    @Synchronized
    fun start(circuit: CircuitModel, request: AnalysisRequest, selectedEngine: SimulationEngine? = null): Boolean {
        if (closed || active?.isCompleted == false || scope.coroutineContext[Job]?.isActive == false) return false
        // Selection is by registered instance: never substitute another engine for an
        // explicitly chosen solver, even when it is unavailable or unsupported.
        if (selectedEngine != null && engines.none { it === selectedEngine }) {
            mutableStatus.value = SimulationStatus.Finished(SimulationResult.Failure(
                FailureKind.NOT_SUPPORTED, "Selected engine is not registered"
            ))
            return false
        }
        val engine = try {
            val candidates = if (selectedEngine != null) listOf(selectedEngine) else engines
            val supported = candidates.filter { request.kind in it.capabilities.analyses }
            if (selectedEngine == null && supported.size > 1) {
                mutableStatus.value = SimulationStatus.Finished(SimulationResult.Failure(
                    FailureKind.NOT_SUPPORTED, "Select an engine for ${request.kind}"
                ))
                return false
            }
            supported.firstOrNull { it.isAvailable } ?: run {
                mutableStatus.value = SimulationStatus.Finished(SimulationResult.Failure(
                    if (supported.isEmpty()) FailureKind.NOT_SUPPORTED else FailureKind.NOT_AVAILABLE,
                    "No available engine for ${request.kind}"
                ))
                return false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LinkageError) {
            mutableStatus.value = SimulationStatus.Finished(SimulationResult.Failure(
                FailureKind.ENGINE_ERROR, e.message ?: "Engine linkage failure"
            ))
            return false
        } catch (e: Exception) {
            mutableStatus.value = SimulationStatus.Finished(SimulationResult.Failure(
                FailureKind.ENGINE_ERROR, e.message ?: "Engine error"
            ))
            return false
        }
        mutableStatus.value = SimulationStatus.Running
        val version = ++generation
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                publishIfCurrent(version, SimulationStatus.Finished(withContext(Dispatchers.Default) { engine.analyze(circuit, request) }))
            } catch (e: CancellationException) {
                publishIfCurrent(version, SimulationStatus.Finished(SimulationResult.Failure(FailureKind.CANCELLED, "Analysis cancelled")))
                throw e
            } catch (e: LinkageError) {
                publishIfCurrent(version, SimulationStatus.Finished(SimulationResult.Failure(FailureKind.ENGINE_ERROR, e.message ?: "Engine linkage failure")))
            } catch (e: Exception) {
                publishIfCurrent(version, SimulationStatus.Finished(SimulationResult.Failure(FailureKind.ENGINE_ERROR, e.message ?: "Engine error")))
            }
        }
        active = job
        job.invokeOnCompletion { cause ->
            // Cancellation can occur before the coroutine body has even started.
            synchronized(this) {
                if (active === job && generation == version && !closed && cause is CancellationException) mutableStatus.compareAndSet(
                    SimulationStatus.Running,
                    SimulationStatus.Finished(SimulationResult.Failure(FailureKind.CANCELLED, "Analysis cancelled"))
                )
            }
        }
        job.start()
        return true
    }

    /** Waits for the engine's cooperative/native cleanup, not just cancellation request. */
    suspend fun stop() {
        val job = synchronized(this) { active }
        withContext(NonCancellable) { job?.cancelAndJoin() }
    }

    /** Immediately reject new work and request cancellation, including from non-suspending owners. */
    @Synchronized
    fun requestClose() {
        closed = true
        generation++
        mutableStatus.value = SimulationStatus.Idle
        active?.cancel()
    }

    /** Permanently stop this controller, awaiting in-flight cleanup. Engines remain caller-owned. */
    suspend fun close() {
        val job = synchronized(this) { requestClose(); active }
        withContext(NonCancellable) {
            job?.cancelAndJoin()
            synchronized(this@SimulationController) { mutableStatus.value = SimulationStatus.Idle }
        }
    }

    /** Immediately hide results and request cancellation from a non-suspending editor callback. */
    @Synchronized
    fun requestInvalidation() {
        generation++
        mutableStatus.value = SimulationStatus.Idle
        active?.cancel()
    }

    /** Invalidate immediately and wait for the captured analysis to clean up. */
    suspend fun invalidate() {
        val invalidated = synchronized(this) { requestInvalidation(); active }
        withContext(NonCancellable) { invalidated?.cancelAndJoin() }
    }
}
