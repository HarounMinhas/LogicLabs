package com.logiclabs.core.circuit

import org.junit.Assert.*
import org.junit.Test

class CircuitTopologyTest {
    @Test fun resolvesCrossBoardWiresAndIsolatedNodesWithoutImplicitGround() {
        val nodes = listOf("board2:rail", "board1:rail", "pin", "float", "ref").map(::ElectricalNode)
        val wires = listOf(CircuitConnection("board2:rail", "pin"), CircuitConnection("board1:rail", "board2:rail"))
        val topology = CircuitTopology(nodes, wires, null)
        val nets = topology.resolveNets()
        assertEquals("board1:rail", nets["pin"])
        assertEquals("float", nets["float"])
        assertEquals("ref", nets["ref"])
        assertEquals(nets, topology.copy(nodes = nodes.reversed(), ground = "ref",
            connections = wires.reversed().map { CircuitConnection(it.second, it.first) }).resolveNets())
        assertThrows(IllegalArgumentException::class.java) { topology.copy(ground = "missing").resolveNets() }
        assertThrows(IllegalArgumentException::class.java) { topology.copy(nodes = nodes.drop(1)).resolveNets() }
    }

    @Test fun compilerReportsFloatingIslandsAndRequiresExplicitReference() {
        val circuit = CircuitModel(listOf("a", "b", "c", "g").map(::ElectricalNode), emptyList(), listOf(
            ComponentInstance("r", "resistor", "R1", mapOf("a" to "a", "b" to "g")),
            ComponentInstance("s", "resistor", "R2", mapOf("a" to "b", "b" to "c"))), "g")
        fun compile(c: CircuitModel) = SpiceNetlistCompiler.compile(c, AnalysisRequest.OperatingPoint)
        assertTrue(compile(circuit).diagnostics.any { "Floating" in it })
        assertTrue(compile(circuit.copy(connections = listOf(CircuitConnection("a", "c")))).diagnostics.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { compile(circuit.copy(ground = null)) }
    }
}
