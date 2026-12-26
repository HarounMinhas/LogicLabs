package com.logiclabs.core.data.persistence

import com.logiclabs.core.circuit.CircuitModel
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.nio.charset.CharacterCodingException

/** Optional project metadata around an LLCP circuit; it does not change legacy editor saves. */
data class SharedProject(val circuit: CircuitModel, val title: String, val description: String)

object SharedProjectCodec {
    private const val MAGIC = 0x4c4c5052 // LLPR
    private const val VERSION = 1
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_TEXT = 4096

    fun encode(project: SharedProject): ByteArray {
        val circuit = CircuitProjectCodec.encode(project.circuit)
        val title = encodeText(project.title)
        val description = encodeText(project.description)
        require(20L + circuit.size + title.size + description.size <= MAX_BYTES) { "Project too large" }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            for (field in listOf(title, description, circuit)) {
                out.writeInt(field.size)
                out.write(field)
            }
        }
        return bytes.toByteArray()
    }

    fun decode(bytes: ByteArray): SharedProject {
        require(bytes.size <= MAX_BYTES) { "Project too large" }
        val input = DataInputStream(bytes.inputStream())
        try {
            require(input.readInt() == MAGIC) { "Unknown project format" }
            require(input.readInt() == VERSION) { "Unknown project version" }
            val title = decodeText(input.field(MAX_TEXT))
            val description = decodeText(input.field(MAX_TEXT))
            val circuit = CircuitProjectCodec.decode(input.field(MAX_BYTES))
            require(input.read() == -1) { "Trailing project data" }
            return SharedProject(circuit, title, description)
        } catch (e: EOFException) {
            throw IllegalArgumentException("Truncated project", e)
        }
    }

    private fun DataInputStream.field(max: Int): ByteArray {
        val size = readInt()
        require(size in 0..max && size <= available()) { "Invalid field size" }
        return ByteArray(size).also { readFully(it) }
    }

    private fun encodeText(value: String): ByteArray = try {
        value.encodeToByteArray(throwOnInvalidSequence = true).also {
            require(it.size <= MAX_TEXT) { "Project text too large" }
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
