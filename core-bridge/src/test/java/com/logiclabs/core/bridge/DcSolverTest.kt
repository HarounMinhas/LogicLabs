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

    @Test fun batteryInternalResistance() {
        val result = DcSolver.solve(listOf(
            PassiveComponent.Battery("b", 1, 0, 5.0, 100.0),
            PassiveComponent.Resistor("r", 1, 0, 100)
        )) { it }
        assertNull(result.error)
        assertEquals(2.5, result.voltageBetween(1, 0)!!, 1e-6)
        assertEquals(0.025, result.currents.getValue("r"), 1e-8)
    }

    @Test fun diodeForwardAndReverse() {
        val battery = PassiveComponent.Battery("b", 1, 0, 5.0)
        val resistor = PassiveComponent.Resistor("r", 1, 2, 1000)
        val diode = PassiveComponent.Diode("d", 2, 0)
        val forward = DcSolver.solve(listOf(battery, resistor, diode)) { it }
        assertNull(forward.error)
        assertEquals(4.3 / 1002, forward.currents.getValue("d"), 1e-8)
        val reverse = DcSolver.solve(listOf(battery, resistor, diode.copy(socketA = 0, socketB = 2))) { it }
        assertNull(reverse.error)
        assertEquals(0.0, reverse.currents.getValue("d"), 1e-12)
    }

    @Test fun loadedPotentiometer() {
        val result = DcSolver.solve(listOf(
            PassiveComponent.Battery("b", 1, 0, 5.0),
            PassiveComponent.Potentiometer("p", 1, 0, 2, 10000, 0.5),
            PassiveComponent.Resistor("r", 2, 0, 5000)
        )) { it }
        assertNull(result.error)
        assertEquals(5.0 / 3.0, result.voltageBetween(2, 0)!!, 1e-6)
        assertEquals((5.0 / 3.0) / 5000, result.wiperCurrents.getValue("p"), 1e-8)
    }

    @Test fun consoleDriverAndFloatingMeasurement() {
        val result = DcSolver.solve(listOf(
            PassiveComponent.Resistor("r", 1, 2, 1000),
            PassiveComponent.Resistor("floating", 3, 4, 1000)
        ), referenceSocket = 2, drivers = listOf(DcSolver.Driver(1, 5.0, 50.0))) { it }
        assertNull(result.error)
        assertEquals(5.0 * 1000 / 1050, result.voltageBetween(1, 2)!!, 1e-6)
        assertNull(result.voltageBetween(1, 3))
    }

    @Test fun mixedSignalInputAndOverload() {
        val circuit = com.logiclabs.core.bridge.circuit.BreadboardCircuit()
        val g = com.logiclabs.core.bridge.topology.AD200Topology.TERM_POWER_GND
        val v = com.logiclabs.core.bridge.topology.AD200Topology.TERM_POWER_VCC
        circuit.addWire(v, 0)
        circuit.addWire(g, 10)
        circuit.addResistor(0, 5, 1000)
        circuit.addResistor(5, 10, 1000)
        circuit.step()
        assertEquals(com.logiclabs.core.bridge.model.ElectricalLevel.HIGH, circuit.getSocketLevel(5))
        assertEquals(2.5, circuit.voltageBetween(5, g)!!, 0.01)
        circuit.addResistor(0, 10, 10)
        circuit.step()
        assertTrue(circuit.overloadWarnings().any { it.contains("Resistor") })
    }

    @Test fun conflictingIdealSourceReportsError() {
        val result = DcSolver.solve(listOf(PassiveComponent.Battery("b", 1, 1, 5.0))) { it }
        assertNotNull(result.error)
    }
    @Test fun editedCapacitorDoesNotReuseCharge() {
        val circuit = com.logiclabs.core.bridge.circuit.BreadboardCircuit()
        circuit.masterPower = false
        circuit.addBattery(0, 10, 5.0)
        circuit.addResistor(0, 5, 10000)
        circuit.addCapacitor(5, 10, 100000000, "c")
        repeat(100) { circuit.step(0.01) }
        val charged = circuit.voltageBetween(5, 10)!!
        assertEquals(5.0 * (1.0 - Math.pow(1.01, -100.0)), charged, 1e-6)
        circuit.rotatePassive("c")
        assertTrue(circuit.voltageBetween(5, 10)!! < 0.01)
        circuit.step(1.0)
        circuit.removePassive("c")
        circuit.addCapacitor(5, 10, 100000000, "c")
        circuit.step(0.001)
        assertTrue(circuit.voltageBetween(5, 10)!! < 0.01)
        circuit.resetAnalogState()
        circuit.step(0.001)
        assertEquals(5.0 / 1001.0, circuit.voltageBetween(5, 10)!!, 1e-8)
    }

    @Test fun closedSwitchConductsButResistorDoesNotShort() {
        val circuit = com.logiclabs.core.bridge.circuit.BreadboardCircuit()
        circuit.addResistor(0, 5, 1000)
        assertFalse(circuit.dsu.areConnected(0, 5))
        val s = circuit.addSwitch(5, 10)
        assertFalse(circuit.dsu.areConnected(5, 10))
        circuit.setSwitchClosed(s.id, true)
        assertTrue(circuit.dsu.areConnected(5, 10))
        circuit.setSwitchClosed(s.id, false)
        assertFalse(circuit.dsu.areConnected(5, 10))
    }

    @Test fun invalidDriverAndDuplicateIdReturnError() {
        val r = PassiveComponent.Resistor("r", 1, 0, 1000)
        assertNotNull(DcSolver.solve(listOf(r), referenceSocket = 0,
            drivers = listOf(DcSolver.Driver(1, 5.0, 0.0))) { it }.error)
        assertNotNull(DcSolver.solve(listOf(r, r)) { it }.error)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidCapacitorIsRejectedAtConstruction() {
        PassiveComponent.Capacitor("c", 1, 0, 0)
    }
}
