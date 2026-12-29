package com.logiclabs.feature.breadboard.ui

import com.logiclabs.core.bridge.topology.AD200Topology
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.circuit.SimulationEngine
import com.logiclabs.core.data.persistence.ProjectLocalModel
import com.logiclabs.core.data.persistence.ProjectModelKey
import com.logiclabs.core.data.persistence.ProjectSettings
import com.logiclabs.core.bridge.model.PassiveComponent
import java.util.Locale

internal data class ComponentChoice(val kind: String, val value: String, val extra: String) {
    val hasWiper get() = kind == "Potentiometer"
    fun place(circuit: BreadboardCircuit, a: Int, b: Int, wiper: Int? = null) {
        when (kind) {
            "Resistor" -> circuit.addResistor(a, b, value.toLong())
            "Capacitor" -> circuit.addCapacitor(a, b, value.toLong())
            "LED" -> circuit.addLed(a, b, value.toDouble(), extra.toDouble())
            "Diode" -> circuit.addDiode(a, b, value.toDouble(), extra.toDouble())
            "Battery" -> circuit.addBattery(a, b, value.toDouble(), internalResistanceOhms = extra.toDouble())
            "Potentiometer" -> circuit.addPotentiometer(a, b, requireNotNull(wiper), value.toLong(), extra.toDouble())
            "Switch" -> circuit.addSwitch(a, b)
            else -> error("Unknown component")
        }
    }
}

private fun valueLabel(kind: String) = when (kind) {
    "Resistor", "Potentiometer" -> "Resistance (ohms)"
    "Capacitor" -> "Capacitance (pF)"
    "LED", "Diode" -> "Forward voltage (V)"
    else -> "Voltage (V)"
}
private fun extraLabel(kind: String): String? = when (kind) {
    "LED", "Diode" -> "Dynamic resistance (ohms)"
    "Battery" -> "Internal resistance (ohms)"
    "Potentiometer" -> "Wiper position (0–1, A to B)"
    else -> null
}
private fun fmt(value: Double?, unit: String) =
    value?.let { String.format(Locale.ROOT, "%.5g %s", it, unit) } ?: "—"

@Composable
internal fun ComponentPanel(circuit: BreadboardCircuit, onChanged: () -> Unit, onDismiss: () -> Unit,
                            onPick: (ComponentChoice) -> Unit, circuitVersion: Int, renderVersion: Int, simulationEngine: SimulationEngine?,
                            educationalEngine: SimulationEngine?, digitalEngine: SimulationEngine?,
                            localModels: List<ProjectLocalModel> = emptyList(),
                            modelBindings: Map<String, ProjectModelKey> = emptyMap(),
                            projectSettings: ProjectSettings = ProjectSettings()) {
    val analysisKey = remember(circuit, circuitVersion, renderVersion) {
        BoardAnalysisKey.capture(circuit, circuitVersion,
            localModels.map { CircuitLocalModel(it.id, it.version, it.source, it.content) },
            modelBindings.entries.associate { it.key to it.value.id },
            projectSettings)
    }
    var showSpice by remember { mutableStateOf(false) }
    var snapshotEngine by remember { mutableStateOf<SimulationEngine?>(null) }
    snapshotEngine?.let { engine ->
        SnapshotAnalysisDialog(circuit, engine, analysisKey, localModels, modelBindings) { snapshotEngine = null }
        return
    }
    if (showSpice && simulationEngine != null) {
        SpiceAnalysisDialog(circuit, simulationEngine, analysisKey, localModels, modelBindings) { showSpice = false }
        return
    }
    var kind by remember { mutableStateOf("Resistor") }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var wiper by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("1000") }
    var extra by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<PassiveComponent?>(null) }
    var revision by remember { mutableStateOf(0) }
    var meterA by remember { mutableStateOf("") }
    var meterB by remember { mutableStateOf("") }
    val parts = remember(revision, renderVersion) { circuit.passives.toList() }
    editing?.let { part ->
        val type = if (part is PassiveComponent.Led) "LED" else part.javaClass.simpleName
        var x by remember(part) { mutableStateOf(part.socketA.toString()) }
        var y by remember(part) { mutableStateOf(part.socketB.toString()) }
        var w by remember(part) { mutableStateOf((part as? PassiveComponent.Potentiometer)?.wiperSocket?.toString() ?: "") }
        var v by remember(part) { mutableStateOf(when (part) {
            is PassiveComponent.Resistor -> part.resistanceOhms.toString()
            is PassiveComponent.Capacitor -> part.capacitancePicoFarads.toString()
            is PassiveComponent.Led -> part.forwardVoltage.toString()
            is PassiveComponent.Diode -> part.forwardVoltage.toString()
            is PassiveComponent.Battery -> part.voltage.toString()
            is PassiveComponent.Potentiometer -> part.resistanceOhms.toString()
            is PassiveComponent.Switch -> ""
        }) }
        var e by remember(part) { mutableStateOf(when (part) {
            is PassiveComponent.Led -> part.dynamicResistanceOhms.toString()
            is PassiveComponent.Diode -> part.dynamicResistanceOhms.toString()
            is PassiveComponent.Battery -> part.internalResistanceOhms.toString()
            is PassiveComponent.Potentiometer -> part.position.toString()
            else -> ""
        }) }
        var editError by remember(part) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Edit component") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(x, { x = it }, label = { Text("Socket A") })
                OutlinedTextField(y, { y = it }, label = { Text("Socket B") })
                if (part is PassiveComponent.Potentiometer) OutlinedTextField(w, { w = it }, label = { Text("Wiper socket") })
                if (part !is PassiveComponent.Switch) OutlinedTextField(v, { v = it }, label = { Text(valueLabel(type)) })
                extraLabel(type)?.let { label -> OutlinedTextField(e, { e = it }, label = { Text(label) }) }
                if (editError.isNotEmpty()) Text(editError, color = MaterialTheme.colorScheme.error)
            } },
            confirmButton = { TextButton(onClick = {
                try {
                    val first = x.toInt()
                    val second = y.toInt()
                    val updated = when (part) {
                        is PassiveComponent.Resistor -> part.copy(socketA = first, socketB = second, resistanceOhms = v.toLong())
                        is PassiveComponent.Capacitor -> part.copy(socketA = first, socketB = second, capacitancePicoFarads = v.toLong())
                        is PassiveComponent.Led -> part.copy(socketA = first, socketB = second, forwardVoltage = v.toDouble(), dynamicResistanceOhms = e.toDouble())
                        is PassiveComponent.Diode -> part.copy(socketA = first, socketB = second, forwardVoltage = v.toDouble(), dynamicResistanceOhms = e.toDouble())
                        is PassiveComponent.Battery -> part.copy(socketA = first, socketB = second, voltage = v.toDouble(), internalResistanceOhms = e.toDouble())
                        is PassiveComponent.Potentiometer -> part.copy(socketA = first, socketB = second, wiperSocket = w.toInt(), resistanceOhms = v.toLong(), position = e.toDouble())
                        is PassiveComponent.Switch -> part.copy(socketA = first, socketB = second)
                    }
                    check(circuit.updatePassive(updated))
                    revision++
                    onChanged()
                    editing = null
                } catch (ex: Exception) { editError = ex.message ?: "Invalid component" }
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Electronics components") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (type in listOf("Resistor", "Capacitor", "LED", "Diode", "Battery", "Switch", "Potentiometer")) {
                    Row {
                        RadioButton(selected = kind == type, onClick = {
                            kind = type
                            value = when (type) {
                                "Resistor" -> "1000"
                                "Capacitor" -> "100000"
                                "LED" -> "2.0"
                                "Diode" -> "0.7"
                                "Battery" -> "5.0"
                                "Potentiometer" -> "10000"
                                else -> ""
                            }
                            extra = when(type) {
                                "LED" -> "20"
                                "Diode" -> "2"
                                "Battery" -> "0"
                                "Potentiometer" -> "0.5"
                                else -> ""
                            }
                        })
                        Text(type)
                    }
                }
                OutlinedTextField(a, { a = it }, label = { Text("Socket A (0–1895)") }, singleLine = true)
                OutlinedTextField(b, { b = it }, label = { Text("Socket B (0–1895)") }, singleLine = true)
                if (kind == "Potentiometer") OutlinedTextField(wiper, { wiper = it }, label = { Text("Wiper socket (0–1895)") })
                if (kind != "Switch") OutlinedTextField(value, { value = it }, label = { Text(valueLabel(kind)) }, singleLine = true)
                extraLabel(kind)?.let { label -> OutlinedTextField(extra, { extra = it }, label = { Text(label) }, singleLine = true) }
                TextButton(onClick = { onPick(ComponentChoice(kind, value, extra)) }) { Text("Place on board") }
                Button(onClick = {
                    try {
                        ComponentChoice(kind, value, extra).place(circuit, a.toInt(), b.toInt(),
                            if (kind == "Potentiometer") wiper.toInt() else null)
                        circuit.step()
                        revision++
                        error = ""
                        onChanged()
                    } catch (ex: IllegalArgumentException) {
                        error = ex.message ?: "Invalid component parameters"
                    }
                }) { Text("Place component") }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                HorizontalDivider()
                TextButton(enabled = simulationEngine != null, onClick = { showSpice = true }) { Text("Run SPICE analysis") }
                TextButton(enabled = educationalEngine != null, onClick = { snapshotEngine = educationalEngine }) { Text("Educational transient") }
                TextButton(enabled = digitalEngine != null, onClick = { snapshotEngine = digitalEngine }) { Text("Digital steps") }
                Text("Voltmeter (A − B)", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(meterA, { meterA = it }, label = { Text("Red probe socket (0–2047)") })
                OutlinedTextField(meterB, { meterB = it }, label = { Text("Black probe socket (0–2047)") })
                val ma = meterA.toIntOrNull()
                val mb = meterB.toIntOrNull()
                val measurement = if (ma != null && mb != null && ma in 0 until AD200Topology.TOTAL_NETLIST_NODES && mb in 0 until AD200Topology.TOTAL_NETLIST_NODES)
                    circuit.voltageBetween(ma, mb) else null
                Text(fmt(measurement, "V"))
                TextButton(onClick = { circuit.step(); revision++; onChanged() }) { Text("Refresh readings") }
                circuit.dcResult.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                for (warning in circuit.overloadWarnings()) Text(warning, color = MaterialTheme.colorScheme.error)
                for (part in parts) {
                    HorizontalDivider()
                    val w = if (part is PassiveComponent.Potentiometer) " · W: ${part.wiperSocket}" else ""
                    Text("${part.javaClass.simpleName}: ${part.socketA} – ${part.socketB}$w")
                    val volts = circuit.voltageBetween(part.socketA, part.socketB)
                    val amps = circuit.dcResult.currents[part.id]
                    Text("${fmt(volts, "V")} · ${fmt(amps?.times(1000), "mA")} (A → B)")
                    if (part is PassiveComponent.Potentiometer)
                        Text("Wiper: ${fmt(circuit.dcResult.wiperCurrents[part.id]?.times(1000), "mA")}")
                    Row {
                        TextButton(onClick = { editing = part }) { Text("Edit") }
                        TextButton(onClick = {
                            circuit.rotatePassive(part.id)
                            revision++
                            onChanged()
                        }) { Text("Rotate") }
                        if (part is PassiveComponent.Switch) TextButton(onClick = {
                            circuit.setSwitchClosed(part.id, !part.closed)
                            revision++
                            onChanged()
                        }) { Text(if (part.closed) "Open" else "Close") }
                        TextButton(onClick = {
                            circuit.removePassive(part.id)
                            circuit.step()
                            revision++
                            onChanged()
                        }) { Text("Remove") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}
