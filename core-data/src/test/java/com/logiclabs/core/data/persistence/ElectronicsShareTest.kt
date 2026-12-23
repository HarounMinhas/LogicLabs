package com.logiclabs.core.data.persistence

import org.junit.Assert.*
import org.junit.Test

class ElectronicsShareTest {
    @Test fun electronicsRoundTrip() {
        val parts = listOf(
            SerializedComponent("r", "resistor", 0, 1, integerValue = 330),
            SerializedComponent("c", "capacitor", 2, 3, integerValue = 100000),
            SerializedComponent("l", "led", 4, 5, voltage = 2.1, dynamicResistance = 15.0),
            SerializedComponent("b", "battery", 6, 7, voltage = 9.0, internalResistance = 0.8),
            SerializedComponent("d", "diode", 11, 12, voltage = 0.7, dynamicResistance = 2.0),
            SerializedComponent("p", "potentiometer", 15, 20, integerValue = 10000, wiperSocket = 25, position = 0.25),
            SerializedComponent("s", "switch", 8, 9, closed = true)
        )
        val project = SerializedProject(chips = emptyList(), wires = emptyList(),
            switches = List(8) { false }, components = parts)
        val decoded = CircuitShareBytecode.decodeToProject(CircuitShareBytecode.encode(project))
        assertEquals(parts.map { it.copy(id = "") }, decoded.components.map { it.copy(id = "") })
    }

    @Test fun legacyRoundTrip() {
        val project = SerializedProject(chips = emptyList(), wires = emptyList(), switches = List(8) { false })
        val code = CircuitShareBytecode.encode(project)
        assertTrue(CircuitShareBytecode.validate(code).isValid)
        assertTrue(CircuitShareBytecode.decodeToProject(code).components.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidResistanceRejected() {
        val project = SerializedProject(chips = emptyList(), wires = emptyList(), switches = List(8) { false },
            components = listOf(SerializedComponent("r", "resistor", 0, 1, integerValue = -1)))
        CircuitShareBytecode.encode(project)
    }

    @Test fun v2BatteryDefaultsToIdeal() {
        val raw = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(raw).use {
            it.write(CircuitShareBytecode.MAGIC_HEADER)
            it.writeByte(2)
            it.writeByte(0)
            it.writeByte(3)
            it.writeFloat(1f)
            it.writeByte(0)
            it.writeShort(0)
            it.writeShort(1)
            it.writeUTF("battery")
            it.writeShort(0)
            it.writeShort(5)
            it.writeLong(0)
            it.writeDouble(9.0)
            it.writeDouble(20.0)
            it.writeBoolean(false)
        }
        val packed = java.io.ByteArrayOutputStream()
        java.util.zip.DeflaterOutputStream(packed).use { it.write(raw.toByteArray()) }
        val code = CircuitShareBytecode.PREFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(packed.toByteArray())
        val battery = CircuitShareBytecode.decodeToProject(code).components.single()
        assertEquals(0.0, battery.internalResistance, 0.0)
    }

    @Test fun liveCircuitPersistence() {
        val circuit = com.logiclabs.core.bridge.circuit.BreadboardCircuit()
        circuit.addBattery(0, 5, 9.0, internalResistanceOhms = 0.8)
        circuit.addDiode(10, 15, 0.7, 2.0)
        circuit.addPotentiometer(20, 25, 30, 10000, 0.25)
        val project = ProjectPersistence.serialize(circuit)
        val restored = com.logiclabs.core.bridge.circuit.BreadboardCircuit()
        ProjectPersistence.deserialize(project, restored)
        assertEquals(circuit.passives, restored.passives)
    }
    @Test fun malformedProjectDoesNotReplaceActiveBoard() {
        val circuit = com.logiclabs.core.bridge.circuit.BreadboardCircuit()
        circuit.addResistor(0, 5, 1000, "keep")
        val malformed = SerializedProject(chips = emptyList(), wires = emptyList(), switches = emptyList(),
            components = listOf(SerializedComponent("bad", "potentiometer", 0, 5, integerValue = 1000)))
        assertThrows(IllegalArgumentException::class.java) {
            ProjectPersistence.deserialize(malformed, circuit)
        }
        assertEquals("keep", circuit.passives.single().id)
    }

    @Test fun invalidClockAndOversizedShareAreRejected() {
        val p = SerializedProject(chips = emptyList(), wires = emptyList(), switches = emptyList(),
            clockFrequencyHz = Double.NaN)
        assertThrows(IllegalArgumentException::class.java) { CircuitShareBytecode.encode(p) }
        assertFalse(CircuitShareBytecode.validate(CircuitShareBytecode.PREFIX + "A".repeat(2700001)).isValid)
    }

    @Test fun jsonVersionAndSwitchDefaults() {
        val circuit = com.logiclabs.core.bridge.circuit.BreadboardCircuit()
        circuit.addResistor(0, 5)
        assertEquals(3, ProjectPersistence.serialize(circuit).version)
        circuit.switches.fill(true)
        ProjectPersistence.deserialize(SerializedProject(version = 1, chips = emptyList(), wires = emptyList(),
            switches = listOf(true)), circuit)
        assertTrue(circuit.switches[0])
        assertFalse(circuit.switches[1])
    }
}
