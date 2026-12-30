package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import org.junit.Assert.*
import org.junit.Test

class Ad200SimulationMappingTest {
    @Test fun `preserves legacy board and does not advance simulation`() {
        val original = BreadboardCircuit().apply {
            clockRunning = false
            addBattery(0, 5, 5.0, "battery", 0.2)
            addResistor(0, 5, 1000, "r")
            addWire(1, 6, id = "w")
        }
        val project = ProjectPersistence.serialize(original)
        val mapped = Ad200SimulationMapping.createBoard(LegacyProjectMigration.migrate(project))
        val actual = ProjectPersistence.serialize(mapped)
        assertEquals(project.components, actual.components)
        assertEquals(project.wires, actual.wires)
        assertTrue(mapped.dcResult.voltages.isEmpty())
    }

    @Test fun `rejects inconsistent nominal value`() {
        val board = BreadboardCircuit().apply { addResistor(0, 5, 1000, "r") }
        val model = LegacyProjectMigration.migrate(ProjectPersistence.serialize(board))
        val changed = model.copy(components = model.components.map { it.copy(parameters = mapOf("resistance" to 2000.0)) })
        assertThrows(IllegalArgumentException::class.java) { Ad200SimulationMapping.createBoard(changed) }
    }

    @Test fun `rejects data that loader would silently change`() {
        val project = ProjectPersistence.serialize(BreadboardCircuit()).copy(switches = listOf(true))
        val model = LegacyProjectMigration.migrate(project)
        assertThrows(IllegalArgumentException::class.java) { Ad200SimulationMapping.createBoard(model) }
    }
}
