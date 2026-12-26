package com.logiclabs.core.bridge

import com.logiclabs.core.bridge.circuit.Ad200CircuitAdapter
import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.circuit.AnalysisRequest
import com.logiclabs.core.circuit.SpiceNetlistCompiler
import com.logiclabs.core.bridge.topology.AD200Topology as Board
import org.junit.Assert.*
import org.junit.Test

class Ad200CircuitAdapterTest {
    @Test fun rowsWiresAndWiperPreserved() {
        val board = BreadboardCircuit()
        board.masterPower = false
        board.addBattery(0, 10, 5.0)
        board.addPotentiometer(1, 11, 5, 10000)
        board.addWire(6, 15)
        board.addResistor(16, 12, 1000)
        val model = Ad200CircuitAdapter.project(board, 10).circuit
        val compiled = SpiceNetlistCompiler.compile(model, AnalysisRequest.OperatingPoint)
        assertEquals(compiled.nodeNames["socket0"], compiled.nodeNames["socket1"])
        assertEquals("0", compiled.nodeNames["socket12"])
        assertEquals(compiled.nodeNames["socket5"], compiled.nodeNames["socket16"])
        assertNotEquals(compiled.nodeNames["socket0"], compiled.nodeNames["socket5"])
        assertEquals(3, model.components.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun digitalIsNotSilentlyDropped() {
        val board = BreadboardCircuit()
        board.addChip("7400", 1, 2)
        Ad200CircuitAdapter.project(board, 0)
    }

    @Test fun railsAndSwitchedNetsMatchThePhysicalBoard() {
        val board = BreadboardCircuit()
        val rails = (0 until Board.RAIL_COUNT).map { Board.railSocket(it, 0) }
        rails.forEachIndexed { index, socket ->
            board.addWire(socket, index * 5)
            board.addWire(Board.railSocket(index, 87), 320 + index * 5)
        }
        board.addSwitch(1, 6, closed = true)
        board.addSwitch(11, 16, closed = false)
        val projection = Ad200CircuitAdapter.project(board, rails.last())
        val nets = Ad200CircuitAdapter.wiring(board, rails.last()).topology.resolveNets()
        assertEquals(2, projection.diagnostics.size)
        assertEquals("socket${rails.last()}", projection.circuit.ground)
        for (index in rails.indices) {
            assertEquals(nets.getValue("socket${index * 5}"), nets.getValue("socket${320 + index * 5}"))
        }
        assertEquals(nets["socket0"], nets["socket5"])
        assertEquals(6, rails.map { nets.getValue("socket$it") }.distinct().size)
    }

    @Test fun digitalPinsAndConsoleMirrorsAreVisibleWithoutApproximatingThemInSpice() {
        val board = BreadboardCircuit()
        val chip = board.addChip("7400", 1, 2, isRotated180 = true, id = "gate")
        board.addWire(chip.getPinSocket(1), Board.TERM_LED0)
        board.addWire(Board.TERM_BOT_LED0, Board.TERM_CLK)
        val wiring = Ad200CircuitAdapter.wiring(board, Board.TERM_POWER_GND)
        val nets = wiring.topology.resolveNets()
        for (pin in 1..14) assertEquals(chip.getPinSocket(pin), wiring.pinSockets.getValue("gate")[pin.toString()])
        assertEquals(nets.getValue("socket${chip.getPinSocket(1)}"), nets.getValue("socket${Board.TERM_CLK}"))
        assertThrows(IllegalArgumentException::class.java) { Ad200CircuitAdapter.project(board, 0) }
    }

    @Test fun consoleSignalsCannotBeDroppedOrUsedAsAnalogGround() {
        val board = BreadboardCircuit()
        for (socket in (Board.TERM_SW0..Board.TERM_SEG_A_BI) + (Board.TERM_SEG_B_BCD_A..Board.TERM_SEG_B_BCD_D) +
            (Board.TERM_BOT_LED0..Board.TERM_BOT_LED7)) {
            assertTrue(socket in Ad200CircuitAdapter.wiring(board, socket).consoleSockets)
            assertThrows(IllegalArgumentException::class.java) { Ad200CircuitAdapter.project(board, socket) }
        }
        assertThrows(IllegalArgumentException::class.java) { Ad200CircuitAdapter.wiring(board, Board.TOTAL_ACTIVE_SOCKETS) }
        board.addWire(Board.TERM_SW0, 0)
        assertThrows(IllegalArgumentException::class.java) { Ad200CircuitAdapter.project(board, 0) }
    }

    @Test fun dcConsoleSourceFollowsMasterPower() {
        val board = BreadboardCircuit()
        board.addWire(Board.TERM_POWER_VCC, 0)
        board.addWire(Board.TERM_POWER_GND, 5)
        board.addResistor(1, 6)
        fun model() = Ad200CircuitAdapter.project(board, Board.TERM_POWER_GND).circuit
        val powered = model()
        val compiled = SpiceNetlistCompiler.compile(powered, AnalysisRequest.OperatingPoint)
        assertEquals("0", compiled.nodeNames["socket6"])
        assertEquals(0.1, powered.components.single { it.typeId == "voltage" }.parameters["seriesResistance"])
        board.masterPower = false
        assertEquals(listOf("resistor"), model().components.map { it.typeId })
    }
}
