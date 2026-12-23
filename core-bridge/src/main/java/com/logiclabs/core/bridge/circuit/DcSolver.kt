package com.logiclabs.core.bridge.circuit

import com.logiclabs.core.bridge.model.PassiveComponent
import kotlin.math.abs

/** DC operating point. Capacitors are open circuits; LEDs use a piecewise linear model. */
object DcSolver {
    data class Result(val voltages: Map<Int, Double>, val currents: Map<String, Double>, val error: String? = null)

    fun solve(parts: List<PassiveComponent>, dtSeconds: Double? = null,
        previousVoltages: Map<String, Double> = emptyMap(), net: (Int) -> Int): Result {
        require(dtSeconds == null || (dtSeconds.isFinite() && dtSeconds > 0))
        fun capacitorG(p: PassiveComponent.Capacitor) = p.capacitancePicoFarads * 1e-12 / dtSeconds!!
        val active = parts.filter { it is PassiveComponent.Resistor || it is PassiveComponent.Battery || it is PassiveComponent.Led || (dtSeconds != null && it is PassiveComponent.Capacitor) }
        if (active.isEmpty()) return Result(emptyMap(), emptyMap())
        val nodes = active.flatMap { listOf(net(it.socketA), net(it.socketB)) }.distinct()
        val batteries = active.filterIsInstance<PassiveComponent.Battery>()
        val ground = batteries.firstOrNull()?.let { net(it.socketB) } ?: nodes.first()
        val index = nodes.filter { it != ground }.withIndex().associate { it.value to it.index }
        val n = index.size
        val size = n + batteries.size
        if (size > 512) return Result(emptyMap(), emptyMap(), "DC circuit exceeds solver limit")
        val leds = active.filterIsInstance<PassiveComponent.Led>()
        var conducting = emptySet<String>()
        repeat(64) {
            val m = Array(size) { DoubleArray(size + 1) }
            fun stamp(a: Int, b: Int, g: Double, offset: Double) {
                val i = index[a]
                val j = index[b]
                if (i != null) { m[i][i] += g; m[i][size] += g * offset }
                if (j != null) { m[j][j] += g; m[j][size] -= g * offset }
                if (i != null && j != null) { m[i][j] -= g; m[j][i] -= g }
            }
            // Tiny reference conductance regularizes floating islands.
            for (i in 0 until n) m[i][i] += 1e-12
            for (part in active) {
                val a = net(part.socketA)
                val b = net(part.socketB)
                when (part) {
                    is PassiveComponent.Capacitor -> stamp(a, b, capacitorG(part), previousVoltages[part.id] ?: 0.0)
                    is PassiveComponent.Resistor -> stamp(a, b, 1.0 / part.resistanceOhms, 0.0)
                    is PassiveComponent.Led -> if (part.id in conducting)
                        stamp(a, b, 1.0 / part.dynamicResistanceOhms, part.forwardVoltage)
                    else -> Unit
                }
            }
            for ((k, battery) in batteries.withIndex()) {
                val row = n + k
                index[net(battery.socketA)]?.let { m[it][row] += 1.0; m[row][it] += 1.0 }
                index[net(battery.socketB)]?.let { m[it][row] -= 1.0; m[row][it] -= 1.0 }
                m[row][row] -= battery.internalResistanceOhms
                m[row][size] = battery.voltage
            }
            for (col in 0 until size) {
                val pivot = (col until size).maxByOrNull { abs(m[it][col]) }!!
                if (abs(m[pivot][col]) < 1e-15) return Result(emptyMap(), emptyMap(), "Singular or conflicting voltage sources")
                val tmp = m[col]; m[col] = m[pivot]; m[pivot] = tmp
                val divisor = m[col][col]
                for (j in col..size) m[col][j] /= divisor
                for (i in 0 until size) if (i != col) {
                    val factor = m[i][col]
                    for (j in col..size) m[i][j] -= factor * m[col][j]
                }
            }
            val volts = nodes.associateWith { index[it]?.let { i -> m[i][size] } ?: 0.0 }
            fun drop(p: PassiveComponent) = volts.getValue(net(p.socketA)) - volts.getValue(net(p.socketB))
            val next = leds.filter { if (it.id in conducting) drop(it) >= it.forwardVoltage - 1e-9 else drop(it) > it.forwardVoltage + 1e-9 }.map { it.id }.toSet()
            if (next == conducting) {
                val currents = active.associate { p ->
                    p.id to when (p) {
                        is PassiveComponent.Capacitor -> capacitorG(p) * (drop(p) - (previousVoltages[p.id] ?: 0.0))
                        is PassiveComponent.Resistor -> drop(p) / p.resistanceOhms
                        is PassiveComponent.Led -> if (p.id in conducting) ((drop(p) - p.forwardVoltage) / p.dynamicResistanceOhms).coerceAtLeast(0.0) else 0.0
                        is PassiveComponent.Battery -> m[n + batteries.indexOf(p)][size]
                        else -> 0.0
                    }
                }
                return Result(volts, currents)
            }
            conducting = next
        }
        return Result(emptyMap(), emptyMap(), "Diode operating point did not converge")
    }
}
