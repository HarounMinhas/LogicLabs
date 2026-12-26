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
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes.clone().apply { this[7] = 2 }) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.decode(bytes.clone().apply { this[12] = -1 }) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(title = "µ".repeat(2049))) }
        assertThrows(IllegalArgumentException::class.java) { SharedProjectCodec.encode(project.copy(title = "\uD800")) }
    }
}
