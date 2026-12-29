package com.logiclabs.core.data.persistence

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
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes.clone().apply { this[7] = 3 }) }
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
}
