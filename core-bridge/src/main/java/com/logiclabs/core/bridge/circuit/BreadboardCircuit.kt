package com.logiclabs.core.bridge.circuit

import com.logiclabs.core.bridge.catalog.ChipModel
import com.logiclabs.core.bridge.catalog.TTLChipCatalog
import com.logiclabs.core.bridge.model.ElectricalLevel
import com.logiclabs.core.bridge.model.JumperWire
import com.logiclabs.core.bridge.model.PassiveComponent
import com.logiclabs.core.bridge.model.PlacedIC
import com.logiclabs.core.bridge.model.PinRole
import com.logiclabs.core.bridge.model.SimulationMode
import com.logiclabs.core.bridge.model.WireColor
import com.logiclabs.core.bridge.netlist.NetlistDsu
import com.logiclabs.core.bridge.topology.AD200Topology
import java.util.UUID

class OscilloscopeBuffer(val capacity: Int = 8192) {
    val buffer = FloatArray(capacity)
    var writeIndex = 0
    var totalSamples = 0L

    fun sample(voltage: Float) {
        buffer[writeIndex] = voltage
        writeIndex = (writeIndex + 1) % capacity
        totalSamples++
    }

    fun latestSample(): Float {
        val idx = if (writeIndex == 0) capacity - 1 else writeIndex - 1
        return buffer[idx]
    }

    fun clear() {
        buffer.fill(0f)
        writeIndex = 0
        totalSamples = 0L
    }
}

class BreadboardCircuit {

    val dsu = NetlistDsu()

    val placedChips = mutableListOf<PlacedChipRuntime>()
    val wires = mutableListOf<JumperWire>()
    val passives = mutableListOf<PassiveComponent>()

    // Console Peripherals State
    var masterPower: Boolean = true
    val switches = BooleanArray(8) { false }
    var pulserAPressed: Boolean = false
    var pulserBPressed: Boolean = false
    var clockFrequencyHz: Double = 1.0
    var clockRunning: Boolean = true
    var clockState: Boolean = false
    val ledValues = BooleanArray(8) { false }
    val ledPovDutyCycles = FloatArray(8) { 0.0f }
    val seg7Digits = IntArray(2) { 0 }

    // Oscilloscope
    val scopeCh1 = OscilloscopeBuffer()
    val scopeCh2 = OscilloscopeBuffer()
    var probe1Socket: Int? = null
    var probe2Socket: Int? = null

    // Safeguards & Diagnostics
    var isReversePolarityBurned: Boolean = false
    var isOscillationClamped: Boolean = false
    var contentionDetected: Boolean = false
    var burnedChipId: String? = null

    // Simulation Physics Mode (IDEAL vs PRACTICAL)
    var simulationMode: SimulationMode = SimulationMode.IDEAL
    val burnedChipIds: MutableSet<String> = mutableSetOf()
    val chipExplosionTimestamps: MutableMap<String, Long> = mutableMapOf()

    /** Restores all burned ICs back to operational condition, resetting faults and re-running simulation. */
    fun restoreBurnedChips() {
        burnedChipIds.clear()
        chipExplosionTimestamps.clear()
        isReversePolarityBurned = false
        burnedChipId = null
        contentionDetected = false
        for (chip in placedChips) {
            chip.internalState = chip.model.initialInternalState()
        }
        rebuildNetlist()
        step()
    }

    // Net resolved electrical levels
    val netLevels = mutableMapOf<Int, ElectricalLevel>()

    private val stablePinLevelsLastStep = mutableMapOf<String, Map<Int, ElectricalLevel>>()

    data class PlacedChipRuntime(
        val placedIc: PlacedIC,
        val model: ChipModel,
        var internalState: Any? = model.initialInternalState()
    ) {
        fun getPinSocket(pinNumber: Int): Int {
            return AD200Topology.icPinSocket(placedIc.trench, placedIc.startColumn, pinNumber, model.pinCount, placedIc.isRotated180)
        }
    }

    fun addChip(partNumber: String, trench: Int, startColumn: Int, isRotated180: Boolean = false, id: String = UUID.randomUUID().toString()): PlacedChipRuntime {
        val model = TTLChipCatalog.create(partNumber)
            ?: throw IllegalArgumentException("Unknown IC part number: $partNumber")
        val placed = PlacedChipRuntime(
            PlacedIC(id, partNumber, trench, startColumn, isRotated180),
            model
        )
        // Validate the full package footprint before changing the board.
        for (pin in 1..model.pinCount) placed.getPinSocket(pin)
        placedChips.add(placed)
        rebuildNetlist()
        return placed
    }

    fun removeChip(id: String) {
        val chip = placedChips.find { it.placedIc.id == id }
        if (chip != null) {
            val chipSockets = (1..chip.model.pinCount).map { chip.getPinSocket(it) }.toSet()
            wires.removeAll { it.startSocket in chipSockets || it.endSocket in chipSockets }
        }
        placedChips.removeAll { it.placedIc.id == id }
        stablePinLevelsLastStep.remove(id)
        burnedChipIds.remove(id)
        chipExplosionTimestamps.remove(id)
        if (burnedChipId == id) {
            isReversePolarityBurned = false
            burnedChipId = null
        }
        rebuildNetlist()
        step()
    }

    private fun getChipColumnSockets(chip: PlacedChipRuntime): List<List<Int>> {
        return (1..chip.model.pinCount).map { pin ->
            val pinSock = chip.getPinSocket(pin)
            val block = pinSock / AD200Topology.SOCKETS_PER_BLOCK
            val rem = pinSock % AD200Topology.SOCKETS_PER_BLOCK
            val col = rem / AD200Topology.ROWS_PER_BLOCK
            (0 until AD200Topology.ROWS_PER_BLOCK).map { r ->
                AD200Topology.terminalSocket(block, col, r)
            }
        }
    }

    fun rotateChip(id: String): Boolean {
        val idx = placedChips.indexOfFirst { it.placedIc.id == id }
        if (idx != -1) {
            val current = placedChips[idx]
            val oldPinCols = getChipColumnSockets(current)
            val newPlacedIc = current.placedIc.copy(isRotated180 = !current.placedIc.isRotated180)
            val updated = current.copy(placedIc = newPlacedIc)
            placedChips[idx] = updated
            val newPinCols = getChipColumnSockets(updated)

            val socketMapping = mutableMapOf<Int, Int>()
            for (p in oldPinCols.indices) {
                val oldSocks = oldPinCols[p]
                val newSocks = newPinCols[p]
                for (r in oldSocks.indices) {
                    socketMapping[oldSocks[r]] = newSocks[r]
                }
            }

            for (wIdx in wires.indices) {
                val w = wires[wIdx]
                val newStart = socketMapping[w.startSocket] ?: w.startSocket
                val newEnd = socketMapping[w.endSocket] ?: w.endSocket
                if (newStart != w.startSocket || newEnd != w.endSocket) {
                    wires[wIdx] = w.copy(startSocket = newStart, endSocket = newEnd)
                }
            }
            rebuildNetlist()
            step()
            return true
        }
        return false
    }

    fun moveChip(id: String, newTrench: Int, newStartColumn: Int): Boolean {
        val idx = placedChips.indexOfFirst { it.placedIc.id == id }
        if (idx == -1) return false

        val current = placedChips[idx]
        val half = current.model.pinCount / 2
        val maxCol = AD200Topology.COLUMNS_PER_BLOCK - half

        // Validate boundary constraints
        if (newStartColumn !in 0..maxCol || newTrench !in 1..2) {
            return false
        }

        // Check collision against any other chip in the target trench
        val newRange = newStartColumn until (newStartColumn + half)
        for (other in placedChips) {
            if (other.placedIc.id == id) continue
            if (other.placedIc.trench == newTrench) {
                val otherHalf = other.model.pinCount / 2
                val otherRange = other.placedIc.startColumn until (other.placedIc.startColumn + otherHalf)
                if (maxOf(newRange.first, otherRange.first) < minOf(newRange.last + 1, otherRange.last + 1)) {
                    return false
                }
            }
        }

        val oldPinCols = getChipColumnSockets(current)
        val newPlacedIc = current.placedIc.copy(trench = newTrench, startColumn = newStartColumn)
        val updated = current.copy(placedIc = newPlacedIc)
        placedChips[idx] = updated
        val newPinCols = getChipColumnSockets(updated)

        // Exclude sockets belonging to all other chips
        val otherChipsSockets = placedChips
            .filter { it.placedIc.id != id }
            .flatMap { getChipColumnSockets(it).flatten() }
            .toSet()

        val thisChipOldSockets = oldPinCols.flatten().toSet()
        val hasConnectedWires = wires.any {
            (it.startSocket in thisChipOldSockets && it.startSocket !in otherChipsSockets) ||
            (it.endSocket in thisChipOldSockets && it.endSocket !in otherChipsSockets)
        }

        // Empty chip protection: if no connected wires, skip wire migration completely
        if (hasConnectedWires) {
            val socketMapping = mutableMapOf<Int, Int>()
            for (p in oldPinCols.indices) {
                val oldSocks = oldPinCols[p]
                val newSocks = newPinCols[p]
                for (r in oldSocks.indices) {
                    val oldSock = oldSocks[r]
                    if (oldSock !in otherChipsSockets) {
                        socketMapping[oldSock] = newSocks[r]
                    }
                }
            }

            for (wIdx in wires.indices) {
                val w = wires[wIdx]
                val newStart = socketMapping[w.startSocket] ?: w.startSocket
                val newEnd = socketMapping[w.endSocket] ?: w.endSocket
                if (newStart != w.startSocket || newEnd != w.endSocket) {
                    wires[wIdx] = w.copy(startSocket = newStart, endSocket = newEnd)
                }
            }
        }

        rebuildNetlist()
        step()
        return true
    }

    fun updateWireEndpoints(id: String, newStart: Int, newEnd: Int): Boolean {
        val idx = wires.indexOfFirst { it.id == id }
        if (idx != -1) {
            require(newStart in 0 until AD200Topology.TOTAL_NETLIST_NODES &&
                newEnd in 0 until AD200Topology.TOTAL_NETLIST_NODES)
            wires[idx] = wires[idx].copy(startSocket = newStart, endSocket = newEnd)
            rebuildNetlist()
            step()
            return true
        }
        return false
    }

    fun flipWire(id: String): Boolean {
        val idx = wires.indexOfFirst { it.id == id }
        if (idx != -1) {
            val w = wires[idx]
            wires[idx] = w.copy(startSocket = w.endSocket, endSocket = w.startSocket)
            rebuildNetlist()
            step()
            return true
        }
        return false
    }

    fun toggleWireRouting(id: String): Boolean {
        val idx = wires.indexOfFirst { it.id == id }
        if (idx != -1) {
            val w = wires[idx]
            wires[idx] = w.copy(isManhattan = !w.isManhattan)
            rebuildNetlist()
            step()
            return true
        }
        return false
    }

    fun rotateWire(id: String): Boolean {
        val idx = wires.indexOfFirst { it.id == id }
        if (idx != -1) {
            val w = wires[idx]
            val s = w.startSocket
            val e = w.endSocket
            if (s < AD200Topology.TOTAL_TERMINAL_SOCKETS && e < AD200Topology.TOTAL_TERMINAL_SOCKETS) {
                val sBlock = s / AD200Topology.SOCKETS_PER_BLOCK
                val sRem = s % AD200Topology.SOCKETS_PER_BLOCK
                val sCol = sRem / AD200Topology.ROWS_PER_BLOCK
                val sRow = sRem % AD200Topology.ROWS_PER_BLOCK

                val eBlock = e / AD200Topology.SOCKETS_PER_BLOCK
                val eRem = e % AD200Topology.SOCKETS_PER_BLOCK
                val eCol = eRem / AD200Topology.ROWS_PER_BLOCK
                val eRow = eRem % AD200Topology.ROWS_PER_BLOCK

                if (sBlock == eBlock) {
                    val dCol = eCol - sCol
                    val dRow = eRow - sRow
                    // 90-degree rotation: (dCol, dRow) -> (-dRow, dCol)
                    val newCol = (sCol - dRow).coerceIn(0, AD200Topology.COLUMNS_PER_BLOCK - 1)
                    val newRow = (sRow + dCol).coerceIn(0, AD200Topology.ROWS_PER_BLOCK - 1)
                    val newEnd = AD200Topology.terminalSocket(sBlock, newCol, newRow)
                    wires[idx] = w.copy(endSocket = newEnd)
                } else {
                    // Across blocks: flip endpoints
                    wires[idx] = w.copy(startSocket = e, endSocket = s)
                }
            } else {
                wires[idx] = w.copy(startSocket = e, endSocket = s)
            }
            rebuildNetlist()
            step()
            return true
        }
        return false
    }

    fun moveWire(id: String, deltaCol: Int, deltaRow: Int): Boolean {
        val idx = wires.indexOfFirst { it.id == id }
        if (idx != -1) {
            val w = wires[idx]
            fun shiftSocket(sock: Int): Int {
                if (sock < AD200Topology.TOTAL_TERMINAL_SOCKETS) {
                    val block = sock / AD200Topology.SOCKETS_PER_BLOCK
                    val rem = sock % AD200Topology.SOCKETS_PER_BLOCK
                    val col = (rem / AD200Topology.ROWS_PER_BLOCK + deltaCol).coerceIn(0, AD200Topology.COLUMNS_PER_BLOCK - 1)
                    val row = (rem % AD200Topology.ROWS_PER_BLOCK + deltaRow).coerceIn(0, AD200Topology.ROWS_PER_BLOCK - 1)
                    return AD200Topology.terminalSocket(block, col, row)
                }
                return sock
            }
            val newStart = shiftSocket(w.startSocket)
            val newEnd = shiftSocket(w.endSocket)
            wires[idx] = w.copy(startSocket = newStart, endSocket = newEnd)
            rebuildNetlist()
            step()
            return true
        }
        return false
    }

    fun addWire(startSocket: Int, endSocket: Int, color: WireColor = WireColor.RED, isManhattan: Boolean = false, id: String = UUID.randomUUID().toString()): JumperWire {
        require(startSocket in 0 until AD200Topology.TOTAL_NETLIST_NODES &&
            endSocket in 0 until AD200Topology.TOTAL_NETLIST_NODES)
        val sameSocketCount = wires.count {
            (it.startSocket == startSocket && it.endSocket == endSocket) ||
            (it.startSocket == endSocket && it.endSocket == startSocket) ||
            it.startSocket == startSocket || it.endSocket == endSocket
        }
        val elevation = (sameSocketCount % 4)
        val wire = JumperWire(id, startSocket, endSocket, color, elevation, isManhattan)
        wires.add(wire)
        rebuildNetlist()
        return wire
    }

    fun removeWire(id: String) {
        wires.removeAll { it.id == id }
        rebuildNetlist()
    }

    fun clearWires() {
        wires.clear()
        rebuildNetlist()
    }

    fun addResistor(socketA: Int, socketB: Int, ohms: Long = 1000L, id: String = UUID.randomUUID().toString()): PassiveComponent.Resistor {
        require(ohms > 0) { "Resistance must be positive" }
        return addPassive(PassiveComponent.Resistor(id, socketA, socketB, ohms))
    }

    fun addCapacitor(socketA: Int, socketB: Int, picoFarads: Long = 100_000L, id: String = UUID.randomUUID().toString()): PassiveComponent.Capacitor {
        require(picoFarads > 0) { "Capacitance must be positive" }
        return addPassive(PassiveComponent.Capacitor(id, socketA, socketB, picoFarads))
    }

    fun addLed(anode: Int, cathode: Int, forwardVoltage: Double = 2.0, dynamicResistanceOhms: Double = 20.0, id: String = UUID.randomUUID().toString()): PassiveComponent.Led =
        addPassive(PassiveComponent.Led(id, anode, cathode, forwardVoltage, dynamicResistanceOhms))

    fun addBattery(positive: Int, negative: Int, voltage: Double = 5.0, id: String = UUID.randomUUID().toString(), internalResistanceOhms: Double = 0.0): PassiveComponent.Battery =
        addPassive(PassiveComponent.Battery(id, positive, negative, voltage, internalResistanceOhms))

    fun addDiode(a: Int, b: Int, forwardVoltage: Double = 0.7, dynamicResistanceOhms: Double = 2.0, id: String = UUID.randomUUID().toString()) =
        addPassive(PassiveComponent.Diode(id, a, b, forwardVoltage, dynamicResistanceOhms))

    fun addPotentiometer(a: Int, b: Int, wiper: Int, resistanceOhms: Long = 10000, position: Double = 0.5, id: String = UUID.randomUUID().toString()) =
        addPassive(PassiveComponent.Potentiometer(id, a, b, wiper, resistanceOhms, position))

    fun addSwitch(socketA: Int, socketB: Int, closed: Boolean = false, id: String = UUID.randomUUID().toString()): PassiveComponent.Switch =
        addPassive(PassiveComponent.Switch(id, socketA, socketB, closed))

    fun setSwitchClosed(id: String, closed: Boolean): Boolean {
        val index = passives.indexOfFirst { it.id == id && it is PassiveComponent.Switch }
        if (index < 0) return false
        val component = passives[index] as PassiveComponent.Switch
        if (component.closed == closed) return true
        passives[index] = component.copy(closed = closed)
        // Switching is a physical transient, not an editor topology reset.
        netLevels.clear()
        rebuildNetlist()
        step()
        return true
    }

    private fun <T : PassiveComponent> addPassive(component: T): T {
        require(component.socketA in 0 until AD200Topology.TOTAL_BREADBOARD_SOCKETS)
        require(component.socketB in 0 until AD200Topology.TOTAL_BREADBOARD_SOCKETS)
        if (component is PassiveComponent.Potentiometer)
            require(component.wiperSocket in 0 until AD200Topology.TOTAL_BREADBOARD_SOCKETS)
        require(component.socketA != component.socketB) { "Component terminals must occupy distinct sockets" }
        require(passives.none { it.id == component.id }) { "Duplicate passive component id" }
        passives.add(component)
        rebuildNetlist()
        return component
    }

    fun updatePassive(component: PassiveComponent): Boolean {
        val index = passives.indexOfFirst { it.id == component.id }
        if (index < 0) return false
        require(component.socketA in 0 until AD200Topology.TOTAL_BREADBOARD_SOCKETS)
        require(component.socketB in 0 until AD200Topology.TOTAL_BREADBOARD_SOCKETS)
        if (component is PassiveComponent.Potentiometer)
            require(component.wiperSocket in 0 until AD200Topology.TOTAL_BREADBOARD_SOCKETS)
        require(component.socketA != component.socketB)
        require(passives[index]::class == component::class)
        when (component) {
            is PassiveComponent.Resistor -> require(component.resistanceOhms > 0)
            is PassiveComponent.Capacitor -> require(component.capacitancePicoFarads > 0)
            else -> Unit
        }
        if (passives[index] == component) return true
        passives[index] = component
        step()
        return true
    }

    fun movePassive(id: String, a: Int, b: Int, wiper: Int? = null): Boolean {
        val p = passives.firstOrNull { it.id == id } ?: return false
        return updatePassive(when (p) {
            is PassiveComponent.Resistor -> p.copy(socketA = a, socketB = b)
            is PassiveComponent.Capacitor -> p.copy(socketA = a, socketB = b)
            is PassiveComponent.Led -> p.copy(socketA = a, socketB = b)
            is PassiveComponent.Battery -> p.copy(socketA = a, socketB = b)
            is PassiveComponent.Diode -> p.copy(socketA = a, socketB = b)
            is PassiveComponent.Potentiometer -> {
                val w = wiper ?: p.wiperSocket
                if (w == a || w == b || w !in 0 until AD200Topology.TOTAL_BREADBOARD_SOCKETS) return false
                p.copy(socketA = a, socketB = b, wiperSocket = w)
            }
            is PassiveComponent.Switch -> p.copy(socketA = a, socketB = b)
        })
    }

    fun rotatePassive(id: String): Boolean {
        val p = passives.firstOrNull { it.id == id } ?: return false
        return movePassive(id, p.socketB, p.socketA)
    }

    fun removePassive(id: String): Boolean {
        val removed = passives.removeAll { it.id == id }
        if (removed) rebuildNetlist()
        return removed
    }

    fun clearAll() {
        placedChips.clear()
        wires.clear()
        passives.clear()
        resetAnalogState()
        analogTopology = null
        netLevels.clear()
        stablePinLevelsLastStep.clear()
        burnedChipIds.clear()
        chipExplosionTimestamps.clear()
        isReversePolarityBurned = false
        isOscillationClamped = false
        contentionDetected = false
        burnedChipId = null
        rebuildNetlist()
    }

    /**
     * Creates an isolated deep snapshot of this circuit's placed ICs, wires, passives,
     * and control peripheral states. The returned circuit can be simulated, stepped, or
     * mutated on background threads without racing against the active UI render loop.
     */
    fun snapshot(): BreadboardCircuit {
        val copy = BreadboardCircuit()
        copy.masterPower = this.masterPower
        copy.simulationMode = this.simulationMode
        for (chip in this.placedChips) {
            val model = TTLChipCatalog.create(chip.placedIc.partNumber) ?: continue
            val placed = PlacedChipRuntime(
                chip.placedIc.copy(),
                model,
                chip.internalState
            )
            copy.placedChips.add(placed)
        }
        copy.wires.addAll(this.wires)
        copy.passives.addAll(this.passives)
        for (i in 0 until 8) {
            copy.switches[i] = this.switches[i]
        }
        copy.pulserAPressed = this.pulserAPressed
        copy.pulserBPressed = this.pulserBPressed
        copy.clockFrequencyHz = this.clockFrequencyHz
        copy.clockRunning = this.clockRunning
        copy.clockState = this.clockState
        copy.rebuildNetlist()
        copy.capacitorVoltages.putAll(this.capacitorVoltages)
        copy.step()
        return copy
    }

    fun rebuildNetlist() {
        // Compare actual editor state, including edits through legacy public lists.
        // Do not reset charge on ordinary simulation ticks or switch toggles.
        val topology = if (passives.isEmpty()) null else AnalogTopology(
            placedChips.map { it.placedIc },
            wires.map { minOf(it.startSocket, it.endSocket) to maxOf(it.startSocket, it.endSocket) },
            passives.map { if (it is PassiveComponent.Switch) it.copy(closed = false) else it }
        )
        if (topology != analogTopology) {
            resetAnalogState()
            netLevels.clear()
            analogTopology = topology
        }
        dsu.resetToBase()

        // 1. Merge jumper wires
        for (w in wires) {
            dsu.union(w.startSocket, w.endSocket)
        }

        // 2. Merge closed ideal switches; resistors retain their resistance.
        for (p in passives) {
            if (p is PassiveComponent.Switch && p.closed) {
                dsu.union(p.socketA, p.socketB)
            }
        }
    }

    private data class AnalogTopology(
        val chips: List<PlacedIC>,
        val wires: List<Pair<Int, Int>>,
        val components: List<PassiveComponent>
    )
    private var analogTopology: AnalogTopology? = null
    private val capacitorVoltages = mutableMapOf<String, Double>()
    private var lastAnalogTickNanos: Long? = null

    var dcResult = DcSolver.Result(emptyMap(), emptyMap())
        private set

    /** Reset educational transient history; the next step starts with uncharged capacitors. */
    fun resetAnalogState() {
        capacitorVoltages.clear()
        lastAnalogTickNanos = null
        dcResult = DcSolver.Result(emptyMap(), emptyMap())
    }

    fun step() = advance(null)

    /** Explicit physical timestep for deterministic tests and offline analysis. */
    fun step(dtSeconds: Double) {
        require(dtSeconds.isFinite() && dtSeconds > 0.0)
        advance(dtSeconds)
    }

    private fun advance(dtSeconds: Double?) {
        rebuildNetlist()
        val now = System.nanoTime()
        val dt = dtSeconds ?: (lastAnalogTickNanos?.let { ((now - it) / 1e9).coerceIn(1e-6, 0.1) } ?: 0.001)
        lastAnalogTickNanos = if (dtSeconds == null) now else null
        val capacitors = passives.filterIsInstance<PassiveComponent.Capacitor>()
        capacitorVoltages.keys.retainAll(capacitors.map { it.id }.toSet())
        fun solveAnalog(driverLevels: Map<Int, ElectricalLevel> = emptyMap()) {
            val drivers = driverLevels.mapNotNull { (socket, level) ->
                if (level != ElectricalLevel.HIGH && level != ElectricalLevel.LOW) null
                else if (socket == AD200Topology.TERM_POWER_GND) null
                else DcSolver.Driver(socket, if (level == ElectricalLevel.HIGH) 5.0 else 0.0,
                    if (socket == AD200Topology.TERM_POWER_VCC) 0.1 else 50.0)
            }
            dcResult = DcSolver.solve(passives, dt, capacitorVoltages,
                referenceSocket = if (masterPower) AD200Topology.TERM_POWER_GND else null,
                drivers = drivers) { dsu.find(it) }
        }
        fun commitCapacitors() {
            if (dcResult.error == null) for (p in capacitors) {
                val voltage = dcResult.voltageBetween(dsu.find(p.socketA), dsu.find(p.socketB)) ?: continue
                capacitorVoltages[p.id] = voltage
            }
        }
        fun applyAnalogInputs() {
            val ground = dsu.find(AD200Topology.TERM_POWER_GND)
            for (root in dcResult.voltages.keys) {
                if (netLevels[root] != null && netLevels[root] != ElectricalLevel.HIGH_Z) continue
                val voltage = dcResult.voltageBetween(root, ground) ?: continue
                netLevels[root] = when {
                    voltage in -0.5..0.8 -> ElectricalLevel.LOW
                    voltage in 2.0..5.5 -> ElectricalLevel.HIGH
                    else -> ElectricalLevel.HIGH_Z
                }
            }
        }
        isOscillationClamped = false
        contentionDetected = false

        if (!masterPower || isReversePolarityBurned) {
            solveAnalog()
            commitCapacitors()
            netLevels.clear()
            ledValues.fill(false)
            ledPovDutyCycles.fill(0.0f)
            seg7Digits.fill(0)
            scopeCh1.sample(0.0f)
            scopeCh2.sample(0.0f)
            return
        }

        contentionDetected = false
        val maxStabilizationPasses = 30
        var pass = 0
        var stateChanged = true

        // Initialize iteration pin levels from previous step's stable levels
        val chipIterationPrevPins = mutableMapOf<String, Map<Int, ElectricalLevel>>()
        for (chip in placedChips) {
            chipIterationPrevPins[chip.placedIc.id] = stablePinLevelsLastStep[chip.placedIc.id] ?: emptyMap()
        }

        fun applyExternalDrivers(drivers: MutableMap<Int, ElectricalLevel>) {
            // VCC & GND terminals
            drivers[AD200Topology.TERM_POWER_VCC] = ElectricalLevel.HIGH
            drivers[AD200Topology.TERM_POWER_GND] = ElectricalLevel.LOW

            // Switches SW0..SW7
            for (i in 0..7) {
                val swSocket = AD200Topology.TERM_SW0 + i
                drivers[swSocket] = if (switches[i]) ElectricalLevel.HIGH else ElectricalLevel.LOW
            }

            // Pulsers A and B (cross-coupled active-LOW pushbuttons: normally P=0, ~P=1; when pressed P=1, ~P=0)
            drivers[AD200Topology.TERM_PULSER_A_P] = if (pulserAPressed) ElectricalLevel.HIGH else ElectricalLevel.LOW
            drivers[AD200Topology.TERM_PULSER_A_N] = if (pulserAPressed) ElectricalLevel.LOW else ElectricalLevel.HIGH
            drivers[AD200Topology.TERM_PULSER_B_P] = if (pulserBPressed) ElectricalLevel.HIGH else ElectricalLevel.LOW
            drivers[AD200Topology.TERM_PULSER_B_N] = if (pulserBPressed) ElectricalLevel.LOW else ElectricalLevel.HIGH

            // Stepped Clock Generator
            if (clockRunning && clockFrequencyHz > 0.0) {
                drivers[AD200Topology.TERM_CLK] = if (clockState) ElectricalLevel.HIGH else ElectricalLevel.LOW
                drivers[AD200Topology.TERM_CLK_INV] = if (!clockState) ElectricalLevel.HIGH else ElectricalLevel.LOW
            }
        }

        // 1. Update external drivers in netLevels without wiping retained chip output states
        val initDrivers = mutableMapOf<Int, ElectricalLevel>()
        applyExternalDrivers(initDrivers)
        for ((sock, lvl) in initDrivers) {
            val root = dsu.find(sock)
            netLevels[root] = lvl
        }

        solveAnalog(initDrivers)
        applyAnalogInputs()

        // 2. Multi-pass relaxation loop
        while (stateChanged && pass < maxStabilizationPasses) {
            pass++
            stateChanged = false

            val currentDrivers = mutableMapOf<Int, ElectricalLevel>()
            applyExternalDrivers(currentDrivers)

            // Evaluate all placed ICs based on current netLevels
            for (chip in placedChips) {
                // If chip is already burned, skip evaluating outputs (dead chip)
                if (chip.placedIc.id in burnedChipIds) {
                    continue
                }

                val pinLevels = mutableMapOf<Int, ElectricalLevel>()
                for (pinNum in 1..chip.model.pinCount) {
                    val sock = chip.getPinSocket(pinNum)
                    val net = dsu.find(sock)
                    pinLevels[pinNum] = netLevels[net] ?: ElectricalLevel.HIGH_Z
                }

                val prevPins = chipIterationPrevPins[chip.placedIc.id] ?: emptyMap()
                val result = chip.model.evaluate(pinLevels, prevPins, chip.internalState)
                chip.internalState = result.nextInternalState
                chipIterationPrevPins[chip.placedIc.id] = HashMap(pinLevels)

                if (result.isReversePolarity) {
                    if (simulationMode == SimulationMode.PRACTICAL) {
                        if (chip.placedIc.id !in burnedChipIds) {
                            burnedChipIds.add(chip.placedIc.id)
                            chipExplosionTimestamps[chip.placedIc.id] = System.currentTimeMillis()
                        }
                    }
                    isReversePolarityBurned = true
                    burnedChipId = chip.placedIc.id
                    netLevels.clear()
                    ledValues.fill(false)
                    ledPovDutyCycles.fill(0.0f)
                    seg7Digits.fill(0)
                    return
                }

                if (result.isPowered) {
                    for ((pinNum, lvl) in result.outputLevels) {
                        val sock = chip.getPinSocket(pinNum)
                        currentDrivers[sock] = lvl
                    }
                }
            }

            // Snapshot old net levels and re-resolve with new drivers
            val oldNetLevels = HashMap(netLevels)
            resolveNets(currentDrivers)
            solveAnalog(currentDrivers)
            applyAnalogInputs()

            // In PRACTICAL mode: check if any output pin of an IC encountered CONTENTION (short to opposing rail/driver)
            if (simulationMode == SimulationMode.PRACTICAL) {
                for (chip in placedChips) {
                    if (chip.placedIc.id in burnedChipIds) continue
                    for (pinNum in 1..chip.model.pinCount) {
                        if (chip.model.pins[pinNum]?.role == PinRole.OUTPUT) {
                            val sock = chip.getPinSocket(pinNum)
                            val net = dsu.find(sock)
                            if (netLevels[net] == ElectricalLevel.CONTENTION) {
                                burnedChipIds.add(chip.placedIc.id)
                                chipExplosionTimestamps[chip.placedIc.id] = System.currentTimeMillis()
                                burnedChipId = chip.placedIc.id
                                stateChanged = true
                                break
                            }
                        }
                    }
                }
            }

            // Determine if any net level changed
            val allNets = (oldNetLevels.keys + netLevels.keys)
            for (net in allNets) {
                val oldLvl = oldNetLevels[net] ?: ElectricalLevel.HIGH_Z
                val newLvl = netLevels[net] ?: ElectricalLevel.HIGH_Z
                if (oldLvl != newLvl) {
                    stateChanged = true
                    break
                }
            }
        }

        if (stateChanged && pass >= maxStabilizationPasses) {
            isOscillationClamped = true
            // Do not advance capacitor history for a non-converged mixed step.
        } else {
            commitCapacitors()
        }

        // Cache stable pin levels for subsequent step's edge detection
        for (chip in placedChips) {
            val stablePins = mutableMapOf<Int, ElectricalLevel>()
            for (pinNum in 1..chip.model.pinCount) {
                val sock = chip.getPinSocket(pinNum)
                val net = dsu.find(sock)
                stablePins[pinNum] = netLevels[net] ?: ElectricalLevel.HIGH_Z
            }
            stablePinLevelsLastStep[chip.placedIc.id] = stablePins
        }

        // 3. Update LEDs
        for (i in 0..7) {
            val ledSocket = AD200Topology.TERM_LED0 + i
            val net = dsu.find(ledSocket)
            val lvl = netLevels[net] ?: ElectricalLevel.LOW
            val active = (lvl == ElectricalLevel.HIGH)
            ledValues[i] = active
            ledPovDutyCycles[i] = if (active) 1.0f else 0.0f
        }

        // 4. Update 7-segment displays
        seg7Digits[0] = decodeBCD(
            AD200Topology.TERM_SEG_A_BCD_A,
            AD200Topology.TERM_SEG_A_BCD_B,
            AD200Topology.TERM_SEG_A_BCD_C,
            AD200Topology.TERM_SEG_A_BCD_D
        )
        seg7Digits[1] = decodeBCD(
            AD200Topology.TERM_SEG_B_BCD_A,
            AD200Topology.TERM_SEG_B_BCD_B,
            AD200Topology.TERM_SEG_B_BCD_C,
            AD200Topology.TERM_SEG_B_BCD_D
        )

        // 5. Sample Oscilloscope Probes
        probe1Socket?.let { sock ->
            val lvl = getSocketLevel(sock)
            scopeCh1.sample(voltageBetween(sock, AD200Topology.TERM_POWER_GND)?.toFloat() ?: if (lvl == ElectricalLevel.HIGH) 5.0f else 0.0f)
        }
        probe2Socket?.let { sock ->
            val lvl = getSocketLevel(sock)
            scopeCh2.sample(voltageBetween(sock, AD200Topology.TERM_POWER_GND)?.toFloat() ?: if (lvl == ElectricalLevel.HIGH) 5.0f else 0.0f)
        }
    }

    /** Differential voltage; null for unknown, disconnected or unsolved nets. */
    fun voltageBetween(a: Int, b: Int): Double? {
        require(a in 0 until AD200Topology.TOTAL_NETLIST_NODES && b in 0 until AD200Topology.TOTAL_NETLIST_NODES)
        val x = dsu.find(a)
        val y = dsu.find(b)
        if (x == y) return 0.0
        return dcResult.voltageBetween(x, y)
    }

    /** Educational nominal limits, not component-specific damage prediction. */
    fun overloadWarnings(): List<String> = passives.mapNotNull { p ->
        val i = kotlin.math.abs(dcResult.currents[p.id] ?: return@mapNotNull null)
        val v = voltageBetween(p.socketA, p.socketB)
        when {
            p is PassiveComponent.Led && i > 0.020 -> "LED ${p.id.take(8)}: current exceeds 20 mA"
            p is PassiveComponent.Diode && i > 0.100 -> "Diode ${p.id.take(8)}: current exceeds 100 mA"
            p is PassiveComponent.Resistor && v != null && i * kotlin.math.abs(v) > 0.25 -> "Resistor ${p.id.take(8)}: power exceeds 0.25 W"
            p is PassiveComponent.Battery && i > 0.5 -> "Battery ${p.id.take(8)}: current exceeds 0.5 A"
            else -> null
        }
    }

    fun getSocketLevel(socket: Int): ElectricalLevel {
        val root = dsu.find(socket)
        return netLevels[root] ?: ElectricalLevel.HIGH_Z
    }

    private fun resolveNets(driverLevels: Map<Int, ElectricalLevel>) {
        netLevels.clear()
        val netHighs = mutableMapOf<Int, Int>()
        val netLows = mutableMapOf<Int, Int>()

        for ((sock, lvl) in driverLevels) {
            val root = dsu.find(sock)
            when (lvl) {
                ElectricalLevel.HIGH -> netHighs[root] = (netHighs[root] ?: 0) + 1
                ElectricalLevel.LOW -> netLows[root] = (netLows[root] ?: 0) + 1
                else -> {}
            }
        }

        val allRoots = (netHighs.keys + netLows.keys)
        for (root in allRoots) {
            val h = netHighs[root] ?: 0
            val l = netLows[root] ?: 0
            if (h > 0 && l > 0) {
                contentionDetected = true
                netLevels[root] = ElectricalLevel.CONTENTION
            } else if (h > 0) {
                netLevels[root] = ElectricalLevel.HIGH
            } else if (l > 0) {
                netLevels[root] = ElectricalLevel.LOW
            } else {
                netLevels[root] = ElectricalLevel.HIGH_Z
            }
        }
    }

    private fun decodeBCD(pinA: Int, pinB: Int, pinC: Int, pinD: Int): Int {
        val a = if (getSocketLevel(pinA) == ElectricalLevel.HIGH) 1 else 0
        val b = if (getSocketLevel(pinB) == ElectricalLevel.HIGH) 2 else 0
        val c = if (getSocketLevel(pinC) == ElectricalLevel.HIGH) 4 else 0
        val d = if (getSocketLevel(pinD) == ElectricalLevel.HIGH) 8 else 0
        return a or b or c or d
    }
}
