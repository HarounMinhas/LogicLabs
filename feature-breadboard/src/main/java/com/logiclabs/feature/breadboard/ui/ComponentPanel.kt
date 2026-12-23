package com.logiclabs.feature.breadboard.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.bridge.model.PassiveComponent

@Composable
internal fun ComponentPanel(circuit: BreadboardCircuit, onChanged: () -> Unit, onDismiss: () -> Unit, onPick: (String, String) -> Unit) {
    var kind by remember { mutableStateOf("Resistor") }
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("1000") }
    var error by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<PassiveComponent?>(null) }
    var revision by remember { mutableStateOf(0) }
    val parts = remember(revision) { circuit.passives.toList() }
    editing?.let { part ->
        var x by remember(part) { mutableStateOf(part.socketA.toString()) }
        var y by remember(part) { mutableStateOf(part.socketB.toString()) }
        var v by remember(part) { mutableStateOf(when (part) {
            is PassiveComponent.Resistor -> part.resistanceOhms.toString()
            is PassiveComponent.Capacitor -> part.capacitancePicoFarads.toString()
            is PassiveComponent.Led -> part.forwardVoltage.toString()
            is PassiveComponent.Battery -> part.voltage.toString()
            else -> ""
        }) }
        var editError by remember(part) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Edit component") },
            text = { Column {
                OutlinedTextField(x, { x = it }, label = { Text("Socket A") })
                OutlinedTextField(y, { y = it }, label = { Text("Socket B") })
                if (part !is PassiveComponent.Switch) OutlinedTextField(v, { v = it }, label = {
                    Text(when (part) {
                        is PassiveComponent.Resistor -> "Resistance (ohms)"
                        is PassiveComponent.Capacitor -> "Capacitance (pF)"
                        else -> "Voltage (V)"
                    })
                })
                if (editError.isNotEmpty()) Text(editError)
            } },
            confirmButton = { TextButton(onClick = {
                try {
                    val first = x.toInt()
                    val second = y.toInt()
                    val updated = when (part) {
                        is PassiveComponent.Resistor -> part.copy(socketA = first, socketB = second, resistanceOhms = v.toLong())
                        is PassiveComponent.Capacitor -> part.copy(socketA = first, socketB = second, capacitancePicoFarads = v.toLong())
                        is PassiveComponent.Led -> part.copy(socketA = first, socketB = second, forwardVoltage = v.toDouble())
                        is PassiveComponent.Battery -> part.copy(socketA = first, socketB = second, voltage = v.toDouble())
                        is PassiveComponent.Switch -> part.copy(socketA = first, socketB = second)
                    }
                    check(circuit.updatePassive(updated))
                    revision++
                    onChanged()
                    editing = null
                } catch (e: Exception) { editError = e.message ?: "Invalid component" }
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Electronics components") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (type in listOf("Resistor", "Capacitor", "LED", "Battery", "Switch")) {
                    Row {
                        RadioButton(selected = kind == type, onClick = {
                            kind = type
                            value = when (type) {
                                "Resistor" -> "1000"
                                "Capacitor" -> "100000"
                                "LED" -> "2.0"
                                "Battery" -> "5.0"
                                else -> ""
                            }
                        })
                        Text(type)
                    }
                }
                OutlinedTextField(a, { a = it }, label = { Text("Socket A (0–1895)") }, singleLine = true)
                OutlinedTextField(b, { b = it }, label = { Text("Socket B (0–1895)") }, singleLine = true)
                if (kind != "Switch") OutlinedTextField(value, { value = it }, label = {
                    Text(when (kind) {
                        "Resistor" -> "Resistance (ohms)"
                        "Capacitor" -> "Capacitance (pF)"
                        "LED" -> "Forward voltage (V)"
                        else -> "Voltage (V)"
                    })
                }, singleLine = true)
                TextButton(onClick = { onPick(kind, value) }) { Text("Place on board") }
                Button(onClick = {
                    try {
                        val first = a.toInt()
                        val second = b.toInt()
                        when (kind) {
                            "Resistor" -> circuit.addResistor(first, second, value.toLong())
                            "Capacitor" -> circuit.addCapacitor(first, second, value.toLong())
                            "LED" -> circuit.addLed(first, second, value.toDouble())
                            "Battery" -> circuit.addBattery(first, second, value.toDouble())
                            else -> circuit.addSwitch(first, second)
                        }
                        circuit.step()
                        revision++
                        error = ""
                        onChanged()
                    } catch (e: IllegalArgumentException) {
                        error = e.message ?: "Invalid component parameters"
                    }
                }) { Text("Place component") }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                for (part in parts) {
                    Text("${part.javaClass.simpleName}: ${part.socketA} – ${part.socketB}")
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
