package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.circuit.AnalysisRequest
import com.logiclabs.core.circuit.SweepScale
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorProjectMetadataTest {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private fun project(settings: ProjectSettings = ProjectSettings()) = SerializedProject(
        id = "project",
        title = "Board",
        timestampMillis = 42,
        chips = emptyList(),
        wires = emptyList(),
        switches = emptyList(),
        description = "Saved notes µ",
        settings = settings,
        localModels = listOf(ProjectLocalModel("local", 2, "User edited", ".model DM D(IS=1e-14)")),
        modelBindings = mapOf("d" to ProjectModelKey("local", 2)),
        components = listOf(SerializedComponent("d", "diode", 0, 1, voltage = 0.7, dynamicResistance = 2.0))
    )

    @Test fun editorJsonRoundTripsSettingsModelsAndBindings() {
        val scope = ProjectScopeSettings(10.0, 5.0, ProjectScopeChannels.DUAL, 7, null, 1.0)
        val analyses = listOf(null, AnalysisRequest.OperatingPoint, AnalysisRequest.DigitalSteps(12),
            AnalysisRequest.Transient(0.1, 10.0, 0.05, true),
            AnalysisRequest.AcSweep(SweepScale.OCTAVE, 25, 1.0, 1000.0),
            AnalysisRequest.DcSweep("V1", 5.0, 0.0, -0.5))
        for (analysis in analyses) {
            val original = project(ProjectSettings(analysis, scope))
            ProjectPersistence.validate(original)
            val text = json.encodeToString(SerializedProject.serializer(), original)
            val decoded = json.decodeFromString(SerializedProject.serializer(), text)
            assertEquals(original, decoded)
            assertEquals(text, json.encodeToString(SerializedProject.serializer(), decoded))
        }
    }

    @Test fun legacyJsonStaysCompactAndDecodesDefaults() {
        val legacy = SerializedProject(chips = emptyList(), wires = emptyList(), switches = emptyList())
        val text = json.encodeToString(SerializedProject.serializer(), legacy)
        for (field in listOf("description", "settings", "localModels", "modelBindings", "schematicPositions")) {
            assertFalse(text.contains("\"$field\""))
        }
        val decoded = json.decodeFromString(
            SerializedProject.serializer(),
            """{"version":2,"title":"Old","switches":[],"chips":[],"wires":[]}"""
        )
        assertEquals("Old", decoded.title)
        assertEquals("", decoded.description)
        assertEquals(ProjectSettings(), decoded.settings)
        assertTrue(decoded.localModels.isEmpty())
        assertTrue(decoded.modelBindings.isEmpty())
    }

    @Test fun unsupportedStoredModelTextRemainsReadableUntilExplicitValidation() {
        val unsupported = project().copy(localModels = listOf(
            ProjectLocalModel("local", 2, "Imported", ".include forbidden.lib")
        ))
        val text = json.encodeToString(SerializedProject.serializer(), unsupported)
        val decoded = json.decodeFromString(SerializedProject.serializer(), text)
        ProjectPersistence.validate(decoded)
        assertEquals(unsupported, decoded)
        assertThrows(IllegalArgumentException::class.java) {
            SharedProjectCodec.validateLocalModels(LegacyProjectMigration.toEnvelope(decoded))
        }
    }

    @Test fun envelopeBridgePreservesBindingsAcrossVersions() {
        val board = project(ProjectSettings(AnalysisRequest.OperatingPoint,
            ProjectScopeSettings(10.0, 5.0, ProjectScopeChannels.CH1, 0, null, 1.0)))
        val envelope = LegacyProjectMigration.toEnvelope(board)
        val bytes = SharedProjectCodec.encode(envelope)
        assertEquals(4, bytes[7].toInt())
        val decoded = SharedProjectCodec.decode(bytes)
        assertEquals(envelope, decoded)
        assertEquals(board, LegacyProjectMigration.fromEnvelope(decoded))
    }

    @Test fun invalidMetadataIsRejectedAtTheEditorBoundary() {
        val badBinding = project().copy(modelBindings = mapOf("missing" to ProjectModelKey("local", 2)))
        assertThrows(IllegalArgumentException::class.java) { ProjectPersistence.validate(badBinding) }
        val badModel = project().copy(localModels = listOf(
            ProjectLocalModel("local", 2, "User edited", "x".repeat(1024 * 1024 + 1))
        ))
        assertThrows(IllegalArgumentException::class.java) { ProjectPersistence.validate(badModel) }
        val badJson = """{"version":2,"chips":[],"wires":[],"switches":[],"settings":{"analysis":{"kind":"unknown"}}}"""
        assertThrows(IllegalArgumentException::class.java) {
            json.decodeFromString(SerializedProject.serializer(), badJson)
        }
        val badScope = """{"version":2,"chips":[],"wires":[],"switches":[],"settings":{"scope":{"timePerDivisionMs":10.0,"voltsPerDivision":5.0,"channels":"DUAL","probe1Socket":2048,"acquisitionIntervalMs":1.0}}}"""
        assertThrows(IllegalArgumentException::class.java) {
            json.decodeFromString(SerializedProject.serializer(), badScope)
        }
    }

    @Test fun schematicPositionsRoundTripAndArePrunedWithRemovedComponents() {
        val position = ProjectSchematicPosition(2.5, -3.0, 90)
        val board = project().let { it.copy(
            schematicPositions = mapOf("d" to position),
            settings = ProjectSettings(AnalysisRequest.OperatingPoint)
        ) }
        ProjectPersistence.validate(board)
        val text = json.encodeToString(SerializedProject.serializer(), board)
        val decoded = json.decodeFromString(SerializedProject.serializer(), text)
        assertEquals(board, decoded)
        val envelope = LegacyProjectMigration.toEnvelope(decoded)
        assertEquals(position, envelope.circuit.components.single().schematicPosition?.let(ProjectSchematicPosition::from))
        val roundTrip = LegacyProjectMigration.fromEnvelope(SharedProjectCodec.decode(SharedProjectCodec.encode(envelope)))
        assertEquals(board, roundTrip)
        val circuit = BreadboardCircuit()
        val pruned = ProjectPersistence.serialize(circuit, "Updated", "lab", board)
        assertTrue(pruned.schematicPositions.isEmpty())
        circuit.addDiode(0, 1, 0.7, 2.0, "d")
        assertEquals(mapOf("d" to position),
            ProjectPersistence.serialize(circuit, "Updated", "lab", board).schematicPositions)
        assertThrows(IllegalArgumentException::class.java) {
            ProjectPersistence.validate(board.copy(schematicPositions = mapOf("missing" to position)))
        }
        val invalid = """{"version":2,"chips":[],"wires":[],"switches":[],"schematicPositions":{"d":{"x":1.0,"y":2.0}}}"""
        assertThrows(IllegalArgumentException::class.java) {
            ProjectPersistence.validate(json.decodeFromString(SerializedProject.serializer(), invalid))
        }
    }

    @Test fun serializePreservesLoadedEditorMetadataAndDropsStaleBindings() {
        val metadata = project().copy(modelBindings = emptyMap())
        val circuit = BreadboardCircuit()
        val saved = ProjectPersistence.serialize(circuit, "Updated", "lab", metadata)
        assertEquals("Updated", saved.title)
        assertEquals(metadata.description, saved.description)
        assertEquals(metadata.settings, saved.settings)
        assertEquals(metadata.localModels, saved.localModels)
        assertEquals(metadata.modelBindings, saved.modelBindings)
        val withBinding = project()
        val removed = ProjectPersistence.serialize(circuit, "Updated", "lab", withBinding)
        assertTrue(removed.modelBindings.isEmpty())
        assertEquals(withBinding.localModels, removed.localModels)
        circuit.addDiode(0, 1, 0.7, 2.0, "d")
        val kept = ProjectPersistence.serialize(circuit, "Updated", "lab", withBinding)
        assertEquals(withBinding.modelBindings, kept.modelBindings)
        ProjectPersistence.validate(kept)
        val plain = ProjectPersistence.serialize(circuit, "Plain")
        assertEquals("", plain.description)
        assertEquals(ProjectSettings(), plain.settings)
    }
}
