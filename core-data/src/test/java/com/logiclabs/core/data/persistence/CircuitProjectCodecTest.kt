package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.circuit.*
import org.junit.Assert.*
import org.junit.Test

class CircuitProjectCodecTest {
    private val nodes = listOf(ElectricalNode("s", "µ supply"), ElectricalNode("g"), ElectricalNode("alias"))
    private val pins = mapOf("b" to "g", "a" to "s")
    private val resistor = ComponentInstance("stable", "resistor", "R1", pins, mapOf("resistance" to 470.25),
        mapOf("a" to 0, "b" to 5), CircuitPosition(-1.5, 2.0, 90), breadboardPosition = CircuitPosition(3.0, 4.0, 180))
    private val root = CircuitModel(nodes, listOf(CircuitConnection("s", "alias")), listOf(resistor), "g")

    @Test fun roundTripsEveryCatalogTypeAndBothLayouts() {
        val parts = ComponentCatalog.all().mapIndexed { i, def ->
            ComponentInstance("part$i", def.typeId, "P$i", def.pins.associate { it.id to "s" },
                def.parameters.associate { it.id to it.default }, model = def.modelId?.let { ModelReference(it) })
        }
        val project = root.copy(components = parts + resistor)
        val encoded = CircuitProjectCodec.encode(project)
        val restored = CircuitProjectCodec.decode(encoded)
        assertEquals(project, restored)
        assertArrayEquals(encoded, CircuitProjectCodec.encode(restored))
        assertEquals(SpiceNetlistCompiler.compile(root, AnalysisRequest.OperatingPoint),
            SpiceNetlistCompiler.compile(CircuitProjectCodec.decode(CircuitProjectCodec.encode(root)), AnalysisRequest.OperatingPoint))
    }

    @Test fun libraryAndNamedPortsKeepVersionOriginAndOrder() {
        val ref = ModelReference("network", 7, ModelOrigin.IMPORTED)
        val def = SubcircuitDefinition(ref, "Two terminals", listOf(
            SubcircuitPort(CircuitPin("a", "+", PinFunction.CONTROL, PinPolarity.POSITIVE), "s"),
            SubcircuitPort(CircuitPin("b", "−"), "g")), root.copy(ground = null))
        val circuit = root.copy(components = listOf(ComponentInstance("call", SubcircuitDefinition.TYPE_ID,
            "X1", pins, model = ref)), subcircuits = listOf(def))
        assertEquals(circuit, CircuitProjectCodec.decode(CircuitProjectCodec.encode(circuit)))
    }

    @Test fun rejectsTruncationUnknownVersionsInvalidSizesAndTrailingDataWithoutTouchingEditor() {
        val board = BreadboardCircuit()
        val part = board.addResistor(0, 5, 1234)
        val bytes = CircuitProjectCodec.encode(root)
        fun rejects(input: ByteArray) {
            assertThrows(IllegalArgumentException::class.java) { CircuitProjectCodec.decode(input) }
        }
        for (length in bytes.indices) rejects(bytes.copyOf(length))
        rejects(bytes + 0)
        rejects(bytes.clone().apply { this[7] = 2 }) // future version
        rejects(bytes.clone().apply { this[8] = 127 }) // excessive node count
        rejects(bytes.clone().apply { this[16] = -1 }) // malformed first node ID
        rejects("""{"version":2}""".toByteArray())
        assertEquals(listOf(part), board.passives)
    }

    @Test fun invalidModelsAndOversizedFieldsCannotBeSaved() {
        assertThrows(IllegalArgumentException::class.java) {
            CircuitProjectCodec.encode(root.copy(components = listOf(resistor.copy(parameters = mapOf("resistance" to Double.NaN)))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            CircuitProjectCodec.encode(root.copy(nodes = nodes + ElectricalNode("extra", "µ".repeat(3000))))
        }
    }
}
