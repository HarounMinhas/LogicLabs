package com.logiclabs.core.data.persistence

import com.logiclabs.core.circuit.AnalysisRequest
import com.logiclabs.core.circuit.SweepScale
import com.logiclabs.core.circuit.CircuitModel
import com.logiclabs.core.circuit.ElectricalNode
import com.logiclabs.core.bridge.circuit.Ad200CircuitAdapter
import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.circuit.ComponentInstance
import com.logiclabs.core.circuit.ModelOrigin
import com.logiclabs.core.circuit.ModelReference
import com.logiclabs.core.circuit.SpiceNetlistCompiler
import com.logiclabs.core.circuit.CircuitPin
import com.logiclabs.core.circuit.SubcircuitDefinition
import com.logiclabs.core.circuit.SubcircuitPort
import com.logiclabs.core.circuit.validateStructure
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
        for (settings in listOf(ProjectSettings(AnalysisRequest.DigitalSteps(0)), ProjectSettings(AnalysisRequest.DigitalSteps(1001)),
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
    @Test fun ad200ProjectionAppliesBoundLocalModelsForSpice() {
        val board = BreadboardCircuit()
        board.addDiode(0, 5, 0.7, 20.0, "d")
        val projected = Ad200CircuitAdapter.project(board, 0).circuit
        val model = ProjectLocalModel("local", 2, "User entry", ".model DM D(IS=1e-14)")
        val bindings = mapOf("d" to ProjectModelKey("local", 2))
        val bound = ProjectModelProjection.projectAd200(board, 0, listOf(model), bindings).circuit
        assertEquals(ModelReference("local", 2, ModelOrigin.PROJECT),
            bound.components.single { it.id == "d" }.model)
        val text = SpiceNetlistCompiler.compile(bound, AnalysisRequest.OperatingPoint).text()
        assertTrue(text.contains(".model LL_LOCAL_DM D(IS=1.0E-14)"))
        assertTrue(text.contains(" LL_LOCAL_DM\n"))
        assertFalse(text.contains(".model LL_D"))
        assertThrows(IllegalArgumentException::class.java) {
            ProjectModelProjection.apply(projected, listOf(model.copy(content = ".include file")),
                mapOf("d" to ProjectModelKey("local", 2)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProjectModelProjection.apply(projected, listOf(model), mapOf("missing" to ProjectModelKey("local", 2)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProjectModelProjection.projectAd200(board, 0, listOf(model), mapOf("missing" to ProjectModelKey("local", 2)))
        }
        assertEquals(1, ProjectModelProjection.validate(listOf(model), bindings).size)
        assertThrows(IllegalArgumentException::class.java) {
            ProjectModelProjection.validate(listOf(model, model.copy(id = "other")), emptyMap())
        }
        ProjectModelProjection.apply(projected, listOf(model),
            mapOf("d" to ProjectModelKey("local", 2)))
        val twoDiodes = projected.copy(components = projected.components +
            projected.components.single { it.id == "d" }.copy(id = "d2"))
        assertThrows(IllegalArgumentException::class.java) {
            ProjectModelProjection.apply(twoDiodes, listOf(
                model,
                model.copy(id = "other", content = ".model DM D(IS=2e-14)")
            ), mapOf("d" to ProjectModelKey("local", 2), "d2" to ProjectModelKey("other", 2)))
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
        assertTrue(SharedProjectCodec.compileWithLocalModels(decoded, AnalysisRequest.OperatingPoint).text().contains(".model LL_LOCAL_DM D(IS=1.0E-14)"))
        val engineCircuit = SharedProjectCodec.engineCircuit(decoded)
        assertEquals(ModelReference("local", 2, ModelOrigin.PROJECT),
            engineCircuit.components.single { it.id == "d" }.model)
        assertEquals(1, engineCircuit.localModels.size)
        for (length in bytes.indices) assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes.copyOf(length)) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(original.copy(modelBindings = mapOf("d" to ProjectModelKey("missing", 2)))) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(original.copy(modelBindings = mapOf("missing" to ProjectModelKey("local", 2)))) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.compileWithLocalModels(original.copy(localModels = listOf(model.copy(content = ".include file"))), AnalysisRequest.OperatingPoint) }
    }

    @Test fun localModelSourceLengthBoundary() {
        // Source length 4096 is valid
        val validModel = ProjectLocalModel("valid", 1, "a".repeat(4096), "content")
        try { SharedProjectCodec.encode(project.copy(localModels = listOf(validModel))) } catch (_: Exception) { fail("Expected success, got exception") }
        // Source length 4097 is invalid
        val oversizedModel = ProjectLocalModel("oversized", 1, "a".repeat(4097), "content")
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(localModels = listOf(oversizedModel))) }
        // Source empty is invalid
        val emptyModel = ProjectLocalModel("empty", 1, "", "content")
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(localModels = listOf(emptyModel))) }
    }

    @Test fun localModelContentOversized() {
        val oversizedModel = ProjectLocalModel("oversized", 1, "source", "x".repeat(1024 * 1024 + 1))
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(localModels = listOf(oversizedModel))) }
    }

    @Test fun modelIdLengthBoundaries() {
        // Model ID of exactly 128 characters should be valid
        val model128 = ProjectLocalModel("a".repeat(128), 1, "source", "content")
        try { SharedProjectCodec.encode(project.copy(localModels = listOf(model128))) } catch (_: Exception) { fail("128-char ID should be valid, got exception") }
        // Model ID of 129 characters should be invalid
        val model129 = ProjectLocalModel("a".repeat(129), 1, "source", "content")
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(localModels = listOf(model129))) }
        // Blank model ID should be invalid
        val blankModel = ProjectLocalModel(" ", 1, "source", "content")
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(localModels = listOf(blankModel))) }
    }

    @Test fun conflictingBuiltInBindingsAreRejected() {
        val model = ProjectLocalModel("id", 1, "source", ".model D D(IS=1e-14)")
        val part = ComponentInstance("d1", "diode", "D1",
            mapOf("a" to "n", "b" to "g"),
            model = ModelReference("id", 1, ModelOrigin.BUILT_IN))
        val circuit = CircuitModel(
            listOf(ElectricalNode("g"), ElectricalNode("n")),
            emptyList(), listOf(part), "g")
        assertThrows(IllegalArgumentException::class.java) {
            ProjectModelProjection.apply(circuit, listOf(model),
                mapOf("d1" to ProjectModelKey("id", 1)))
        }
    }

    @Test fun conflictingProjectBindingsAreRejected() {
        val model = ProjectLocalModel("id", 1, "source", ".model D D(IS=1e-14)")
        val part = ComponentInstance("d1", "diode", "D1",
            mapOf("a" to "n", "b" to "g"),
            model = ModelReference("other", 1, ModelOrigin.PROJECT))
        val circuit = CircuitModel(
            listOf(ElectricalNode("g"), ElectricalNode("n")),
            emptyList(), listOf(part), "g")
        assertThrows(IllegalArgumentException::class.java) {
            ProjectModelProjection.apply(circuit, listOf(model),
                mapOf("d1" to ProjectModelKey("id", 1)))
        }
    }

    @Test fun sharedModelBindingsAreSupported() {
        val model = ProjectLocalModel("id", 1, "source", ".model DM D(IS=1e-14)")
        val part = ComponentInstance("d1", "diode", "D1",
            mapOf("a" to "n", "b" to "g"))
        val circuit = CircuitModel(
            listOf(ElectricalNode("g"), ElectricalNode("n")),
            emptyList(),
            listOf(part, part.copy(id = "d2", reference = "D2")), "g")
        val bindings = mapOf("d1" to ProjectModelKey("id", 1),
                             "d2" to ProjectModelKey("id", 1))
        val result = ProjectModelProjection.apply(circuit, listOf(model), bindings)
        assertEquals(1, result.localModels.size)
        assertTrue(result.components.all {
            it.model == ModelReference("id", 1, ModelOrigin.PROJECT)
        })
        result.validateStructure()
        val saved = project.copy(circuit = circuit, localModels = listOf(model), modelBindings = bindings)
        val decoded = SharedProjectCodec.decode(SharedProjectCodec.encode(saved))
        assertEquals(saved, decoded)
        assertEquals(result, SharedProjectCodec.engineCircuit(decoded))
        val netlist = SharedProjectCodec.compileWithLocalModels(decoded, AnalysisRequest.OperatingPoint)
        assertEquals(1, netlist.lines.count { it.startsWith(".model LL_LOCAL_DM ") })
        assertEquals(2, netlist.lines.count { it.startsWith("D") && it.endsWith(" LL_LOCAL_DM") })
        val mismatch = saved.copy(localModels = listOf(
            ProjectLocalModel("id", 1, "source", ".model DM NPN(IS=1e-14)")))
        assertThrows(IllegalArgumentException::class.java) {
            SharedProjectCodec.compileWithLocalModels(mismatch, AnalysisRequest.OperatingPoint)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProjectModelProjection.apply(circuit, mismatch.localModels, bindings)
        }
    }

    @Test fun importedModelReferencesAreRejected() {
        val circuit = CircuitModel(
            listOf(ElectricalNode("g"), ElectricalNode("n")),
            emptyList(), emptyList(), "g")
        val definition = SubcircuitDefinition(
            reference = ModelReference("someModel", 1, ModelOrigin.PROJECT),
            name = "test",
            ports = listOf(SubcircuitPort(CircuitPin("p", "Port"), "n")),
            body = circuit
        )
        circuit.copy(subcircuits = listOf(definition)).validateStructure()
        assertThrows(IllegalArgumentException::class.java) {
            circuit.copy(subcircuits = listOf(definition.copy(
                reference = definition.reference.copy(origin = ModelOrigin.IMPORTED)
            ))).validateStructure()
        }
    }

    @Test fun modelIdExactly128CharactersPasses() {
        // Exactly 128 characters should pass all validations
        val id128 = "a".repeat(128)
        require(id128.length == 128) { "Setup failed" }
        val model = ProjectLocalModel(id128, 1, "source", "content")
        // This should not throw during encoding (ID length check)
        val bytes = SharedProjectCodec.encode(project.copy(localModels = listOf(model)))
        assertTrue(bytes.size > 0)
    }

    @Test fun modelId129CharactersFails() {
        // 129 characters should fail validation
        val id129 = "a".repeat(129)
        require(id129.length == 129) { "Setup failed" }
        val model = ProjectLocalModel(id129, 1, "source", "content")
        assertThrows(IllegalArgumentException::class.java) {
            SharedProjectCodec.encode(project.copy(localModels = listOf(model)))
        }
    }
}
