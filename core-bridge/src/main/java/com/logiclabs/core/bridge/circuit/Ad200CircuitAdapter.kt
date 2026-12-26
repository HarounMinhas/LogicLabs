package com.logiclabs.core.bridge.circuit

import com.logiclabs.core.bridge.model.PassiveComponent
import com.logiclabs.core.bridge.netlist.NetlistDsu
import com.logiclabs.core.bridge.topology.AD200Topology
import com.logiclabs.core.circuit.CircuitConnection
import com.logiclabs.core.circuit.CircuitModel
import com.logiclabs.core.circuit.CircuitTopology
import com.logiclabs.core.circuit.ComponentInstance
import com.logiclabs.core.circuit.ElectricalNode

/**
 * Loss-aware projection of passive AD-200 circuits into the independent model.
 * Does not mutate the active circuit and refuses digital/console cases it cannot represent.
 */
object Ad200CircuitAdapter {
    data class Projection(val circuit: CircuitModel, val diagnostics: List<String>)

    data class Wiring(
        val topology: CircuitTopology,
        val pinSockets: Map<String, Map<String, Int>>,
        val consoleSockets: Set<Int>
    )

    private fun id(socket: Int) = "socket$socket"

    private fun validSocket(socket: Int) = with(AD200Topology) {
        socket in 0..TERM_SEG_A_BI || socket in TERM_SEG_B_BCD_A..TERM_SEG_B_BCD_D ||
            socket == TERM_POWER_GND || socket == TERM_POWER_VCC || socket in TERM_BOT_LED0..TERM_BOT_LED7
    }

    /** Snapshot the editor without running the solver or mutating the live DSU. */
    fun wiring(board: BreadboardCircuit, groundSocket: Int): Wiring {
        require(validSocket(groundSocket)) { "Invalid ground socket: $groundSocket" }
        require(board.wires.size <= 8192 && board.passives.size <= 1024 && board.placedChips.size <= 128) {
            "Board exceeds wiring limits"
        }
        val sockets = sortedSetOf(groundSocket)
        val connections = mutableListOf<CircuitConnection>()
        val pins = linkedMapOf<String, Map<String, Int>>()
        fun record(partId: String, mapping: Map<String, Int>) {
            require(partId.isNotBlank() && pins.put(partId, mapping) == null) { "Invalid or duplicate part ID" }
            require(mapping.values.all { it in 0 until AD200Topology.TOTAL_BREADBOARD_SOCKETS }) {
                "Invalid component socket for $partId"
            }
            sockets.addAll(mapping.values)
        }
        fun attach(a: Int, b: Int) {
            require(validSocket(a) && validSocket(b)) { "Invalid wire endpoints: $a, $b" }
            sockets.add(a)
            sockets.add(b)
            connections.add(CircuitConnection(id(a), id(b)))
        }
        for (wire in board.wires) attach(wire.startSocket, wire.endSocket)
        for (chip in board.placedChips) {
            record(chip.placedIc.id, (1..chip.model.pinCount).associate { it.toString() to chip.getPinSocket(it) })
        }
        for (part in board.passives) {
            val mapping = linkedMapOf("a" to part.socketA, "b" to part.socketB)
            if (part is PassiveComponent.Potentiometer) mapping["w"] = part.wiperSocket
            record(part.id, mapping)
            if (part is PassiveComponent.Switch && part.closed) attach(part.socketA, part.socketB)
        }
        if (board.masterPower && AD200Topology.TERM_POWER_VCC in sockets) sockets.add(AD200Topology.TERM_POWER_GND)
        val base = NetlistDsu()
        for (group in sockets.groupBy { base.find(it) }.values) {
            for (socket in group.drop(1)) attach(group.first(), socket)
        }
        return Wiring(CircuitTopology(sockets.map { ElectricalNode(id(it)) }, connections.distinct(), id(groundSocket)),
            pins, sockets.filterTo(mutableSetOf()) { it >= AD200Topology.TOTAL_BREADBOARD_SOCKETS })
    }

    fun project(board: BreadboardCircuit, groundSocket: Int): Projection {
        require(board.placedChips.isEmpty()) { "Digital ICs require mixed-signal co-simulation" }
        val wiring = wiring(board, groundSocket)
        val ground = AD200Topology.TERM_POWER_GND
        val vcc = AD200Topology.TERM_POWER_VCC
        val unsupported = wiring.consoleSockets - setOf(ground, vcc)
        require(unsupported.isEmpty()) { "Console sockets $unsupported require mixed-signal simulation" }
        val diagnostics = mutableListOf<String>()
        val instances = mutableListOf<ComponentInstance>()
        for ((index, part) in board.passives.withIndex()) {
            val pins = wiring.pinSockets.getValue(part.id)
            var params = emptyMap<String, Double>()
            val type = when (part) {
                is PassiveComponent.Resistor -> "resistor".also { params = mapOf("resistance" to part.resistanceOhms.toDouble()) }
                is PassiveComponent.Capacitor -> "capacitor".also { params = mapOf("capacitance" to part.capacitancePicoFarads * 1e-12) }
                is PassiveComponent.Battery -> "voltage".also { params = mapOf("dc" to part.voltage, "seriesResistance" to part.internalResistanceOhms) }
                is PassiveComponent.Potentiometer -> "potentiometer".also {
                    params = mapOf("resistance" to part.resistanceOhms.toDouble(), "position" to part.position)
                }
                is PassiveComponent.Diode -> "diode".also { diagnostics.add("Diode ${part.id}: educational Vf/R replaced by generic exponential model") }
                is PassiveComponent.Led -> "led".also { diagnostics.add("LED ${part.id}: educational Vf/R replaced by generic exponential model") }
                is PassiveComponent.Switch -> {
                    diagnostics.add("Switch ${part.id} projected as an ${if (part.closed) "ideal short" else "open circuit"}")
                    continue
                }
            }
            instances.add(ComponentInstance(part.id, type, "P${index + 1}", pins.mapValues { id(it.value) }, params, pins))
        }
        if (vcc in wiring.consoleSockets && board.masterPower) {
            instances.add(ComponentInstance("console-vcc", "voltage", "Vconsole",
                mapOf("a" to id(vcc), "b" to id(ground)), mapOf("dc" to 5.0, "seriesResistance" to 0.1)))
        }
        val topology = wiring.topology
        return Projection(CircuitModel(topology.nodes, topology.connections, instances, topology.ground), diagnostics)
    }
}
