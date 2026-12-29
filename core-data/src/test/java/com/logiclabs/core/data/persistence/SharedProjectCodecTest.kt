package com.logiclabs.core.data.persistence

import com.logiclabs.core.circuit.AnalysisRequest
import com.logiclabs.core.circuit.SweepScale
import com.logiclabs.core.circuit.CircuitModel
import com.logiclabs.core.circuit.ElectricalNode
import org.junit.Assert.*
import org.junit.Test

class SharedProjectCodecTest {
    private val project = SharedProject(CircuitModel(listOf(ElectricalNode("g")), emptyList(), emptyList(), "g"),
        "Lab µ", "A saved description")

    @Test fun metadataAndCircuitRoundTripDeterministically() {
        val bytes = SharedProjectCodec.encode(project)
        assertEquals(project, SharedProjectCodec.decode(bytes))
        assertArrayEquals(bytes, SharedProjectCodec.encode(SharedProjectCodec.decode(bytes)))
    }

    @Test fun malformedAndOversizedInputsAreRejected() {
        val bytes = SharedProjectCodec.encode(project)
        for (length in bytes.indices) {
            assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes.copyOf(length)) }
        }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes + 0) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes.clone().apply { this[7] = 5 }) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes.clone().apply { this[12] = -1 }) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(title = "µ".repeat(2049))) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(title = "\uD800")) }
    }
    @Test fun localModelsRoundTripAndLegacyEnvelopeRemainsReadable() {
        val withModels = project.copy(localModels = listOf(
            ProjectLocalModel("diode", 1, "Vendor data sheet", ".model D D(Is=1e-14)"),
            ProjectLocalModel("diode", 2, "User edited", "µ model")
        ))
        val bytes = SharedProjectCodec.encode(withModels)
        assertEquals(2, bytes[7].toInt())
        assertEquals(withModels, SharedProjectCodec.decode(bytes))
        assertArrayEquals(bytes, SharedProjectCodec.encode(SharedProjectCodec.decode(bytes)))
        assertEquals(1, SharedProjectCodec.encode(project)[7].toInt())
        assertEquals(project, SharedProjectCodec.decode(SharedProjectCodec.encode(project)))
        for (length in bytes.indices) {
            assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes.copyOf(length)) }
        }
    }

    @Test fun invalidLocalModelsAreRejected() {
        val model = ProjectLocalModel("model", 1, "source", "content")
        for (models in listOf(listOf(model, model), listOf(model.copy(id = " ")),
            listOf(model.copy(version = 0)), listOf(model.copy(source = "")),
            listOf(model.copy(content = "x".repeat(1024 * 1024 + 1))), List(129) { model.copy(id = "$it") })) {
            assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(localModels = models)) }
        }
    }
    @Test fun analysisAndScopeSettingsRoundTrip() {
        val scope = ProjectScopeSettings(10.0, 5.0, ProjectScopeChannels.DUAL, 7, null, 1.0)
        val analyses = listOf(AnalysisRequest.OperatingPoint, AnalysisRequest.DigitalSteps(12),
            AnalysisRequest.Transient(0.1, 10.0, 0.05, true),
            AnalysisRequest.AcSweep(SweepScale.OCTAVE, 25, 1.0, 1000.0),
            AnalysisRequest.DcSweep("V1", 5.0, 0.0, -0.5))
        for (analysis in analyses) {
            val original = project.copy(settings = ProjectSettings(analysis, scope),
                localModels = listOf(ProjectLocalModel("d", 1, "source", ".model D D(IS=1e-14)")))
            val bytes = SharedProjectCodec.encode(original)
            assertEquals(3, bytes[7].toInt())
            assertEquals(original, SharedProjectCodec.decode(bytes))
            for (length in bytes.indices) assertThrows(IllegalArgumentException::class.java) {
                SharedProjectCodec.decode(bytes.copyOf(length))
            }
        }
    }

    @Test fun invalidSettingsAreRejected() {
        val scope = ProjectScopeSettings(10.0, 5.0, ProjectScopeChannels.CH1, 0, null, 1.0)
        for (settings in listOf(ProjectSettings(AnalysisRequest.DigitalSteps(0)),
            ProjectSettings(AnalysisRequest.Transient(Double.NaN, 1.0)),
            ProjectSettings(AnalysisRequest.AcSweep(SweepScale.LINEAR, 1, 10.0, 1.0)),
            ProjectSettings(AnalysisRequest.DcSweep("V1", 0.0, 1.0, -1.0)),
            ProjectSettings(scope = scope.copy(probe1Socket = 2048)),
            ProjectSettings(scope = scope.copy(voltsPerDivision = Double.POSITIVE_INFINITY)))) {
            assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(settings = settings)) }
        }
        val bytes = SharedProjectCodec.encode(project.copy(settings = ProjectSettings(scope = scope)))
        // A v3 project with no analysis starts settings after the empty model count.
        val scopeFlag = bytes.size - 34
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes.clone().apply { this[scopeFlag] = 2 }) }
    }
    @Test fun storedModelsRequireExplicitValidationBeforeUse() {
        val valid = project.copy(localModels = listOf(ProjectLocalModel("id", 1, "source", ".model D1 D(IS=1e-14)")))
        val decoded = SharedProjectCodec.decode(SharedProjectCodec.encode(valid))
        assertEquals("D1", SharedProjectCodec.validateLocalModels(decoded).single().name)
        val unsupported = valid.copy(localModels = listOf(ProjectLocalModel("id", 1, "source", ".include file")))
        assertEquals(unsupported, SharedProjectCodec.decode(SharedProjectCodec.encode(unsupported)))
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.validateLocalModels(unsupported) }
    }
    @Test fun legacyEnvelopeBridgePreservesEditorMetadataAndRejectsMismatchedTitle() {
        val board = SerializedProject(id = "project", title = "Board", timestampMillis = 42,
            chips = emptyList(), wires = emptyList(), switches = emptyList(),
            description = "notes",
            settings = ProjectSettings(AnalysisRequest.OperatingPoint,
                ProjectScopeSettings(10.0, 5.0, ProjectScopeChannels.DUAL, 7, null, 1.0)),
            localModels = listOf(ProjectLocalModel("m", 1, "source", ".model D D(IS=1)")))
        val envelope = LegacyProjectMigration.toEnvelope(board)
        assertEquals("notes", envelope.description)
        assertEquals(board.settings, envelope.settings)
        assertEquals(board.localModels, envelope.localModels)
        val decoded = SharedProjectCodec.decode(SharedProjectCodec.encode(envelope))
        assertEquals(board, LegacyProjectMigration.fromEnvelope(decoded))
        assertThrows(IllegalArgumentException::class.java) {
            LegacyProjectMigration.fromEnvelope(decoded.copy(title = "changed"))
        }
    }
    @Test fun modelBindingsRoundTripAndCompileFromStoredText() {
        val circuit = CircuitModel(listOf(ElectricalNode("g"), ElectricalNode("n")), emptyList(), listOf(
            com.logiclabs.core.circuit.ComponentInstance("d", "diode", "D1", mapOf("a" to "n", "b" to "g")),
            com.logiclabs.core.circuit.ComponentInstance("v", "voltage", "V1", mapOf("a" to "n", "b" to "g"))
        ), "g")
        val model = ProjectLocalModel("local", 2, "source", ".model DM D(IS=1e-14)")
        val original = project.copy(circuit = circuit, localModels = listOf(model),
            modelBindings = mapOf("d" to ProjectModelKey("local", 2)))
        val bytes = SharedProjectCodec.encode(original)
        assertEquals(4, bytes[7].toInt())
        val decoded = SharedProjectCodec.decode(bytes)
        assertEquals(original, decoded)
        assertArrayEquals(bytes, SharedProjectCodec.encode(decoded))
        assertTrue(SharedProjectCodec.compileWithLocalModels(decoded, AnalysisRequest.OperatingPoint).text().contains(".model DM D(IS=1.0E-14)"))
        for (length in bytes.indices) assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes.copyOf(length)) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(original.copy(modelBindings = mapOf("d" to ProjectModelKey("missing", 2)))) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(original.copy(modelBindings = mapOf("missing" to ProjectModelKey("local", 2)))) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.compileWithLocalModels(original.copy(localModels = listOf(model.copy(content = ".include file"))), AnalysisRequest.OperatingPoint) }
    }
}
