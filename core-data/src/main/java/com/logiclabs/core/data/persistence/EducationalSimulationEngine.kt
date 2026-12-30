package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.topology.AD200Topology
import com.logiclabs.core.circuit.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.roundToInt

/** Fixed-step AD-200 educational analog solver; it is not a SPICE engine. */
class EducationalSimulationEngine : SimulationEngine {
    override val capabilities = SimulationCapabilities(setOf(AnalysisKind.TRANSIENT))
    override val isAvailable = true

    override suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest): SimulationResult {
        if (request !is AnalysisRequest.Transient) return failure(FailureKind.NOT_SUPPORTED, "Only fixed-step transient is supported")
        if (!request.step.isFinite() || !request.stop.isFinite() || request.step <= 0 || request.stop <= 0 ||
            !request.maxStep.isFinite() || request.maxStep != request.step || !request.useInitialConditions)
            return failure(FailureKind.INVALID_INPUT, "Use a positive fixed step and stop with initial conditions (skip DC bias)")
        val count = request.stop / request.step
        if (!count.isFinite() || count > 1000) return failure(FailureKind.LIMIT, "At most 1000 steps are supported")
        if (count < 1 || kotlin.math.abs(count - count.roundToInt()) > 1e-9)
            return failure(FailureKind.INVALID_INPUT, "Stop must be an integer multiple of step")
        val board = try { Ad200SimulationMapping.createBoard(circuit) } catch (e: IllegalArgumentException) {
            return failure(FailureKind.INVALID_INPUT, e.message ?: "Invalid AD-200 model")
        }
        if (board.placedChips.isNotEmpty()) return failure(FailureKind.NOT_SUPPORTED, "Digital ICs require a digital engine")
        if (!board.masterPower) return failure(FailureKind.NOT_SUPPORTED, "AD-200 ground reference requires master power")
        if (circuit.nodes.size > 256 || board.passives.size > 128)
            return failure(FailureKind.LIMIT, "Educational analysis exceeds size limit")
        val samples = count.roundToInt()
        val values = circuit.nodes.associate { it.id to DoubleArray(samples) }
        val missing = mutableSetOf<String>()
        repeat(samples) { i ->
            currentCoroutineContext().ensureActive()
            board.step(request.step)
            board.dcResult.error?.let { return failure(FailureKind.ENGINE_ERROR, it) }
            for (node in circuit.nodes) {
                val socket = node.id.removePrefix("socket").toInt()
                val voltage = board.voltageBetween(socket, AD200Topology.TERM_POWER_GND)
                if (voltage == null) missing.add(node.id) else values.getValue(node.id)[i] = voltage
            }
        }
        val vectors = mutableListOf(SignalVector("time", DoubleArray(samples) { (it + 1) * request.step }))
        circuit.nodes.filter { it.id !in missing }.forEach { vectors.add(SignalVector(it.id, values.getValue(it.id))) }
        return SimulationResult.Success(vectors, listOf("Educational fixed-step approximation; capacitors start uncharged without DC bias; voltages reference AD-200 ground; first sample is at one step") +
            missing.sorted().map { "Voltage unavailable for $it" }, nodeNames = circuit.nodes.associate { it.id to it.label })
    }

    private fun failure(kind: FailureKind, message: String) = SimulationResult.Failure(kind, message)
}
