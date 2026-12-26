package com.logiclabs.core.data.persistence

import com.logiclabs.core.circuit.*
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.nio.charset.CharacterCodingException

/** Electrical project payload only. No live editor, solver, filesystem or legacy project side effects. */
object CircuitProjectCodec {
    private const val MAGIC = 0x4c4c4350 // LLCP
    private const val VERSION = 1
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_TEXT_BYTES = 4096

    fun encode(circuit: CircuitModel): ByteArray {
        circuit.validateStructure()
        val buffer = object : ByteArrayOutputStream() {
            override fun write(b: Int) {
                require(count < MAX_BYTES) { "Project too large" }
                super.write(b)
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                require(len <= MAX_BYTES - count) { "Project too large" }
                super.write(b, off, len)
            }
        }
        val out = DataOutputStream(buffer)
        out.writeInt(MAGIC)
        out.writeInt(VERSION)
        out.scope(circuit)
        out.writeInt(circuit.subcircuits.size)
        for (def in circuit.subcircuits) {
            out.reference(def.reference)
            out.text(def.name)
            out.writeInt(def.ports.size)
            for ((pin, node) in def.ports) {
                out.text(pin.id)
                out.text(pin.name)
                out.text(pin.function.name)
                out.text(pin.polarity.name)
                out.text(node)
            }
            out.scope(def.body)
        }
        return buffer.toByteArray()
    }

    fun decode(bytes: ByteArray): CircuitModel {
        require(bytes.size <= MAX_BYTES) { "Project too large" }
        val input = DataInputStream(bytes.inputStream())
        try {
            require(input.readInt() == MAGIC && input.readInt() == VERSION) { "Unknown project format or version" }
            val root = input.scope()
            val library = List(input.count(SubcircuitDefinition.MAX_DEFINITIONS)) {
                val ref = input.reference()
                val name = input.text()
                val ports = List(input.count(SubcircuitDefinition.MAX_PORTS)) {
                    val pin = CircuitPin(input.text(), input.text(), PinFunction.valueOf(input.text()),
                        PinPolarity.valueOf(input.text()))
                    SubcircuitPort(pin, input.text())
                }
                SubcircuitDefinition(ref, name, ports, input.scope())
            }
            require(input.read() == -1) { "Trailing project data" }
            return root.copy(subcircuits = library).also { it.validateStructure() }
        } catch (e: EOFException) {
            throw IllegalArgumentException("Truncated project", e)
        }
    }

    private fun DataOutputStream.scope(circuit: CircuitModel) {
        writeInt(circuit.nodes.size)
        for ((id, label) in circuit.nodes) { text(id); text(label) }
        writeInt(circuit.connections.size)
        for ((first, second) in circuit.connections) { text(first); text(second) }
        optional(circuit.ground) { text(it) }
        writeInt(circuit.components.size)
        for (part in circuit.components) {
            text(part.id)
            text(part.typeId)
            text(part.reference)
            entries(part.pins) { text(it) }
            entries(part.parameters) { writeDouble(it) }
            entries(part.breadboardSockets) { writeInt(it) }
            optional(part.schematicPosition) { position(it) }
            optional(part.model) { reference(it) }
            optional(part.breadboardPosition) { position(it) }
        }
    }

    private fun DataInputStream.scope(): CircuitModel {
        val nodes = List(count(SpiceNetlistCompiler.MAX_NODES)) { ElectricalNode(text(), text()) }
        val wires = List(count(8192)) { CircuitConnection(text(), text()) }
        val ground = optional { text() }
        val components = List(count(SpiceNetlistCompiler.MAX_COMPONENTS)) {
            ComponentInstance(text(), text(), text(), entries { text() }, entries { readDouble() },
                entries { readInt() }, optional { position() }, optional { reference() }, optional { position() })
        }
        return CircuitModel(nodes, wires, components, ground)
    }

    private fun DataOutputStream.text(value: String) {
        require(value.length <= MAX_TEXT_BYTES)
        val bytes = try {
            value.encodeToByteArray(throwOnInvalidSequence = true)
        } catch (e: CharacterCodingException) {
            throw IllegalArgumentException("Invalid project text", e)
        }
        require(bytes.size <= MAX_TEXT_BYTES)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.count(max: Int) = readInt().also { require(it in 0..max) { "Invalid field size" } }

    private fun DataInputStream.text(): String {
        val bytes = ByteArray(count(MAX_TEXT_BYTES))
        readFully(bytes)
        return try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (e: CharacterCodingException) {
            throw IllegalArgumentException("Invalid project UTF-8", e)
        }
    }

    private fun DataOutputStream.reference(ref: ModelReference) {
        text(ref.id)
        writeInt(ref.version)
        text(ref.origin.name)
    }

    private fun DataInputStream.reference() = ModelReference(text(), readInt(), ModelOrigin.valueOf(text()))

    private fun DataOutputStream.position(p: CircuitPosition) {
        writeDouble(p.x)
        writeDouble(p.y)
        writeInt(p.rotationDegrees)
    }

    private fun DataInputStream.position() = CircuitPosition(readDouble(), readDouble(), readInt())

    private inline fun <T> DataOutputStream.optional(value: T?, emit: (T) -> Unit) {
        writeBoolean(value != null)
        if (value != null) emit(value)
    }

    private inline fun <T> DataInputStream.optional(readValue: () -> T): T? = when (readUnsignedByte()) {
        0 -> null
        1 -> readValue()
        else -> throw IllegalArgumentException("Invalid presence flag")
    }

    private inline fun <T> DataOutputStream.entries(values: Map<String, T>, emit: (T) -> Unit) {
        require(values.size <= SubcircuitDefinition.MAX_PORTS)
        writeInt(values.size)
        for ((key, value) in values.toSortedMap()) { text(key); emit(value) }
    }

    private inline fun <T> DataInputStream.entries(readValue: () -> T): Map<String, T> = buildMap {
        repeat(count(SubcircuitDefinition.MAX_PORTS)) {
            val key = text()
            require(key !in this) { "Duplicate field" }
            put(key, readValue())
        }
    }
}
