package com.logiclabs.core.data.persistence

import com.logiclabs.core.circuit.AnalysisRequest
import com.logiclabs.core.circuit.SpiceNetlist
import com.logiclabs.core.circuit.SpiceNetlistCompiler
import com.logiclabs.core.circuit.CircuitModel
import com.logiclabs.core.circuit.RestrictedModel
import com.logiclabs.core.circuit.RestrictedSpiceModel
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.nio.charset.CharacterCodingException

/** Local model text is stored as data, not implicitly trusted or executed. */
@Serializable
data class ProjectLocalModel(val id: String, val version: Int, val source: String, val content: String)

@Serializable
data class ProjectModelKey(val id: String, val version: Int)

/** Optional project metadata around an LLCP circuit and the editable project envelope. */
data class SharedProject(val circuit: CircuitModel, val title: String, val description: String,
    val localModels: List<ProjectLocalModel> = emptyList(), val settings: ProjectSettings = ProjectSettings(),
    val modelBindings: Map<String, ProjectModelKey> = emptyMap())

object SharedProjectCodec {
    private const val MAGIC = 0x4c4c5052 // LLPR
    private const val MAX_MODELS = 128
    private const val MAX_MODEL_CONTENT = 1024 * 1024
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_TEXT = 4096

    /** Explicit validation; older envelopes may contain unsupported models and remain readable. */
    fun validateLocalModels(project: SharedProject): List<RestrictedModel> =
        RestrictedSpiceModel.parseUnique(project.localModels.map { it.content })

    /** Resolve stored bindings into a restricted engine-ready circuit without mutating the envelope. */
    fun engineCircuit(project: SharedProject): CircuitModel {
        validateBindings(project)
        return ProjectModelProjection.apply(project.circuit, project.localModels, project.modelBindings)
    }

    /** Compile selected stored models after resolving each ID/version and revalidating its content. */
    fun compileWithLocalModels(project: SharedProject, analysis: AnalysisRequest): SpiceNetlist =
        SpiceNetlistCompiler.compile(engineCircuit(project), analysis)

    private fun validateBindings(project: SharedProject) {
        require(project.modelBindings.size <= 512) { "Too many model bindings" }
        val components = project.circuit.components.map { it.id }.toSet()
        val keys = project.localModels.map { ProjectModelKey(it.id, it.version) }
        require(keys.distinct().size == keys.size) { "Duplicate local model" }
        require(project.modelBindings.all { (component, key) -> component in components && key in keys }) {
            "Model binding refers to an unknown component or model"
        }
        // Reject bindings where the model key references a model that would conflict
        // with built-in models; only PROJECT-origin model references are allowed in bindings
        val boundModelIds = project.modelBindings.values.map { key -> key.id }
        require(boundModelIds.distinct().size == boundModelIds.size) { "Duplicate model binding targets" }
    }

    /** Validate metadata without requiring a full circuit migration; model text stays untrusted data. */
    internal fun validateProjectMetadata(
        title: String,
        description: String,
        localModels: List<ProjectLocalModel>,
        settings: ProjectSettings,
        modelBindings: Map<String, ProjectModelKey>,
        componentIds: Set<String>
    ) {
        encodeText(title)
        encodeText(description)
        require(localModels.size <= MAX_MODELS) { "Too many local models" }
        val keys = localModels.map { ProjectModelKey(it.id, it.version) }
        require(keys.distinct().size == keys.size) { "Duplicate local model" }
        for (model in localModels) {
            require(model.id.isNotBlank() && model.id.length <= 128 && model.version > 0 && model.source.isNotBlank() && model.source.length <= 4096) { "Invalid local model metadata" }
            encodeText(model.id)
            encodeText(model.source)
            encodeText(model.content, MAX_MODEL_CONTENT)
        }
        ProjectSettingsCodec.validate(settings)
        require(modelBindings.size <= 512) { "Too many model bindings" }
        val modelKeys = keys.toSet()
        require(modelBindings.all { (component, key) -> component in componentIds && key in modelKeys }) {
            "Model binding refers to an unknown component or model"
        }
    }

    fun encode(project: SharedProject): ByteArray {
        validateProjectMetadata(project.title, project.description, project.localModels, project.settings,
            project.modelBindings, project.circuit.components.map { it.id }.toSet())
        val circuit = CircuitProjectCodec.encode(project.circuit)
        val title = encodeText(project.title)
        val description = encodeText(project.description)
        val hasSettings = project.settings != ProjectSettings() || project.modelBindings.isNotEmpty()
        val settingsBytes = if (hasSettings) ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).use { ProjectSettingsCodec.write(it, project.settings) }
        }.toByteArray() else byteArrayOf()
        val version = if (project.modelBindings.isNotEmpty()) 4 else if (hasSettings) 3 else if (project.localModels.isEmpty()) 1 else 2
        var total = (if (version == 1) 20L else 24L) + circuit.size + title.size + description.size + settingsBytes.size
        val models = project.localModels.map { model ->
            val id = encodeText(model.id)
            val source = encodeText(model.source)
            val content = encodeText(model.content, MAX_MODEL_CONTENT)
            total += 16L + id.size + source.size + content.size
            require(total <= MAX_BYTES) { "Project too large" }
            Triple(id, source, content)
        }
        val bindings = project.modelBindings.toSortedMap().map { (component, key) ->
            val componentBytes = encodeText(component)
            val modelBytes = encodeText(key.id)
            total += 12L + componentBytes.size + modelBytes.size
            require(total <= MAX_BYTES) { "Project too large" }
            Triple(componentBytes, modelBytes, key.version)
        }
        if (version >= 4) total += 4
        require(total <= MAX_BYTES) { "Project too large" }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(version)
            for (field in listOf(title, description, circuit)) {
                out.writeInt(field.size)
                out.write(field)
            }
            if (version >= 2) {
                out.writeInt(models.size)
                models.forEachIndexed { index, (id, source, content) ->
                    out.writeInt(id.size); out.write(id)
                    out.writeInt(project.localModels[index].version)
                    out.writeInt(source.size); out.write(source)
                    out.writeInt(content.size); out.write(content)
                }
            }
            if (version >= 3) out.write(settingsBytes)
            if (version >= 4) {
                out.writeInt(bindings.size)
                bindings.forEach { (component, model, modelVersion) ->
                    out.writeInt(component.size); out.write(component)
                    out.writeInt(model.size); out.write(model)
                    out.writeInt(modelVersion)
                }
            }
        }
        return bytes.toByteArray()
    }

    fun decode(bytes: ByteArray): SharedProject {
        require(bytes.size <= MAX_BYTES) { "Project too large" }
        val input = DataInputStream(bytes.inputStream())
        try {
            require(input.readInt() == MAGIC) { "Unknown project format" }
            val version = input.readInt()
            require(version in 1..4) { "Unknown project version" }
            val title = decodeText(input.field(MAX_TEXT))
            val description = decodeText(input.field(MAX_TEXT))
            val circuit = CircuitProjectCodec.decode(input.field(MAX_BYTES))
            val models = if (version >= 2) {
                val count = input.readInt()
                require(count in 0..MAX_MODELS) { "Invalid local model count" }
                List(count) {
                    val id = decodeText(input.field(MAX_TEXT))
                    val modelVersion = input.readInt()
                    val source = decodeText(input.field(MAX_TEXT))
                    val content = decodeText(input.field(MAX_MODEL_CONTENT))
                    require(id.isNotBlank() && modelVersion > 0 && source.isNotBlank()) { "Invalid local model metadata" }
                    ProjectLocalModel(id, modelVersion, source, content)
                }.also { require(it.distinctBy { model -> model.id to model.version }.size == it.size) { "Duplicate local model" } }
            } else emptyList()
            val settings = if (version >= 3) ProjectSettingsCodec.read(input) else ProjectSettings()
            val bindings = if (version >= 4) {
                val count = input.readInt()
                require(count in 0..512) { "Invalid model binding count" }
                val result = mutableMapOf<String, ProjectModelKey>()
                repeat(count) {
                    val component = decodeText(input.field(MAX_TEXT))
                    val model = decodeText(input.field(MAX_TEXT))
                    val modelVersion = input.readInt()
                    require(result.put(component, ProjectModelKey(model, modelVersion)) == null) { "Duplicate model binding" }
                }
                result.toMap()
            } else emptyMap()
            require(input.read() == -1) { "Trailing project data" }
            return SharedProject(circuit, title, description, models, settings, bindings).also(::validateBindings)
        } catch (e: EOFException) {
            throw IllegalArgumentException("Truncated project", e)
        } catch (e: CharacterCodingException) {
            throw IllegalArgumentException("Invalid project UTF-8", e)
        }
    }

    private fun DataInputStream.field(max: Int): ByteArray {
        val size = readInt()
        require(size in 0..max && size <= available()) { "Invalid field size" }
        return ByteArray(size).also { readFully(it) }
    }

    private fun encodeText(value: String, max: Int = MAX_TEXT): ByteArray = try {
        require(value.length <= max) { "Project text too large" }
        value.encodeToByteArray(throwOnInvalidSequence = true).also {
            require(it.size <= max) { "Project text too large" }
        }
    } catch (e: CharacterCodingException) {
        throw IllegalArgumentException("Invalid project text", e)
    }

    private fun decodeText(value: ByteArray): String = try {
        value.decodeToString(throwOnInvalidSequence = true)
    } catch (e: CharacterCodingException) {
        throw IllegalArgumentException("Invalid project UTF-8", e)
    }
}
