package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.circuit.Ad200CircuitAdapter
import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.circuit.CircuitLocalModel
import com.logiclabs.core.circuit.CircuitModel
import com.logiclabs.core.circuit.MAX_LOCAL_MODEL_CONTENT
import com.logiclabs.core.circuit.ModelOrigin
import com.logiclabs.core.circuit.ModelReference
import com.logiclabs.core.circuit.RestrictedModel
import com.logiclabs.core.circuit.RestrictedSpiceModel

/** Explicitly binds stored project models to an engine-ready circuit after restricted validation. */
object ProjectModelProjection {
    /** Explicit AD-200 editor projection followed by model-library binding for SPICE engines. */
    fun projectAd200(
        board: BreadboardCircuit,
        groundSocket: Int,
        localModels: List<ProjectLocalModel>,
        bindings: Map<String, ProjectModelKey>
    ): Ad200CircuitAdapter.Projection {
        val projection = Ad200CircuitAdapter.project(board, groundSocket)
        return projection.copy(circuit = apply(projection.circuit, localModels, bindings))
    }

    fun apply(
        circuit: CircuitModel,
        localModels: List<ProjectLocalModel>,
        bindings: Map<String, ProjectModelKey>
    ): CircuitModel {
        require(localModels.size <= 128) { "Too many local models" }
        val library = localModels.associateBy { ProjectModelKey(it.id, it.version) }
        require(library.size == localModels.size) { "Duplicate local model" }
        require(bindings.size <= 512) { "Too many model bindings" }
        val componentIds = circuit.components.map { it.id }.toSet()
        require(bindings.all { (component, key) -> component in componentIds && key in library }) {
            "Model binding refers to an unknown component or model"
        }
        if (bindings.isEmpty()) return circuit
        val definitions = bindings.values.distinct().map { key ->
            val model = library.getValue(key)
            require(model.id.isNotBlank() && model.id.length <= 128 && model.version > 0 &&
                model.source.isNotBlank() && model.source.length <= 4096 &&
                model.content.length <= MAX_LOCAL_MODEL_CONTENT) {
                "Invalid local model metadata"
            }
            CircuitLocalModel(model.id, model.version, model.source, model.content)
        }
        val parsedByKey = definitions.associate { definition ->
            ProjectModelKey(definition.id, definition.version) to RestrictedSpiceModel.parse(definition.content)
        }
        require(parsedByKey.values.groupBy { it.name }.values.all { entries -> entries.distinct().size == 1 }) {
            "Conflicting local model name"
        }
        for ((componentId, key) in bindings) {
            val part = circuit.components.first { it.id == componentId }
            val expected = RestrictedSpiceModel.expectedType(part.typeId)
            require(expected != null && expected == parsedByKey.getValue(key).type) {
                "Local model type does not match component"
            }
        }
        val existing = circuit.localModels.associateBy { it.id to it.version }
        for (definition in definitions) {
            val key = definition.id to definition.version
            existing[key]?.let { require(it == definition) { "Conflicting local model definition" } }
        }
        // Prevent explicit bindings from silently overriding existing built-in or conflicting model references.
        // Permit identical compatible references only; reject if the new reference differs from the
        // component's current model unless the new reference is the same id/version and has PROJECT origin.
        val currentModels = circuit.components.associate { it.id to it.model }
        val updates = bindings.mapValues { (componentId, key) ->
            val current = currentModels[componentId]
            // If the component already has a model reference, only permit an identical compatible reference with PROJECT origin.
            if (current != null) {
                require(current.id == key.id && current.version == key.version && current.origin == ModelOrigin.PROJECT) {
                    "Binding would override existing model reference with incompatible key ${key.id}(${key.version})"
                }
            }
            ModelReference(key.id, key.version, ModelOrigin.PROJECT)
        }
        val merged = circuit.localModels + definitions.filter { (it.id to it.version) !in existing }
        return circuit.copy(
            components = circuit.components.map { part -> updates[part.id]?.let { part.copy(model = it) } ?: part },
            localModels = merged
        )
    }

    /** Explicit validation for UI actions; returns canonical declarations or rejects the first bad model. */
    fun validate(localModels: List<ProjectLocalModel>, bindings: Map<String, ProjectModelKey>): List<RestrictedModel> {
        require(localModels.size <= 128) { "Too many local models" }
        require(localModels.all { it.id.isNotBlank() && it.id.length <= 128 && it.version > 0 && it.source.isNotBlank() && it.source.length <= 4096 }) {
            "Invalid local model metadata"
        }
        require(localModels.all { it.content.length <= MAX_LOCAL_MODEL_CONTENT }) { "Local model content oversized" }
        val keys = localModels.map { ProjectModelKey(it.id, it.version) }
        require(keys.distinct().size == keys.size) { "Duplicate local model" }
        val models = RestrictedSpiceModel.parseUnique(localModels.map { it.content })
        val keySet = keys.toSet()
        require(bindings.size <= 512 && bindings.values.all { it in keySet }) {
            "Model binding refers to an unknown model"
        }
        return models
    }
}
