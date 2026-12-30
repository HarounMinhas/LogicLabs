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
    private const val BOARD_VERSION = 2
    private const val VERSION_WITH_MODELS = 3
    private const val BOARD_VERSION_WITH_MODELS = 4
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_TEXT_BYTES = 4096
    private const val MAX_MODEL_CONTENT_BYTES = 1024 * 1024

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
        val version = when {
            circuit.ad200 == null && circuit.localModels.isEmpty() -> VERSION
            circuit.ad200 == null -> VERSION_WITH_MODELS
            circuit.localModels.isEmpty() -> BOARD_VERSION
            else -> BOARD_VERSION_WITH_MODELS
        }
        out.writeInt(version)
        circuit.ad200?.let { out.layout(it) }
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
        if (version >= VERSION_WITH_MODELS) {
            out.writeInt(circuit.localModels.size)
            for (model in circuit.localModels) {
                out.text(model.id)
                out.writeInt(model.version)
                out.text(model.source)
                out.text(model.content, MAX_MODEL_CONTENT_BYTES)
            }
        }
        return buffer.toByteArray()
    }

    fun decode(bytes: ByteArray): CircuitModel {
        require(bytes.size <= MAX_BYTES) { "Project too large" }
        val input = DataInputStream(bytes.inputStream())
        try {
            require(input.readInt() == MAGIC) { "Unknown project format" }
            val version = input.readInt()
            val layout = when (version) {
                VERSION, VERSION_WITH_MODELS -> null
                BOARD_VERSION, BOARD_VERSION_WITH_MODELS -> input.layout()
                else -> throw IllegalArgumentException("Unknown project version")
            }
            val root = input.scope(layout)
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
            val models = if (version >= VERSION_WITH_MODELS) {
                List(input.count(MAX_LOCAL_MODELS)) {
                    CircuitLocalModel(input.text(), input.readInt(), input.text(),
                        input.text(MAX_MODEL_CONTENT_BYTES))
                }
            } else emptyList()
            require(input.read() == -1) { "Trailing project data" }
            return root.copy(subcircuits = library, localModels = models).also { it.validateStructure() }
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

    private fun DataOutputStream.layout(board: Ad200Layout) {
        text(board.projectId)
        text(board.title)
        writeLong(board.timestampMillis)
        optional(board.activeLabId) { text(it) }
        writeInt(board.sourceVersion)
        writeInt(board.switches.size)
        board.switches.forEach { writeBoolean(it) }
        writeBoolean(board.masterPower)
        writeDouble(board.clockFrequencyHz)
        writeBoolean(board.clockRunning)
        writeInt(board.wires.size)
        for (wire in board.wires) {
            text(wire.id)
            text(wire.color)
            writeBoolean(wire.manhattan)
        }
        writeInt(board.nominalIntegers.size)
        for ((key, value) in board.nominalIntegers.toSortedMap()) {
            text(key)
            writeLong(value)
        }
    }

    private fun DataInputStream.flag() = optional { true } ?: false

    private fun DataInputStream.layout() = Ad200Layout(
        text(), text(), readLong(), optional { text() }, readInt(), List(count(8)) { flag() },
        flag(), readDouble(), flag(), List(count(65535)) { WireStyle(text(), text(), flag()) },
        buildMap {
            repeat(count(4096)) {
                require(put(text(), readLong()) == null) { "Duplicate nominal value" }
            }
        }
    )

    private fun DataInputStream.scope(layout: Ad200Layout? = null): CircuitModel {
        val nodes = List(count(if (layout == null) SpiceNetlistCompiler.MAX_NODES else 2048)) { ElectricalNode(text(), text()) }
        val wires = List(count(if (layout == null) 8192 else 65535)) { CircuitConnection(text(), text()) }
        val ground = optional { text() }
        val components = List(count(if (layout == null) SpiceNetlistCompiler.MAX_COMPONENTS else 4351)) {
            ComponentInstance(text(), text(), text(), entries { text() }, entries { readDouble() },
                entries { readInt() }, optional { position() }, optional { reference() }, optional { position() })
        }
        return CircuitModel(nodes, wires, components, ground, ad200 = layout)
    }

    private fun DataOutputStream.text(value: String, maxBytes: Int = MAX_TEXT_BYTES) {
        require(value.length <= maxBytes)
        val bytes = try {
            value.encodeToByteArray(throwOnInvalidSequence = true)
        } catch (e: CharacterCodingException) {
            throw IllegalArgumentException("Invalid project text", e)
        }
        require(bytes.size <= maxBytes)
        writeInt(bytes.size)
        write(bytes)
    }

    private fun DataInputStream.count(max: Int) = readInt().also { require(it in 0..max) { "Invalid field size" } }

    private fun DataInputStream.text(maxBytes: Int = MAX_TEXT_BYTES): String {
        val bytes = ByteArray(count(maxBytes))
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
