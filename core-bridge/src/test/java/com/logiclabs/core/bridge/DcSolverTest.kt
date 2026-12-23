package com.logiclabs.core.bridge

import com.logiclabs.core.bridge.circuit.DcSolver
import com.logiclabs.core.bridge.model.PassiveComponent
import org.junit.Assert.*
import org.junit.Test

class DcSolverTest {
    @Test fun resistorCurrent() {
        val result = DcSolver.solve(listOf(
            PassiveComponent.Battery("b", 1, 0, 5.0),
            PassiveComponent.Resistor("r", 1, 0, 1000)
        )) { it }
        assertNull(result.error)
        assertEquals(0.005, result.currents.getValue("r"), 1e-8)
    }

    @Test fun capacitorChargeAndDischarge() {
        val resistor = PassiveComponent.Resistor("r", 1, 2, 10000)
        val capacitor = PassiveComponent.Capacitor("c", 2, 0, 100000000)
        val battery = PassiveComponent.Battery("b", 1, 0, 5.0)
        var voltage = 0.0
        repeat(100) {
            val result = DcSolver.solve(listOf(battery, resistor, capacitor), 0.01,
                mapOf("c" to voltage)) { it }
            assertNull(result.error)
            voltage = result.voltages.getValue(2) - result.voltages.getValue(0)
        }
        assertEquals(5.0 * (1.0 - Math.pow(1.01, -100.0)), voltage, 1e-6)
        val discharge = DcSolver.solve(listOf(
            PassiveComponent.Resistor("r", 2, 0, 10000), capacitor
        ), 0.01, mapOf("c" to voltage)) { it }
        assertNull(discharge.error)
        assertEquals(voltage / 1.01,
            discharge.voltages.getValue(2) - discharge.voltages.getValue(0), 1e-6)
    }
}
