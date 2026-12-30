package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.model.ElectricalLevel
import com.logiclabs.core.circuit.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Discrete AD-200 digital evaluations, with no implied physical time or analog coupling. */
class DigitalSimulationEngine : SimulationEngine {
    override val capabilities = SimulationCapabilities(setOf(AnalysisKind.DIGITAL_STEPS))
    override val isAvailable = true

    override suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest): SimulationResult {
        if (request !is AnalysisRequest.DigitalSteps)
            return SimulationResult.Failure(FailureKind.NOT_SUPPORTED, "Only discrete digital steps are supported")
        if (request.ticks < 1) return SimulationResult.Failure(FailureKind.INVALID_INPUT, "Ticks must be positive")
        if (request.ticks > 1000) return SimulationResult.Failure(FailureKind.LIMIT, "At most 1000 ticks are supported")
        val board = try { Ad200SimulationMapping.createBoard(circuit) } catch (e: IllegalArgumentException) {
            return SimulationResult.Failure(FailureKind.INVALID_INPUT, e.message ?: "Invalid AD-200 model")
        }
        if (board.passives.isNotEmpty()) return SimulationResult.Failure(FailureKind.NOT_SUPPORTED, "Analog components require a mixed-signal engine")
        if (board.clockRunning && board.clockFrequencyHz > 0) return SimulationResult.Failure(FailureKind.NOT_SUPPORTED, "A running clock requires a timed scheduler")
        if (circuit.nodes.size > 256 || board.placedChips.size > 128)
            return SimulationResult.Failure(FailureKind.LIMIT, "Digital analysis exceeds size limit")
        val values = circuit.nodes.associate { it.id to DoubleArray(request.ticks) }
        repeat(request.ticks) { i ->
            currentCoroutineContext().ensureActive()
            board.step(0.001) // No analog components or physical time are modeled here.
            if (board.isOscillationClamped) return SimulationResult.Failure(FailureKind.CONVERGENCE, "Digital circuit did not settle")
            for (node in circuit.nodes) {
                val socket = node.id.removePrefix("socket").toInt()
                values.getValue(node.id)[i] = when (board.getSocketLevel(socket)) {
                    ElectricalLevel.LOW -> 0.0
                    ElectricalLevel.HIGH -> 1.0
                    ElectricalLevel.HIGH_Z -> 2.0
                    ElectricalLevel.CONTENTION -> 3.0
                    ElectricalLevel.UNPOWERED -> 4.0
                    ElectricalLevel.BURNOUT -> 5.0
                }
            }
        }
        val vectors = mutableListOf(SignalVector("tick", DoubleArray(request.ticks) { (it + 1).toDouble() }))
        circuit.nodes.forEach { vectors.add(SignalVector(it.id, values.getValue(it.id))) }
        return SimulationResult.Success(vectors, listOf("Discrete evaluations, no physical time; level codes: 0 LOW, 1 HIGH, 2 HIGH_Z, 3 CONTENTION, 4 UNPOWERED, 5 BURNOUT"),
            nodeNames = circuit.nodes.associate { it.id to it.label })
    }
}
