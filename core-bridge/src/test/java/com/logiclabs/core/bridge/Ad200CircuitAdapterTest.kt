package com.logiclabs.core.bridge

import com.logiclabs.core.bridge.circuit.Ad200CircuitAdapter
import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.circuit.AnalysisRequest
import com.logiclabs.core.circuit.SpiceNetlistCompiler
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
}
