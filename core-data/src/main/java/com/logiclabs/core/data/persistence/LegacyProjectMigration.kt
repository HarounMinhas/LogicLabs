package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.catalog.TTLChipCatalog
import com.logiclabs.core.bridge.topology.AD200Topology
import com.logiclabs.core.circuit.*
import kotlinx.serialization.json.Json

/** Pure conversions. Never replay a partial import on the active editor. */
object LegacyProjectMigration {
    /** Wrap an editor project including its metadata, settings and stored local models. */
    fun toEnvelope(project: SerializedProject): SharedProject =
        SharedProject(migrate(project), project.title, project.description,
            project.localModels, project.settings, project.modelBindings)

    /** Preserve every envelope field in the editable project; never discard metadata. */
    fun fromEnvelope(project: SharedProject): SerializedProject {
        val board = exportLegacy(project.circuit)
        require(project.title == board.title) { "Project title differs from the legacy layout" }
        return board.copy(
            description = project.description,
            settings = project.settings,
            localModels = project.localModels,
            modelBindings = project.modelBindings
        ).also(ProjectPersistence::validate)
    }

    fun importText(text: String): CircuitModel {
        require(text.length <= ProjectFileIO.MAX_BYTES && text.toByteArray().size <= ProjectFileIO.MAX_BYTES)
        return if (text.startsWith(CircuitShareBytecode.PREFIX)) {
            migrateShare(CircuitShareBytecode.decodeToProject(text))
        } else migrate(Json.decodeFromString<SerializedProject>(text))
    }

    fun importLlcb(bytes: ByteArray): CircuitModel = try {
        migrateShare(CircuitShareBytecode.decodePayload(bytes))
    } catch (e: java.io.IOException) {
        throw IllegalArgumentException("Invalid or truncated LLCB data", e)
    }

    private fun migrateShare(share: SerializedProject): CircuitModel {
        // LLCB has no persistent IDs. Use deterministic project-local record IDs.
        return migrate(share.copy(timestampMillis = 0,
                chips = share.chips.mapIndexed { i, chip -> chip.copy(id = "ic-$i") },
                wires = share.wires.mapIndexed { i, wire -> wire.copy(id = "wire-$i") },
                components = share.components.mapIndexed { i, part -> part.copy(id = "part-$i") })
        )
    }

    fun migrate(project: SerializedProject): CircuitModel {
        ProjectPersistence.validate(project)
        val sockets = sortedSetOf<Int>()
        fun node(socket: Int): String {
            sockets.add(socket)
            return "socket$socket"
        }
        val chips = project.chips.mapIndexed { index, chip ->
            val count = requireNotNull(TTLChipCatalog.create(chip.partNumber)).pinCount
            val mapping = (1..count).associate { pin ->
                pin.toString() to AD200Topology.icPinSocket(chip.trench, chip.startColumn, pin, count, chip.isRotated180)
            }
            ComponentInstance(chip.id, "ad200.chip", "U${index + 1}", mapping.mapValues { node(it.value) },
                breadboardSockets = mapping, model = ModelReference(chip.partNumber),
                schematicPosition = project.schematicPositions[chip.id]?.toCircuitPosition(),
                breadboardPosition = CircuitPosition(chip.startColumn.toDouble(), chip.trench.toDouble(),
                    if (chip.isRotated180) 180 else 0))
        }
        val exact = mutableMapOf<String, Long>()
        val parts = project.components.mapIndexed { index, p ->
            val mapping = linkedMapOf("a" to p.socketA, "b" to p.socketB)
            val parameters = when (p.kind) {
                "resistor", "potentiometer", "capacitor" -> {
                    exact[p.id] = p.integerValue
                    when (p.kind) {
                        "capacitor" -> mapOf("capacitance" to p.integerValue * 1e-12)
                        "potentiometer" -> {
                            mapping["w"] = p.wiperSocket
                            mapOf("resistance" to p.integerValue.toDouble(), "position" to p.position)
                        }
                        else -> mapOf("resistance" to p.integerValue.toDouble())
                    }
                }
                "led", "diode" -> mapOf("forwardVoltage" to p.voltage, "dynamicResistance" to p.dynamicResistance)
                "battery" -> mapOf("voltage" to p.voltage, "internalResistance" to p.internalResistance)
                "switch" -> mapOf("closed" to if (p.closed) 1.0 else 0.0)
                else -> error("Unvalidated component")
            }
            ComponentInstance(p.id, "ad200.${p.kind}", "P${index + 1}", mapping.mapValues { node(it.value) },
                parameters, mapping, schematicPosition = project.schematicPositions[p.id]?.toCircuitPosition())
        }
        val wires = project.wires.map { CircuitConnection(node(it.startSocket), node(it.endSocket)) }
        val layout = Ad200Layout(project.id, project.title, project.timestampMillis, project.activeLabId,
            project.version, project.switches.toList(), project.masterPower, project.clockFrequencyHz,
            project.clockRunning, project.wires.map { WireStyle(it.id, it.colorName, it.isManhattan) }, exact)
        // The layout implies column/rail continuity. Store only explicit jumpers, never infer a simulation ground.
        return CircuitModel(sockets.map { ElectricalNode("socket$it") }, wires, chips + parts, null, ad200 = layout)
            .also { it.validateStructure() }
    }

    /** Reject every unrepresentable change, including hidden schematic or subcircuit data. */
    fun exportLegacy(model: CircuitModel): SerializedProject {
        model.validateStructure()
        val board = requireNotNull(model.ad200) { "No legacy layout" }
        val chips = mutableListOf<SerializedChip>()
        val parts = mutableListOf<SerializedComponent>()
        for (part in model.components) {
            if (part.typeId == "ad200.chip") {
                val pos = requireNotNull(part.breadboardPosition)
                chips.add(SerializedChip(part.id, requireNotNull(part.model).id, pos.y.toInt(), pos.x.toInt(),
                    pos.rotationDegrees == 180))
                continue
            }
            val params = part.parameters
            val pins = part.breadboardSockets
            parts.add(SerializedComponent(part.id, part.typeId.removePrefix("ad200."),
                requireNotNull(pins["a"]), requireNotNull(pins["b"]), board.nominalIntegers[part.id] ?: 0L,
                params["voltage"] ?: params["forwardVoltage"] ?: 0.0, params["dynamicResistance"] ?: 20.0,
                params["closed"] == 1.0, params["internalResistance"] ?: 0.0, pins["w"] ?: -1, params["position"] ?: 0.5))
        }
        fun socket(id: String) = requireNotNull(id.removePrefix("socket").toIntOrNull())
        val wires = model.connections.mapIndexed { i, wire ->
            val style = board.wires[i]
            SerializedWire(style.id, socket(wire.first), socket(wire.second), style.color, style.manhattan)
        }
        val schematic = model.components.mapNotNull { part ->
            part.schematicPosition?.let { part.id to ProjectSchematicPosition.from(it) }
        }.toMap()
        val project = SerializedProject(board.projectId, board.sourceVersion, board.title, board.timestampMillis,
            chips, wires, board.switches, board.masterPower, board.clockFrequencyHz, board.clockRunning,
            board.activeLabId, parts, schematicPositions = schematic)
        require(migrate(project) == model) { "Legacy export would lose project data" }
        return project
    }
}
