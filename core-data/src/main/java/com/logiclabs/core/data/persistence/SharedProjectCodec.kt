package com.logiclabs.core.data.persistence

import com.logiclabs.core.circuit.CircuitModel
import com.logiclabs.core.circuit.RestrictedModel
import com.logiclabs.core.circuit.RestrictedSpiceModel
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.nio.charset.CharacterCodingException

/** Local model text is stored as data, not implicitly trusted or executed. */
data class ProjectLocalModel(val id: String, val version: Int, val source: String, val content: String)

/** Optional project metadata around an LLCP circuit; it does not change legacy editor saves. */
data class SharedProject(val circuit: CircuitModel, val title: String, val description: String,
    val localModels: List<ProjectLocalModel> = emptyList(), val settings: ProjectSettings = ProjectSettings())

object SharedProjectCodec {
    private const val MAGIC = 0x4c4c5052 // LLPR
    private const val MAX_MODELS = 128
    private const val MAX_MODEL_CONTENT = 1024 * 1024
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_TEXT = 4096

    /** Explicit validation; older envelopes may contain unsupported models and remain readable. */
    fun validateLocalModels(project: SharedProject): List<RestrictedModel> =
        RestrictedSpiceModel.parseUnique(project.localModels.map { it.content })

    fun encode(project: SharedProject): ByteArray {
        val circuit = CircuitProjectCodec.encode(project.circuit)
        val title = encodeText(project.title)
        val description = encodeText(project.description)
        require(project.localModels.size <= MAX_MODELS) { "Too many local models" }
        require(project.localModels.distinctBy { it.id to it.version }.size == project.localModels.size) { "Duplicate local model" }
        val hasSettings = project.settings != ProjectSettings()
        val settingsBytes = if (hasSettings) ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).use { ProjectSettingsCodec.write(it, project.settings) }
        }.toByteArray() else byteArrayOf()
        val version = if (hasSettings) 3 else if (project.localModels.isEmpty()) 1 else 2
        var total = (if (version == 1) 20L else 24L) + circuit.size + title.size + description.size + settingsBytes.size
        val models = project.localModels.map { model ->
            require(model.id.isNotBlank() && model.version > 0 && model.source.isNotBlank()) { "Invalid local model metadata" }
            val id = encodeText(model.id)
            val source = encodeText(model.source)
            val content = encodeText(model.content, MAX_MODEL_CONTENT)
            total += 16L + id.size + source.size + content.size
            require(total <= MAX_BYTES) { "Project too large" }
            Triple(id, source, content)
        }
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
        }
        return bytes.toByteArray()
    }

    fun decode(bytes: ByteArray): SharedProject {
        require(bytes.size <= MAX_BYTES) { "Project too large" }
        val input = DataInputStream(bytes.inputStream())
        try {
            require(input.readInt() == MAGIC) { "Unknown project format" }
            val version = input.readInt()
            require(version in 1..3) { "Unknown project version" }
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
            require(input.read() == -1) { "Trailing project data" }
            return SharedProject(circuit, title, description, models, settings)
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
