package com.logiclabs.core.circuit

import java.util.Locale

/** Ordered public terminal and the node it exposes in the definition's local scope. */
data class SubcircuitPort(val pin: CircuitPin, val nodeId: String)

/** Definitions live in the root library. Nested calls use ComponentInstance.model. */
data class SubcircuitDefinition(
    val reference: ModelReference,
    val name: String,
    val ports: List<SubcircuitPort>,
    val body: CircuitModel
) {
    companion object {
        const val TYPE_ID = "subcircuit"
        const val MAX_DEPTH = 16
        const val MAX_DEFINITIONS = 64
        const val MAX_PORTS = 128
    }
}

const val MAX_LOCAL_MODELS = 128
const val MAX_LOCAL_MODEL_CONTENT = 1024 * 1024
private val referenceSyntax = Regex("[A-Za-z][A-Za-z0-9_]{0,30}")
private fun String.validId() = length in 1..128 && isNotBlank()

/** Checks even unused definitions. Does not require a simulation-ready ground or expand the graph. */
fun CircuitModel.validateStructure() {
    require(subcircuits.size <= SubcircuitDefinition.MAX_DEFINITIONS) { "Definition limit" }
    val library = subcircuits.associateBy { it.reference.id }
    require(library.size == subcircuits.size) { "Duplicate subcircuit ID" }
    for (definition in subcircuits) {
        val ref = definition.reference
        require(ref.id.validId() && ref.version > 0 && ref.origin == ModelOrigin.PROJECT) { "Invalid subcircuit reference: only PROJECT origin allowed" }
        require(definition.name.isNotBlank() && definition.body.subcircuits.isEmpty() && definition.body.ad200 == null) { "Invalid or nested library" }
        require(definition.ports.size in 1..SubcircuitDefinition.MAX_PORTS) { "Invalid port count" }
        require(definition.ports.all { it.pin.id.validId() } &&
            definition.ports.distinctBy { it.pin.id }.size == definition.ports.size) { "Invalid or duplicate port" }
    }
    validateScope(library)
    for (definition in subcircuits) {
        val nodes = definition.body.validateScope(library)
        require(definition.ports.all { it.nodeId in nodes }) { "Port references unknown local node" }
    }

    // Cache subtree height, not just visited status: a shared child may also occur on a deeper path.
    val heights = mutableMapOf<String, Int>()
    val visiting = mutableSetOf<String>()
    fun height(id: String, depth: Int): Int {
        require(depth <= SubcircuitDefinition.MAX_DEPTH) { "Subcircuit depth limit" }
        heights[id]?.let { return it }
        require(visiting.add(id)) { "Recursive subcircuit" }
        val children = library.getValue(id).body.components.filter { it.typeId == SubcircuitDefinition.TYPE_ID }
        val result = 1 + (children.maxOfOrNull { height(requireNotNull(it.model).id, depth + 1) } ?: 0)
        require(result <= SubcircuitDefinition.MAX_DEPTH) { "Subcircuit depth limit" }
        visiting.remove(id)
        heights[id] = result
        return result
    }
    library.keys.forEach { height(it, 1) }
}

private fun CircuitModel.validateScope(library: Map<String, SubcircuitDefinition>): Set<String> {
    ad200?.let { board ->
        require(board.sourceVersion in 1..3 && board.switches.size <= 8)
        require(board.clockFrequencyHz.isFinite() && board.clockFrequencyHz >= 0)
        require(board.wires.size == connections.size && board.wires.distinctBy { it.id }.size == board.wires.size)
        require(board.nominalIntegers.size <= 4096 && board.nominalIntegers.values.all { it > 0 })
    }
    require(localModels.size <= MAX_LOCAL_MODELS) { "Too many local models" }
    val localModelKeys = localModels.map { it.id to it.version }
    require(localModelKeys.distinct().size == localModels.size) { "Duplicate local model" }
    for (model in localModels) {
        require(model.id.validId() && model.version > 0 && model.source.isNotBlank() && model.source.length <= 4096 &&
            model.content.length <= MAX_LOCAL_MODEL_CONTENT) { "Invalid local model metadata" }
    }
    val localModelSet = localModelKeys.toSet()
    require(components.size <= if (ad200 == null) SpiceNetlistCompiler.MAX_COMPONENTS else 4351) { "Component limit" }
    require(if (ad200 == null) nodes.size <= SpiceNetlistCompiler.MAX_NODES && connections.size <= 8192
        else nodes.size <= 2048 && connections.size <= 65535) { "Node or connection limit" }
    val ids = nodes.map { it.id }.toSet()
    require(ids.size == nodes.size && ids.all { it.validId() }) { "Invalid or duplicate node ID" }
    require(ground == null || ground in ids) { "Unknown ground node" }
    require(connections.all { it.first in ids && it.second in ids }) { "Connection points to unknown node" }
    val componentIds = mutableSetOf<String>()
    val references = mutableSetOf<String>()
    for (part in components) {
        require(part.id.validId() && componentIds.add(part.id)) { "Invalid or duplicate component ID" }
        require(referenceSyntax.matches(part.reference) && references.add(part.reference.lowercase(Locale.ROOT))) {
            "Invalid or duplicate reference"
        }
        val expected = if (ad200 != null && part.typeId.startsWith("ad200.")) {
            require(part.pins.size in 1..128 && part.breadboardSockets.keys == part.pins.keys)
            require(part.parameters.size <= 8 && part.parameters.values.all { it.isFinite() })
            require(part.typeId in setOf("ad200.chip", "ad200.switch", "ad200.led", "ad200.diode",
                "ad200.resistor", "ad200.capacitor", "ad200.potentiometer", "ad200.battery"))
            if (part.typeId == "ad200.chip") {
                require(part.model != null && part.model.origin == ModelOrigin.BUILT_IN && part.model.version == 1)
                (1..part.pins.size).map { it.toString() }
            } else {
                require(part.model == null)
                if (part.typeId == "ad200.potentiometer") listOf("a", "b", "w") else listOf("a", "b")
            }
        } else if (part.typeId == SubcircuitDefinition.TYPE_ID) {
            val ref = requireNotNull(part.model) { "Missing subcircuit reference" }
            val definition = requireNotNull(library[ref.id]) { "Unknown subcircuit" }
            require(definition.reference == ref) { "Mismatched subcircuit version or origin" }
            require(part.parameters.isEmpty()) { "Subcircuit parameters not supported" }
            definition.ports.map { it.pin.id }
        } else {
            val def = requireNotNull(ComponentCatalog.find(part.typeId)) { "Unsupported component: ${part.typeId}" }
            val builtInModel = def.modelId?.let { ModelReference(it, def.modelVersion) }
            val localModel = part.model?.takeIf { it.origin == ModelOrigin.PROJECT }
            require(part.model == null || part.model == builtInModel ||
                (localModel != null && localModel.id to localModel.version in localModelSet)) {
                "External or mismatched model not supported"
            }
            require(part.parameters.size <= def.parameters.size) { "Too many parameters" }
            for ((key, value) in part.parameters) {
                val param = requireNotNull(def.parameters.find { it.id == key }) { "Unknown parameter for ${part.reference}" }
                require(value.isFinite() && value in param.minimum..param.maximum) { "Invalid ${part.reference}.$key" }
            }
            def.pins.map { it.id }
        }
        require(part.pins.keys == expected.toSet()) { "Invalid pin mapping for ${part.reference}" }
        require(part.pins.values.all { it in ids }) { "Unknown component node" }
    }
    return ids
}
