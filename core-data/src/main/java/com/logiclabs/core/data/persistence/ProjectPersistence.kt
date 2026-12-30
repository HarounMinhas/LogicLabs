package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.bridge.catalog.TTLChipCatalog
import com.logiclabs.core.bridge.topology.AD200Topology
import com.logiclabs.core.bridge.model.WireColor
import com.logiclabs.core.bridge.model.PassiveComponent
import kotlinx.serialization.Serializable

/**
 * One placed DIP package, in the exact form the engine can rebuild it from.
 *
 * Every field mirrors a `BreadboardCircuit.addChip` parameter so deserialization is a
 * straight replay with the original id — ids are the netlist's keys, so preserving them
 * is what makes a reloaded project observably identical to the one that was saved.
 */
@Serializable
data class SerializedChip(
    val id: String,
    val partNumber: String,
    val trench: Int,
    val startColumn: Int,
    val isRotated180: Boolean
)

/** One jumper wire, again in `addWire`'s parameter shape. */
@Serializable
data class SerializedWire(
    val id: String,
    val startSocket: Int,
    val endSocket: Int,
    val colorName: String,
    val isManhattan: Boolean
)

/**
 * A whole breadboard, serialized.
 *
 * Format **v2** adds the console state v1 omitted: master power, the clock generator's
 * frequency and run state, and the curriculum experiment the board was built from (if
 * any). All v2 fields carry defaults so a v1 file — the format that shipped before
 * projects had a home — still parses, with the console falling back to powered-on at
 * 1 Hz, which is the bench's factory state.
 */
@Serializable
data class SerializedComponent(
    val id: String,
    val kind: String,
    val socketA: Int,
    val socketB: Int,
    val integerValue: Long = 0,
    val voltage: Double = 0.0,
    val dynamicResistance: Double = 20.0,
    val closed: Boolean = false,
    val internalResistance: Double = 0.0,
    val wiperSocket: Int = -1,
    val position: Double = 0.5
)

@Serializable
data class ProjectSchematicPosition(val x: Double, val y: Double, val rotationDegrees: Int = 0) {
    init { require(x.isFinite() && y.isFinite()) { "Invalid schematic position" } }
    fun toCircuitPosition() = com.logiclabs.core.circuit.CircuitPosition(x, y, rotationDegrees)
    companion object {
        fun from(position: com.logiclabs.core.circuit.CircuitPosition) =
            ProjectSchematicPosition(position.x, position.y, position.rotationDegrees)
    }
}

@Serializable
data class SerializedProject(
    /** Blank on a project that has never been saved; minted by the repository. */
    val id: String = "",
    val version: Int = 2,
    val title: String = "Untitled Circuit",
    val timestampMillis: Long = System.currentTimeMillis(),
    val chips: List<SerializedChip>,
    val wires: List<SerializedWire>,
    val switches: List<Boolean>,
    val masterPower: Boolean = true,
    val clockFrequencyHz: Double = 1.0,
    val clockRunning: Boolean = true,
    val activeLabId: String? = null,
    val components: List<SerializedComponent> = emptyList(),
    /** Optional shared-project metadata; legacy JSON omits these fields while they are default. */
    val description: String = "",
    val settings: ProjectSettings = ProjectSettings(),
    val localModels: List<ProjectLocalModel> = emptyList(),
    val modelBindings: Map<String, ProjectModelKey> = emptyMap(),
    /** Optional shared-model schematic positions keyed by component ID. */
    val schematicPositions: Map<String, ProjectSchematicPosition> = emptyMap()
)

/**
 * Pure circuit ⇄ data translation with no I/O and no Android types, so it is unit
 * testable on the JVM and reusable by every storage backend (files, drafts, shares).
 */
object ProjectPersistence {

    fun serialize(
        circuit: BreadboardCircuit,
        title: String = "Untitled Circuit",
        activeLabId: String? = null,
        metadata: SerializedProject? = null
    ): SerializedProject = SerializedProject(
        title = title,
        version = if (circuit.passives.isEmpty()) 2 else 3,
        chips = circuit.placedChips.map {
            SerializedChip(
                id = it.placedIc.id,
                partNumber = it.placedIc.partNumber,
                trench = it.placedIc.trench,
                startColumn = it.placedIc.startColumn,
                isRotated180 = it.placedIc.isRotated180
            )
        },
        wires = circuit.wires.map {
            SerializedWire(
                id = it.id,
                startSocket = it.startSocket,
                endSocket = it.endSocket,
                colorName = it.color.name,
                isManhattan = it.isManhattan
            )
        },
        switches = circuit.switches.toList(),
        masterPower = circuit.masterPower,
        clockFrequencyHz = circuit.clockFrequencyHz,
        clockRunning = circuit.clockRunning,
        activeLabId = activeLabId,
        components = circuit.passives.map { p ->
            when (p) {
                is PassiveComponent.Resistor -> SerializedComponent(p.id, "resistor", p.socketA, p.socketB, integerValue = p.resistanceOhms)
                is PassiveComponent.Capacitor -> SerializedComponent(p.id, "capacitor", p.socketA, p.socketB, integerValue = p.capacitancePicoFarads)
                is PassiveComponent.Led -> SerializedComponent(p.id, "led", p.socketA, p.socketB, voltage = p.forwardVoltage, dynamicResistance = p.dynamicResistanceOhms)
                is PassiveComponent.Battery -> SerializedComponent(p.id, "battery", p.socketA, p.socketB, voltage = p.voltage, internalResistance = p.internalResistanceOhms)
                is PassiveComponent.Diode -> SerializedComponent(p.id, "diode", p.socketA, p.socketB, voltage = p.forwardVoltage, dynamicResistance = p.dynamicResistanceOhms)
                is PassiveComponent.Potentiometer -> SerializedComponent(p.id, "potentiometer", p.socketA, p.socketB, integerValue = p.resistanceOhms, wiperSocket = p.wiperSocket, position = p.position)
                is PassiveComponent.Switch -> SerializedComponent(p.id, "switch", p.socketA, p.socketB, closed = p.closed)
            }
        }
    ).let { saved ->
        if (metadata == null) saved else {
            val componentIds = saved.chips.map { it.id }.toSet() + saved.components.map { it.id }.toSet()
            saved.copy(
                description = metadata.description,
                settings = metadata.settings,
                localModels = metadata.localModels,
                modelBindings = metadata.modelBindings.filterKeys { it in componentIds },
                schematicPositions = metadata.schematicPositions.filterKeys { it in componentIds }
            )
        }
    }

    /** Validate before clearing the active board; malformed imports must not destroy work. */
    fun validate(project: SerializedProject) {
        require(project.version in 1..3) { "Unsupported project version: ${project.version}" }
        require(project.chips.size <= 255 && project.wires.size <= 65535 && project.components.size <= 4096) {
            "Project exceeds board limits"
        }
        require(project.clockFrequencyHz.isFinite() && project.clockFrequencyHz >= 0.0 &&
            project.clockFrequencyHz.toFloat().isFinite()) { "Invalid clock frequency" }
        require(project.switches.size <= 8) { "Too many console switches" }
        require(project.chips.map { it.id }.toSet().size == project.chips.size &&
            project.wires.map { it.id }.toSet().size == project.wires.size &&
            project.components.map { it.id }.toSet().size == project.components.size) { "Duplicate instance ID" }
        for (c in project.chips) {
            val model = requireNotNull(TTLChipCatalog.create(c.partNumber)) { "Unknown IC: ${c.partNumber}" }
            require(c.startColumn in 0 until AD200Topology.COLUMNS_PER_BLOCK) { "Invalid IC start column" }
            for (pin in 1..model.pinCount) AD200Topology.icPinSocket(c.trench, c.startColumn, pin, model.pinCount, c.isRotated180)
        }
        for (w in project.wires) require(
            w.startSocket in 0 until AD200Topology.TOTAL_NETLIST_NODES &&
            w.endSocket in 0 until AD200Topology.TOTAL_NETLIST_NODES
        ) { "Invalid wire socket" }
        for (p in project.components) CircuitShareBytecode.validateComponent(p)
        val componentIds = project.chips.map { it.id }.toSet() + project.components.map { it.id }.toSet()
        SharedProjectCodec.validateProjectMetadata(project.title, project.description, project.localModels,
            project.settings, project.modelBindings, componentIds)
        require(project.schematicPositions.size <= 4351 && project.schematicPositions.keys.all { it in componentIds }) {
            "Schematic position refers to an unknown component"
        }
    }

    fun deserialize(project: SerializedProject, circuit: BreadboardCircuit, initializeSimulation: Boolean = true) {
        validate(project)
        circuit.clearAll()
        for (c in project.chips) {
            circuit.addChip(c.partNumber, c.trench, c.startColumn, c.isRotated180, c.id)
        }
        for (w in project.wires) {
            val color = try {
                WireColor.valueOf(w.colorName)
            } catch (_: Exception) {
                // A colour name from a future palette (or a hand-edited file) must not
                // take the whole project down; red is the classic default jumper.
                WireColor.RED
            }
            circuit.addWire(w.startSocket, w.endSocket, color, w.isManhattan, w.id)
        }
        for (p in project.components) {
            when (p.kind) {
                "resistor" -> circuit.addResistor(p.socketA, p.socketB, p.integerValue, p.id)
                "capacitor" -> circuit.addCapacitor(p.socketA, p.socketB, p.integerValue, p.id)
                "led" -> circuit.addLed(p.socketA, p.socketB, p.voltage, p.dynamicResistance, p.id)
                "battery" -> circuit.addBattery(p.socketA, p.socketB, p.voltage, p.id, p.internalResistance)
                "diode" -> circuit.addDiode(p.socketA, p.socketB, p.voltage, p.dynamicResistance, p.id)
                "potentiometer" -> circuit.addPotentiometer(p.socketA, p.socketB, p.wiperSocket, p.integerValue, p.position, p.id)
                "switch" -> circuit.addSwitch(p.socketA, p.socketB, p.closed, p.id)
                else -> throw IllegalArgumentException("Unknown component kind: ${p.kind}")
            }
        }
        circuit.switches.fill(false)
        for (i in project.switches.indices) {
            if (i in circuit.switches.indices) {
                circuit.switches[i] = project.switches[i]
            }
        }
        circuit.masterPower = project.masterPower
        circuit.clockFrequencyHz = project.clockFrequencyHz
        circuit.clockRunning = project.clockRunning
        if (initializeSimulation) circuit.step() else circuit.rebuildNetlist()
    }
}
