package com.logiclabs.core.data.persistence

import com.logiclabs.core.circuit.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Base64
import java.util.zip.DeflaterOutputStream

class LegacyProjectMigrationTest {
    private val migration = LegacyProjectMigration
    private fun roundTrip(model: CircuitModel): SerializedProject {
        val decoded = CircuitProjectCodec.decode(CircuitProjectCodec.encode(model))
        assertEquals(model, decoded)
        return migration.exportLegacy(decoded)
    }

    @Test fun jsonVersionsKeepIdsAndConsoleDefaults() {
        for (version in 1..3) {
            val console = if (version == 1) "" else ""","masterPower":false,"clockFrequencyHz":2.5,"clockRunning":false"""
            val parts = if (version < 3) "" else ""","components":[{"id":"s","kind":"switch","socketA":1,"socketB":6,"closed":true}]"""
            val text = """{"version":$version,"id":"lab","timestampMillis":17,"title":"Test","switches":[true],
                "chips":[{"id":"ic","partNumber":"7400","trench":1,"startColumn":2,"isRotated180":true}],
                "wires":[{"id":"w","startSocket":1896,"endSocket":8,"colorName":"BLUE","isManhattan":true}]$console$parts}"""
            val model = migration.importText(text)
            assertEquals(14, model.components.first().pins.size)
            assertEquals(Json.decodeFromString<SerializedProject>(text), roundTrip(model))
        }
    }

    private fun fixture(version: Int): ByteArray {
        val raw = ByteArrayOutputStream()
        DataOutputStream(raw).use {
            it.writeBytes("LLCB")
            it.writeByte(version)
            it.writeByte(5)
            it.writeByte(2)
            it.writeFloat(4.5f)
            it.write(byteArrayOf(1, 0, 1, 4, 1))
            it.writeShort(1)
            it.writeShort(1896)
            it.writeShort(7)
            it.writeByte(1)
            it.writeByte(1)
            if (version >= 2) {
                it.writeShort(1)
                it.writeUTF("battery")
                it.writeShort(0)
                it.writeShort(5)
                it.writeLong(0)
                it.writeDouble(9.0)
                it.writeDouble(20.0)
                it.writeBoolean(false)
                if (version >= 3) {
                    it.writeDouble(0.25)
                    it.writeShort(-1)
                    it.writeDouble(0.5)
                }
            }
        }
        return raw.toByteArray()
    }

    @Test fun independentLlcbAndLogicFixturesProduceStableProjects() {
        for (version in 1..3) {
            val raw = fixture(version)
            val packed = ByteArrayOutputStream()
            DeflaterOutputStream(packed).use { it.write(raw) }
            val code = "LOGIC-" + Base64.getUrlEncoder().withoutPadding().encodeToString(packed.toByteArray())
            val model = migration.importLlcb(raw)
            assertEquals(model, migration.importText(code))
            val restored = roundTrip(model)
            assertEquals("ic-0", restored.chips.single().id)
            assertEquals("wire-0", restored.wires.single().id)
            assertEquals(4.5, restored.clockFrequencyHz, 0.0)
            assertFalse(restored.masterPower)
            assertTrue(restored.switches[2])
            if (version > 1) assertEquals(if (version == 3) 0.25 else 0.0,
                restored.components.single().internalResistance, 0.0)
        }
    }

    @Test fun preservesAllEducationalValuesAndLongPrecision() {
        val project = SerializedProject(chips = emptyList(), wires = emptyList(), switches = emptyList(), version = 3,
            components = listOf(
                SerializedComponent("r", "resistor", 0, 1, integerValue = Long.MAX_VALUE),
                SerializedComponent("c", "capacitor", 2, 3, integerValue = 47000),
                SerializedComponent("led", "led", 4, 5, voltage = 2.2, dynamicResistance = 15.0),
                SerializedComponent("b", "battery", 6, 7, voltage = 9.0, internalResistance = 0.8),
                SerializedComponent("d", "diode", 11, 12, voltage = 0.7, dynamicResistance = 2.0),
                SerializedComponent("p", "potentiometer", 15, 20, integerValue = 10000, wiperSocket = 25, position = 0.25),
                SerializedComponent("s", "switch", 8, 9, closed = true)))
        val model = migration.migrate(project)
        assertEquals(project, roundTrip(model))
        assertEquals(47e-9, model.components[1].parameters.getValue("capacitance"), 1e-20)
        assertThrows(IllegalArgumentException::class.java) { SpiceNetlistCompiler.compile(model, AnalysisRequest.OperatingPoint) }
        val positioned = model.copy(components = model.components.map {
            it.copy(schematicPosition = CircuitPosition(2.0, 0.0))
        })
        val exported = migration.exportLegacy(positioned)
        assertEquals(setOf(ProjectSchematicPosition(2.0, 0.0)), exported.schematicPositions.values.toSet())
        assertEquals(positioned, migration.migrate(exported))
    }

    @Test fun rejectsUnknownAndTruncatedPayloads() {
        assertThrows(IllegalArgumentException::class.java) { migration.importLlcb(fixture(4)) }
        assertThrows(IllegalArgumentException::class.java) { migration.importLlcb(fixture(3).dropLast(1).toByteArray()) }
        assertThrows(IllegalArgumentException::class.java) {
            migration.importText("""{"version":4,"switches":[],"wires":[],"chips":[]}""")
        }
        val bytes = CircuitProjectCodec.encode(migration.importLlcb(fixture(3)))
        bytes[7] = 5
        assertThrows(IllegalArgumentException::class.java) { CircuitProjectCodec.decode(bytes) }
    }
}
