package com.logiclabs.core.bridge.circuit

import com.logiclabs.core.bridge.model.PassiveComponent
import kotlin.math.abs

/** Linear DC / backward-Euler transient solver with piecewise-linear junctions. */
object DcSolver {
    data class Driver(val socket: Int, val voltage: Double, val resistance: Double)
    data class Result(
        val voltages: Map<Int, Double>, val currents: Map<String, Double>,
        val error: String? = null, val islands: Map<Int, Int> = emptyMap(),
        val wiperCurrents: Map<String, Double> = emptyMap()
    ) {
        fun voltageBetween(a: Int, b: Int): Double? {
            if (error != null || islands[a] == null || islands[a] != islands[b]) return null
            return voltages.getValue(a) - voltages.getValue(b)
        }
    }

    private data class Junction(val part: PassiveComponent, val threshold: Double, val resistance: Double)

    fun solve(parts: List<PassiveComponent>, dtSeconds: Double? = null,
        previousVoltages: Map<String, Double> = emptyMap(),
        referenceSocket: Int? = null, drivers: List<Driver> = emptyList(),
        net: (Int) -> Int): Result {
        require(dtSeconds == null || (dtSeconds.isFinite() && dtSeconds > 0))
        if (parts.size > 4096 || drivers.size > 4096)
            return Result(emptyMap(), emptyMap(), "DC circuit exceeds component limit")
        if (parts.map { it.id }.toSet().size != parts.size ||
            previousVoltages.values.any { !it.isFinite() } ||
            drivers.any { !it.voltage.isFinite() || !it.resistance.isFinite() || it.resistance <= 0.0 })
            return Result(emptyMap(), emptyMap(), "Invalid or duplicate DC inputs")
        fun capacitorG(p: PassiveComponent.Capacitor) = p.capacitancePicoFarads * 1e-12 / dtSeconds!!
        val active = parts.filter { it !is PassiveComponent.Switch && (it !is PassiveComponent.Capacitor || dtSeconds != null) }
        if (active.isEmpty()) return Result(emptyMap(), emptyMap())
        if (active.filterIsInstance<PassiveComponent.Capacitor>().any { !capacitorG(it).isFinite() })
            return Result(emptyMap(), emptyMap(), "Non-finite capacitor conductance")
        val junctions = active.mapNotNull {
            when (it) {
                is PassiveComponent.Led -> Junction(it, it.forwardVoltage, it.dynamicResistanceOhms)
                is PassiveComponent.Diode -> Junction(it, it.forwardVoltage, it.dynamicResistanceOhms)
                else -> null
            }
        }
        val nodes = active.flatMap {
            listOf(net(it.socketA), net(it.socketB)) +
                (if (it is PassiveComponent.Potentiometer) listOf(net(it.wiperSocket)) else emptyList())
        }.toMutableSet()
        val batteries = active.filterIsInstance<PassiveComponent.Battery>()
        val usedDrivers = drivers.filter { net(it.socket) in nodes }
        val reference = referenceSocket?.let(net)
        if (usedDrivers.isNotEmpty() && reference == null)
            return Result(emptyMap(), emptyMap(), "Analog drivers require an explicit reference")
        val ground = if (reference != null && (reference in nodes || usedDrivers.isNotEmpty())) reference
            else batteries.firstOrNull()?.let { net(it.socketB) } ?: nodes.first()
        nodes.add(ground)
        val index = nodes.filter { it != ground }.withIndex().associate { it.value to it.index }
        val n = index.size
        val size = n + batteries.size
        if (size > 512) return Result(emptyMap(), emptyMap(), "DC circuit exceeds solver limit")
        var conducting = emptySet<String>()
        repeat(64) {
            val m = Array(size) { DoubleArray(size + 1) }
            val islands = nodes.associateWith { it }.toMutableMap()
            fun connect(a: Int, b: Int) {
                val x = islands.getValue(a)
                val y = islands.getValue(b)
                if (x != y) for (key in islands.keys.toList()) if (islands[key] == y) islands[key] = x
            }
            fun stamp(a: Int, b: Int, g: Double, offset: Double) {
                if (a == b) return
                connect(a, b)
                val i = index[a]
                val j = index[b]
                if (i != null) { m[i][i] += g; m[i][size] += g * offset }
                if (j != null) { m[j][j] += g; m[j][size] -= g * offset }
                if (i != null && j != null) { m[i][j] -= g; m[j][i] -= g }
            }
            for (i in 0 until n) m[i][i] += 1e-12
            for (part in active) {
                val a = net(part.socketA)
                val b = net(part.socketB)
                when (part) {
                    is PassiveComponent.Capacitor -> stamp(a, b, capacitorG(part), previousVoltages[part.id] ?: 0.0)
                    is PassiveComponent.Resistor -> stamp(a, b, 1.0 / part.resistanceOhms, 0.0)
                    is PassiveComponent.Potentiometer -> {
                        val w = net(part.wiperSocket)
                        stamp(a, w, 1.0 / part.resistanceA, 0.0)
                        stamp(w, b, 1.0 / part.resistanceB, 0.0)
                    }
                    else -> Unit
                }
            }
            for (j in junctions) if (j.part.id in conducting)
                stamp(net(j.part.socketA), net(j.part.socketB), 1.0 / j.resistance, j.threshold)
            for (d in usedDrivers) stamp(net(d.socket), ground, 1.0 / d.resistance, d.voltage)
            for ((k, battery) in batteries.withIndex()) {
                val row = n + k
                val a = net(battery.socketA)
                val b = net(battery.socketB)
                connect(a, b)
                index[a]?.let { m[it][row] += 1.0; m[row][it] += 1.0 }
                index[b]?.let { m[it][row] -= 1.0; m[row][it] -= 1.0 }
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
            if (volts.values.any { !it.isFinite() }) return Result(emptyMap(), emptyMap(), "Non-finite voltage")
            fun drop(p: PassiveComponent) = volts.getValue(net(p.socketA)) - volts.getValue(net(p.socketB))
            val next = junctions.filter {
                if (it.part.id in conducting) drop(it.part) >= it.threshold - 1e-9
                else drop(it.part) > it.threshold + 1e-9
            }.map { it.part.id }.toSet()
            if (next == conducting) {
                val wiperCurrents = mutableMapOf<String, Double>()
                val currents = active.associate { p ->
                    p.id to when (p) {
                        is PassiveComponent.Capacitor -> capacitorG(p) * (drop(p) - (previousVoltages[p.id] ?: 0.0))
                        is PassiveComponent.Resistor -> drop(p) / p.resistanceOhms
                        is PassiveComponent.Led -> if (p.id in conducting) ((drop(p) - p.forwardVoltage) / p.dynamicResistanceOhms).coerceAtLeast(0.0) else 0.0
                        is PassiveComponent.Diode -> if (p.id in conducting) ((drop(p) - p.forwardVoltage) / p.dynamicResistanceOhms).coerceAtLeast(0.0) else 0.0
                        is PassiveComponent.Potentiometer -> {
                            val w = volts.getValue(net(p.wiperSocket))
                            val ia = (volts.getValue(net(p.socketA)) - w) / p.resistanceA
                            val ib = (w - volts.getValue(net(p.socketB))) / p.resistanceB
                            wiperCurrents[p.id] = ia - ib
                            ia
                        }
                        is PassiveComponent.Battery -> m[n + batteries.indexOf(p)][size]
                        else -> 0.0
                    }
                }
                if (currents.values.any { !it.isFinite() }) return Result(emptyMap(), emptyMap(), "Non-finite current")
                return Result(volts, currents, islands = islands, wiperCurrents = wiperCurrents)
            }
            conducting = next
        }
        return Result(emptyMap(), emptyMap(), "Diode operating point did not converge")
    }
}
