package com.logiclabs.core.circuit

import org.junit.Assert.*
import org.junit.Test

class SubcircuitTest {
    private val pins = mapOf("a" to "hi", "b" to "lo")
    private val resistor = ComponentInstance("part", "resistor", "R1", pins)
    private val scope = CircuitModel(listOf("hi", "lo").map(::ElectricalNode), emptyList(), listOf(resistor), null)
    private fun ref(id: String) = ModelReference(id, 2, ModelOrigin.PROJECT)
    private fun call(id: String) = ComponentInstance("part", SubcircuitDefinition.TYPE_ID, "X1",
        mapOf("return" to "lo", "input" to "hi"), model = ref(id))
    private fun definition(id: String, part: ComponentInstance = resistor) = SubcircuitDefinition(
        ref(id), "Network", listOf(SubcircuitPort(CircuitPin("input", "Input"), "hi"),
            SubcircuitPort(CircuitPin("return", "Return"), "lo")), scope.copy(components = listOf(part)))
    private val leaf = definition("leaf")
    private val root = scope.copy(ground = "lo", components = listOf(call("leaf")), subcircuits = listOf(leaf))
    private fun rejects(circuit: CircuitModel) {
        assertThrows(IllegalArgumentException::class.java) { circuit.validateStructure() }
    }

    @Test fun nestedCallsUseLocalIdsAndNamedPortsButAreNeverSilentlyCompiled() {
        val outer = definition("outer", call("leaf"))
        val circuit = root.copy(components = listOf(call("outer")), subcircuits = listOf(outer, leaf))
        circuit.validateStructure()
        assertThrows(IllegalArgumentException::class.java) {
            SpiceNetlistCompiler.compile(circuit, AnalysisRequest.OperatingPoint)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SpiceNetlistCompiler.compile(scope.copy(ground = "lo", subcircuits = listOf(leaf)), AnalysisRequest.OperatingPoint)
        }
    }

    @Test fun referencesMustResolveExactlyEvenInUnusedDefinitions() {
        for (ref in listOf(null, ref("other"), ref("leaf").copy(version = 3), ref("leaf").copy(origin = ModelOrigin.IMPORTED))) {
            rejects(root.copy(components = listOf(call("leaf").copy(model = ref))))
        }
        rejects(root.copy(subcircuits = listOf(leaf, leaf.copy(reference = ref("leaf").copy(version = 1)))))
        rejects(root.copy(subcircuits = listOf(leaf, definition("unused", call("missing")))))
        rejects(root.copy(subcircuits = listOf(leaf.copy(body = root))))
        val diode = resistor.copy(typeId = "diode", model = ModelReference("LL_D", origin = ModelOrigin.IMPORTED))
        rejects(scope.copy(components = listOf(diode)))
        rejects(scope.copy(components = listOf(diode.copy(model = ModelReference("LL_D", 2)))))
    }

    @Test fun validatesBothSidesOfEveryInterface() {
        val input = leaf.ports.first()
        for (ports in listOf(emptyList(), leaf.ports + input, listOf(input.copy(nodeId = "unknown"), leaf.ports.last()))) {
            rejects(root.copy(subcircuits = listOf(leaf.copy(ports = ports))))
        }
        for (mapping in listOf(pins, mapOf("input" to "hi"), call("leaf").pins + ("input" to "unknown"))) {
            rejects(root.copy(components = listOf(call("leaf").copy(pins = mapping))))
        }
        for (body in listOf(scope.copy(nodes = scope.nodes + scope.nodes.first()),
            scope.copy(components = listOf(resistor, resistor)),
            scope.copy(components = listOf(resistor.copy(parameters = mapOf("resistance" to Double.NaN)))),
            scope.copy(connections = listOf(CircuitConnection("hi", "missing"))))) {
            rejects(root.copy(subcircuits = listOf(leaf.copy(body = body))))
        }
    }

    @Test fun detectsSelfAndIndirectRecursionAndBoundsCachedPathsInEitherOrder() {
        rejects(root.copy(subcircuits = listOf(definition("leaf", call("leaf")))))
        rejects(root.copy(subcircuits = listOf(definition("leaf", call("outer")), definition("outer", call("leaf")))))
        val depth = SubcircuitDefinition.MAX_DEPTH
        val chain = listOf(leaf) + (1..depth).map { definition("level$it", call(if (it == 1) "leaf" else "level${it - 1}")) }
        root.copy(subcircuits = chain.take(depth)).validateStructure()
        rejects(root.copy(subcircuits = chain))
        rejects(root.copy(subcircuits = chain.reversed()))
        rejects(scope.copy(subcircuits = (0..SubcircuitDefinition.MAX_DEFINITIONS).map { definition("d$it") }))
    }

    @Test fun localModelSourceLengthBounds() {
        // Source length 4096 is valid
        val validModel = CircuitLocalModel("valid", 1, "a".repeat(4096), ".model Valid D(IS=1e-14)")
        CircuitModel(listOf("g", "out").map(::ElectricalNode), emptyList(), listOf(), "g",
            localModels = listOf(validModel)).validateStructure()
        // Source length 4097 is invalid
        val oversizedModel = CircuitLocalModel("oversized", 1, "a".repeat(4097), ".model Oversized D(IS=1e-14)")
        assertThrows(IllegalArgumentException::class.java) {
            CircuitModel(listOf("g", "out").map(::ElectricalNode), emptyList(), listOf(), "g",
                localModels = listOf(oversizedModel)).validateStructure()
        }
        // Empty source is invalid
        val emptyModel = CircuitLocalModel("empty", 1, "", ".model Empty D(IS=1e-14)")
        assertThrows(IllegalArgumentException::class.java) {
            CircuitModel(listOf("g", "out").map(::ElectricalNode), emptyList(), listOf(), "g",
                localModels = listOf(emptyModel)).validateStructure()
        }
    }

    @Test fun localModelContentOversized() {
        val oversizedModel = CircuitLocalModel("oversized", 1, "source", "x".repeat(1024 * 1024 + 1))
        assertThrows(IllegalArgumentException::class.java) {
            CircuitModel(listOf("g", "out").map(::ElectricalNode), emptyList(), listOf(), "g",
                localModels = listOf(oversizedModel)).validateStructure()
        }
    }
}
