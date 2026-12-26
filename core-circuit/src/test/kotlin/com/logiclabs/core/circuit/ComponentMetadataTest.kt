package com.logiclabs.core.circuit

import org.junit.Assert.*
import org.junit.Test

class ComponentMetadataTest {
    @Test fun everyDefinitionHasTheExpectedOrderedPinoutAndCompiles() {
        val pinouts = mapOf(
            "a b" to listOf("resistor", "capacitor", "inductor", "voltage", "current", "sine", "pulse", "diode", "led"),
            "a b w" to listOf("potentiometer"),
            "c b e" to listOf("npn", "pnp"),
            "d g s b" to listOf("nmos", "pmos"),
            "d g s" to listOf("njfet"),
            "a b cp cn" to listOf("vcvs", "vccs")
        )
        assertEquals(pinouts.values.flatten().sorted(), ComponentCatalog.all().map { it.typeId }.sorted())
        for ((order, ids) in pinouts) for (id in ids) {
            val def = requireNotNull(ComponentCatalog.find(id))
            val pins = order.split(" ")
            assertEquals(id, pins, def.pins.map { it.id })
            assertEquals(id, ComponentRatings(), def.ratings)
            assertNull(def.digitalMapping)
            assertEquals(if (def.category == "Semiconductor") ModelQuality.GENERIC else ModelQuality.IDEAL, def.quality)
            assertEquals(setOf(AnalysisKind.OPERATING_POINT, AnalysisKind.TRANSIENT, AnalysisKind.AC, AnalysisKind.DC_SWEEP), def.analyses)
            val component = ComponentInstance("part", id, "P1", pins.associateWith { it },
                model = def.modelId?.let { ModelReference(it, def.modelVersion) })
            val circuit = CircuitModel(pins.map(::ElectricalNode), emptyList(), listOf(component), pins.last())
            val netlist = SpiceNetlistCompiler.compile(circuit, AnalysisRequest.OperatingPoint)
            assertEquals("${def.spiceKind.prefix}1", netlist.componentNames["part"])
            def.modelId?.let { assertTrue(netlist.lines.contains(ComponentCatalog.models.getValue(it))) }
        }
    }

    @Test fun pinSemanticsAndTransconductance() {
        fun pins(id: String) = ComponentCatalog.find(id)!!.pins
        assertEquals(listOf(PinFunction.ANODE, PinFunction.CATHODE), pins("led").map { it.function })
        assertEquals(listOf(PinPolarity.POSITIVE, PinPolarity.NEGATIVE), pins("diode").map { it.polarity })
        assertEquals(PinFunction.WIPER, pins("potentiometer").last().function)
        assertEquals(PinFunction.BULK, pins("pmos").last().function)
        assertEquals(PinFunction.CONTROL, pins("vcvs")[2].function)
        assertEquals(PinPolarity.NEGATIVE, pins("vccs")[3].polarity)
        assertEquals(SiUnit.SIEMENS, ComponentCatalog.find("vccs")!!.parameters.single().unit)
    }

    @Test fun invalidMetadataIsRejected() {
        val r = ComponentCatalog.find("resistor")!!
        fun invalid(block: () -> Unit) = assertThrows(IllegalArgumentException::class.java) { block() }
        invalid { r.copy(pins = r.pins + r.pins.first()) }
        invalid { r.copy(parameters = r.parameters + r.parameters) }
        invalid { r.copy(analyses = emptySet()) }
        invalid { r.copy(renderingKey = " ") }
        invalid { r.copy(modelVersion = 0) }
        invalid { ComponentRatings(maxVolts = Double.NaN) }
        invalid { ComponentRatings(maxWatts = -1.0) }
        invalid { r.parameters.single().copy(maximum = 0.0) }
    }

    @Test fun movingAndRestoringEachViewKeepsIdentityAndElectricalMapping() {
        val pins = mapOf("d" to "load", "s" to "gnd", "g" to "in", "b" to "gnd")
        val original = ComponentInstance("stable", "nmos", "M42", pins,
            breadboardSockets = mapOf("d" to 0, "s" to 2, "g" to 3, "b" to 4),
            schematicPosition = CircuitPosition(2.5, -3.0, 90), model = ModelReference("LL_NMOS"),
            breadboardPosition = CircuitPosition(4.0, 8.0, 180))
        val moved = original.copy(breadboardSockets = original.breadboardSockets + ("b" to 5),
            breadboardPosition = CircuitPosition(9.0, 7.0, 270))
        assertEquals(original.schematicPosition, moved.schematicPosition)
        val edited = moved.copy(schematicPosition = null)
        assertEquals(moved.breadboardPosition, edited.breadboardPosition)
        assertEquals(original, edited.copy(schematicPosition = original.schematicPosition,
            breadboardPosition = original.breadboardPosition, breadboardSockets = original.breadboardSockets))
        fun compile(part: ComponentInstance) = SpiceNetlistCompiler.compile(
            CircuitModel(pins.values.distinct().map(::ElectricalNode), emptyList(), listOf(part), "gnd"),
            AnalysisRequest.OperatingPoint)
        assertEquals(compile(original), compile(edited))
        assertThrows(IllegalArgumentException::class.java) { moved.copy(breadboardSockets = mapOf("x" to 0)) }
        assertThrows(IllegalArgumentException::class.java) { moved.copy(breadboardSockets = mapOf("g" to -1)) }
        assertThrows(IllegalArgumentException::class.java) { CircuitPosition(0.0, Double.POSITIVE_INFINITY) }
    }
}
