package com.logiclabs.core.bridge.circuit

import com.logiclabs.core.bridge.model.PassiveComponent
import com.logiclabs.core.bridge.netlist.NetlistDsu
import com.logiclabs.core.bridge.topology.AD200Topology
import com.logiclabs.core.circuit.CircuitConnection
import com.logiclabs.core.circuit.CircuitModel
import com.logiclabs.core.circuit.ComponentInstance
import com.logiclabs.core.circuit.ElectricalNode

/**
 * Loss-aware projection of passive AD-200 circuits into the independent model.
 * Does not mutate the active circuit and refuses digital/console cases it cannot represent.
 */
object Ad200CircuitAdapter {
    data class Projection(val circuit: CircuitModel, val diagnostics: List<String>)

    fun project(board: BreadboardCircuit, groundSocket: Int): Projection {
        require(board.placedChips.isEmpty()) { "Digital ICs require mixed-signal co-simulation" }
        require(groundSocket in 0 until AD200Topology.TOTAL_NETLIST_NODES)
        val ground = AD200Topology.TERM_POWER_GND
        val vcc = AD200Topology.TERM_POWER_VCC
        val sockets = linkedSetOf(groundSocket)
        val connections = mutableListOf<CircuitConnection>()
        val dsu = NetlistDsu()
        fun id(socket: Int) = "socket$socket"
        fun attach(a: Int, b: Int) {
            sockets.add(a); sockets.add(b)
            connections.add(CircuitConnection(id(a), id(b)))
        }
        for (wire in board.wires) {
            require(listOf(wire.startSocket, wire.endSocket).all {
                it in 0 until AD200Topology.TOTAL_BREADBOARD_SOCKETS || it == ground || it == vcc
            }) { "Console signals other than DC power require mixed-signal simulation" }
            attach(wire.startSocket, wire.endSocket)
        }
        val diagnostics = mutableListOf<String>()
        val instances = mutableListOf<ComponentInstance>()
        for ((index, part) in board.passives.withIndex()) {
            sockets.add(part.socketA); sockets.add(part.socketB)
            val pins = linkedMapOf("a" to part.socketA, "b" to part.socketB)
            var params = emptyMap<String, Double>()
            val type = when (part) {
                is PassiveComponent.Resistor -> "resistor".also { params = mapOf("resistance" to part.resistanceOhms.toDouble()) }
                is PassiveComponent.Capacitor -> "capacitor".also { params = mapOf("capacitance" to part.capacitancePicoFarads * 1e-12) }
                is PassiveComponent.Battery -> "voltage".also { params = mapOf("dc" to part.voltage, "seriesResistance" to part.internalResistanceOhms) }
                is PassiveComponent.Potentiometer -> "potentiometer".also {
                    pins["w"] = part.wiperSocket; sockets.add(part.wiperSocket)
                    params = mapOf("resistance" to part.resistanceOhms.toDouble(), "position" to part.position)
                }
                is PassiveComponent.Diode -> "diode".also { diagnostics.add("Diode ${part.id}: educational Vf/R replaced by generic exponential model") }
                is PassiveComponent.Led -> "led".also { diagnostics.add("LED ${part.id}: educational Vf/R replaced by generic exponential model") }
                is PassiveComponent.Switch -> {
                    if (part.closed) attach(part.socketA, part.socketB)
                    continue
                }
            }
            instances.add(ComponentInstance(part.id, type, "P${index + 1}", pins.mapValues { id(it.value) }, params, pins))
        }
        if (vcc in sockets && board.masterPower) {
            sockets.add(ground)
            instances.add(ComponentInstance("console-vcc", "voltage", "Vconsole",
                mapOf("a" to id(vcc), "b" to id(ground)), mapOf("dc" to 5.0, "seriesResistance" to 0.1)))
        }
        for (group in sockets.groupBy { dsu.find(it) }.values) {
            for (socket in group.drop(1)) attach(group.first(), socket)
        }
        return Projection(CircuitModel(sockets.sorted().map { ElectricalNode(id(it)) },
            connections.distinct(), instances, id(groundSocket)), diagnostics)
    }
}
