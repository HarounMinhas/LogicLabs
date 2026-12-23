package com.logiclabs.core.data.persistence

import org.junit.Assert.*
import org.junit.Test

class ElectronicsShareTest {
    @Test fun electronicsRoundTrip() {
        val parts = listOf(
            SerializedComponent("r", "resistor", 0, 1, integerValue = 330),
            SerializedComponent("c", "capacitor", 2, 3, integerValue = 100000),
            SerializedComponent("l", "led", 4, 5, voltage = 2.1, dynamicResistance = 15.0),
            SerializedComponent("b", "battery", 6, 7, voltage = 9.0),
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
}
