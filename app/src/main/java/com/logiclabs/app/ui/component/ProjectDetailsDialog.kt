package com.logiclabs.app.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.logiclabs.core.circuit.AnalysisRequest
import com.logiclabs.core.circuit.EngineeringUnits
import com.logiclabs.core.circuit.SweepScale
import com.logiclabs.core.data.persistence.ProjectLocalModel
import com.logiclabs.core.data.persistence.ProjectModelKey
import com.logiclabs.core.data.persistence.ProjectModelProjection
import com.logiclabs.core.data.persistence.ProjectPersistence
import com.logiclabs.core.data.persistence.ProjectScopeChannels
import com.logiclabs.core.data.persistence.ProjectScopeSettings
import com.logiclabs.core.data.persistence.ProjectSettings
import com.logiclabs.core.data.persistence.SerializedProject

/** Edits persisted project metadata, typed settings, local model text and bindings. */
@Composable
internal fun ProjectDetailsDialog(
    initial: SerializedProject,
    componentIds: List<String>,
    onConfirm: (SerializedProject) -> Unit,
    onDismiss: () -> Unit
) {
    val initialAnalysis = initial.settings.analysis
    val initialScope = initial.settings.scope
    var title by remember { mutableStateOf(initial.title) }
    var description by remember { mutableStateOf(initial.description) }
    var analysisKind by remember {
        mutableStateOf(when (initialAnalysis) {
            null -> "None"
            AnalysisRequest.OperatingPoint -> "Operating point"
            is AnalysisRequest.DigitalSteps -> "Digital steps"
            is AnalysisRequest.Transient -> "Transient"
            is AnalysisRequest.AcSweep -> "AC sweep"
            is AnalysisRequest.DcSweep -> "DC sweep"
        })
    }
    var ticks by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.DigitalSteps)?.ticks?.toString() ?: "10") }
    var transStep by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.Transient)?.step?.toString() ?: "0.001") }
    var transStop by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.Transient)?.stop?.toString() ?: "1.0") }
    var transMaxStep by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.Transient)?.maxStep?.toString() ?: "0.001") }
    var useInitialConditions by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.Transient)?.useInitialConditions ?: true) }
    var acScale by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.AcSweep)?.scale ?: SweepScale.DECADE) }
    var acPoints by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.AcSweep)?.points?.toString() ?: "20") }
    var acStart by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.AcSweep)?.startHz?.toString() ?: "1.0") }
    var acStop by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.AcSweep)?.stopHz?.toString() ?: "1000.0") }
    var dcSource by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.DcSweep)?.sourceId ?: "") }
    var dcStart by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.DcSweep)?.start?.toString() ?: "0.0") }
    var dcStop by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.DcSweep)?.stop?.toString() ?: "5.0") }
    var dcStep by remember { mutableStateOf((initialAnalysis as? AnalysisRequest.DcSweep)?.step?.toString() ?: "0.1") }
    var scopeEnabled by remember { mutableStateOf(initialScope != null) }
    var timePerDivision by remember { mutableStateOf((initialScope?.timePerDivisionMs ?: 10.0).toString()) }
    var voltsPerDivision by remember { mutableStateOf((initialScope?.voltsPerDivision ?: 5.0).toString()) }
    var scopeChannels by remember { mutableStateOf(initialScope?.channels ?: ProjectScopeChannels.DUAL) }
    var probe1 by remember { mutableStateOf(initialScope?.probe1Socket?.toString() ?: "") }
    var probe2 by remember { mutableStateOf(initialScope?.probe2Socket?.toString() ?: "") }
    var acquisitionInterval by remember { mutableStateOf((initialScope?.acquisitionIntervalMs ?: 1.0).toString()) }
    var models by remember { mutableStateOf(initial.localModels) }
    var bindings by remember { mutableStateOf(initial.modelBindings) }
    var modelId by remember { mutableStateOf("") }
    var modelVersion by remember { mutableStateOf("1") }
    var modelSource by remember { mutableStateOf("") }
    var modelContent by remember { mutableStateOf("") }
    var bindComponent by remember { mutableStateOf(componentIds.firstOrNull() ?: "") }
    var bindModelId by remember { mutableStateOf("") }
    var bindModelVersion by remember { mutableStateOf("1") }
    var status by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    fun number(label: String, text: String): Double = try {
        EngineeringUnits.parse(text)
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("$label: ${e.message}")
    }

    fun integer(label: String, text: String): Int =
        text.trim().toIntOrNull() ?: throw IllegalArgumentException("$label must be a whole number")

    fun optionalSocket(label: String, text: String): Int? =
        if (text.isBlank()) null else integer(label, text)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Project details") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Project metadata", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Title") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Description") }
                )

                HorizontalDivider()
                Text("Saved analysis settings", style = MaterialTheme.typography.titleSmall)
                for (kind in listOf("None", "Operating point", "Digital steps", "Transient", "AC sweep", "DC sweep")) {
                    FilterChip(
                        selected = analysisKind == kind,
                        onClick = { analysisKind = kind; status = null },
                        label = { Text(kind) }
                    )
                }
                when (analysisKind) {
                    "Digital steps" -> OutlinedTextField(ticks, { ticks = it }, label = { Text("Evaluations (1–1000)") })
                    "Transient" -> {
                        OutlinedTextField(transStop, { transStop = it }, label = { Text("Stop time (s)") })
                        OutlinedTextField(transStep, { transStep = it }, label = { Text("Output step (s)") })
                        OutlinedTextField(transMaxStep, { transMaxStep = it }, label = { Text("Maximum internal step (s)") })
                        Row {
                            Checkbox(useInitialConditions, { useInitialConditions = it })
                            Text("Use initial conditions", modifier = Modifier.fillMaxWidth())
                        }
                    }
                    "AC sweep" -> {
                        for (scale in SweepScale.entries) {
                            FilterChip(selected = acScale == scale, onClick = { acScale = scale },
                                label = { Text(scale.name.lowercase()) })
                        }
                        OutlinedTextField(acPoints, { acPoints = it }, label = { Text("Points per sweep unit") })
                        OutlinedTextField(acStart, { acStart = it }, label = { Text("Start frequency (Hz)") })
                        OutlinedTextField(acStop, { acStop = it }, label = { Text("Stop frequency (Hz)") })
                    }
                    "DC sweep" -> {
                        OutlinedTextField(dcSource, { dcSource = it }, label = { Text("Sweep source ID") })
                        OutlinedTextField(dcStart, { dcStart = it }, label = { Text("Start value (SI)") })
                        OutlinedTextField(dcStop, { dcStop = it }, label = { Text("Stop value (SI)") })
                        OutlinedTextField(dcStep, { dcStep = it }, label = { Text("Step value (SI)") })
                    }
                }

                HorizontalDivider()
                Text("Saved oscilloscope settings", style = MaterialTheme.typography.titleSmall)
                Row {
                    Checkbox(scopeEnabled, { scopeEnabled = it })
                    Text("Store scope front-panel settings", modifier = Modifier.fillMaxWidth())
                }
                if (scopeEnabled) {
                    OutlinedTextField(timePerDivision, { timePerDivision = it }, label = { Text("Time/div (ms)") })
                    OutlinedTextField(voltsPerDivision, { voltsPerDivision = it }, label = { Text("Volts/div (V)") })
                    for (channel in ProjectScopeChannels.entries) {
                        FilterChip(selected = scopeChannels == channel, onClick = { scopeChannels = channel },
                            label = { Text(channel.name) })
                    }
                    OutlinedTextField(probe1, { probe1 = it }, label = { Text("Probe 1 socket (blank = none)") })
                    OutlinedTextField(probe2, { probe2 = it }, label = { Text("Probe 2 socket (blank = none)") })
                    OutlinedTextField(acquisitionInterval, { acquisitionInterval = it }, label = { Text("Acquisition interval (ms)") })
                }

                HorizontalDivider()
                Text("Local models", style = MaterialTheme.typography.titleSmall)
                Text("Stored model text is untrusted until validated. Available components: ${componentIds.joinToString().ifBlank { "none" }}",
                    style = MaterialTheme.typography.bodySmall)
                for (model in models) {
                    Row {
                        Text("${model.id} v${model.version} · ${model.source}", modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            val key = ProjectModelKey(model.id, model.version)
                            models = models.filterNot { it.id == model.id && it.version == model.version }
                            bindings = bindings.filterValues { it != key }
                            status = "Removed ${model.id} v${model.version}"
                            isError = false
                        }) { Text("Remove") }
                    }
                }
                OutlinedTextField(modelId, { modelId = it }, label = { Text("Model ID") })
                OutlinedTextField(modelVersion, { modelVersion = it }, label = { Text("Model version") })
                OutlinedTextField(modelSource, { modelSource = it }, label = { Text("Provenance / source") })
                OutlinedTextField(modelContent, { modelContent = it }, label = { Text("Restricted .model declaration") })
                TextButton(onClick = {
                    try {
                        val id = modelId.trim()
                        val version = integer("Model version", modelVersion)
                        val source = modelSource.trim()
                        require(id.isNotBlank() && version > 0 && source.isNotBlank()) {
                            "Model ID, positive version and source are required"
                        }
                        val replaced = ProjectLocalModel(id, version, source, modelContent)
                        models = (models.filterNot { it.id == id && it.version == version } + replaced)
                            .sortedWith(compareBy({ it.id }, { it.version }))
                        status = "Staged $id v$version"
                        isError = false
                    } catch (e: IllegalArgumentException) {
                        status = e.message ?: "Invalid model"
                        isError = true
                    }
                }) { Text("Add or replace model") }
                TextButton(onClick = {
                    try {
                        val validated = ProjectModelProjection.validate(models, bindings)
                        status = "Validated ${validated.size} local model(s)"
                        isError = false
                    } catch (e: IllegalArgumentException) {
                        status = e.message ?: "Model validation failed"
                        isError = true
                    }
                }) { Text("Validate model text") }

                HorizontalDivider()
                Text("Component model bindings", style = MaterialTheme.typography.titleSmall)
                for ((component, key) in bindings.toSortedMap()) {
                    Row {
                        Text("$component → ${key.id} v${key.version}", modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            bindings = bindings - component
                            status = "Unbound $component"
                            isError = false
                        }) { Text("Remove") }
                    }
                }
                OutlinedTextField(bindComponent, { bindComponent = it }, label = { Text("Component ID") })
                OutlinedTextField(bindModelId, { bindModelId = it }, label = { Text("Model ID") })
                OutlinedTextField(bindModelVersion, { bindModelVersion = it }, label = { Text("Model version") })
                TextButton(onClick = {
                    try {
                        val component = bindComponent.trim()
                        require(component in componentIds) { "Unknown component ID: $component" }
                        val version = integer("Binding model version", bindModelVersion)
                        val key = ProjectModelKey(bindModelId.trim(), version)
                        require(models.any { it.id == key.id && it.version == key.version }) {
                            "Unknown local model: ${key.id} v$version"
                        }
                        bindings = bindings + (component to key)
                        status = "Bound $component to ${key.id} v$version"
                        isError = false
                    } catch (e: IllegalArgumentException) {
                        status = e.message ?: "Invalid binding"
                        isError = true
                    }
                }) { Text("Bind model") }

                status?.let { Text(it, color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                Text("Changes apply to the active draft and the next project save.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    val analysis: AnalysisRequest? = when (analysisKind) {
                        "None" -> null
                        "Operating point" -> AnalysisRequest.OperatingPoint
                        "Digital steps" -> AnalysisRequest.DigitalSteps(integer("Digital steps", ticks))
                        "Transient" -> AnalysisRequest.Transient(
                            number("Transient step", transStep), number("Transient stop", transStop),
                            number("Transient max step", transMaxStep), useInitialConditions
                        )
                        "AC sweep" -> AnalysisRequest.AcSweep(
                            acScale, integer("AC points", acPoints),
                            number("AC start", acStart), number("AC stop", acStop)
                        )
                        "DC sweep" -> AnalysisRequest.DcSweep(
                            dcSource.trim(), number("DC start", dcStart), number("DC stop", dcStop),
                            number("DC step", dcStep)
                        )
                        else -> throw IllegalArgumentException("Unknown analysis kind")
                    }
                    val scope = if (!scopeEnabled) null else ProjectScopeSettings(
                        number("Time/div", timePerDivision), number("Volts/div", voltsPerDivision),
                        scopeChannels, optionalSocket("Probe 1 socket", probe1),
                        optionalSocket("Probe 2 socket", probe2), number("Acquisition interval", acquisitionInterval)
                    )
                    require(title.isNotBlank()) { "Project title is required" }
                    val updated = initial.copy(
                        title = title.trim(),
                        description = description,
                        settings = ProjectSettings(analysis, scope),
                        localModels = models,
                        modelBindings = bindings
                    )
                    ProjectPersistence.validate(updated)
                    onConfirm(updated)
                } catch (e: IllegalArgumentException) {
                    status = e.message ?: "Invalid project details"
                    isError = true
                }
            }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
