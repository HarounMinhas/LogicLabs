package com.logiclabs.feature.breadboard.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.bridge.model.SimulationMode
import com.logiclabs.core.bridge.topology.AD200Topology
import com.logiclabs.core.circuit.*
import com.logiclabs.core.data.persistence.LegacyProjectMigration
import com.logiclabs.core.data.persistence.ProjectLocalModel
import com.logiclabs.core.data.persistence.ProjectModelKey
import com.logiclabs.core.data.persistence.ProjectPersistence
import kotlinx.coroutines.*

/** Runs an explicitly selected engine against a fresh snapshot, never the live bench. */
@Composable
internal fun SnapshotAnalysisDialog(board: BreadboardCircuit, engine: SimulationEngine, analysisKey: BoardAnalysisKey,
    localModels: List<ProjectLocalModel> = emptyList(), modelBindings: Map<String, ProjectModelKey> = emptyMap(), onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val controller = remember(scope, engine) { SimulationController(scope, listOf(engine)) }
    val debouncer = remember(scope) { SnapshotDebouncer(scope) }
    DisposableEffect(controller) {
        onDispose {
            debouncer.cancel()
            controller.requestClose()
            CoroutineScope(Dispatchers.Default).launch { controller.close() }
        }
    }
    val engineState = readEngineUiState(engine)
    val digital = AnalysisKind.DIGITAL_STEPS in (engineState.capabilities?.analyses ?: emptySet())
    val status by controller.status.collectAsState()
    var count by remember { mutableStateOf(if (digital) "10" else "100") }
    var step by remember { mutableStateOf("0.001") }
    var preparing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showResult by remember { mutableStateOf(false) }
    val running = preparing || status == SimulationStatus.Running
    var selected by remember { mutableStateOf<String?>(null) }
    var resultVersion by remember { mutableStateOf<BoardAnalysisKey?>(null) }
    var runJob by remember { mutableStateOf<Job?>(null) }
    val currentVersion by rememberUpdatedState(analysisKey)
    var autoRun by remember { mutableStateOf(false) }
    var runGeneration by remember { mutableLongStateOf(0L) }
    StopAnalysisOnBackground {
        autoRun = false
        stopAnalysis(controller, runJob) { debouncer.cancel() }
        showResult = false
        error = null
        resultVersion = null
    }
    LaunchedEffect(analysisKey) {
        if (invalidateObsoleteBoardAnalysis(resultVersion, analysisKey, controller) { runJob?.cancel() }) {
            showResult = false
            error = null
            selected = null
            resultVersion = null
        }
    }
    fun startSnapshot() {
        val generation = ++runGeneration
        runJob?.cancel()
        controller.requestInvalidation()
        error = null
        selected = null
        resultVersion = analysisKey
        val requestedVersion = analysisKey
        runJob = scope.launch {
            preparing = true
            try {
                controller.invalidate()
                currentCoroutineContext().ensureActive()
                showResult = true
                val n = count.toIntOrNull() ?: throw IllegalArgumentException("Enter a whole number of steps")
                require(n >= 1) { "Steps must be positive" }
                if (n > 1000) throw AnalysisLimitException("At most 1000 steps are supported")
                val request = if (digital) AnalysisRequest.DigitalSteps(n) else {
                    val dt = step.toDoubleOrNull() ?: throw IllegalArgumentException("Enter a step in seconds")
                    require(dt.isFinite() && dt > 0 && (dt * n).isFinite()) { "Step must be finite and positive" }
                    AnalysisRequest.Transient(dt, dt * n, dt, true)
                }
                val componentIds = board.placedChips.map { it.placedIc.id }.toSet() + board.passives.map { it.id }.toSet()
                if (modelBindings.keys.any { it in componentIds }) throw UnsupportedSnapshotException(
                    "Bound local models require SPICE analysis"
                )
                val clockSockets = setOf(AD200Topology.TERM_CLK, AD200Topology.TERM_CLK_INV)
                val clockConnected = board.wires.any { it.startSocket in clockSockets || it.endSocket in clockSockets }
                validateSnapshotInputs(board.pulserAPressed, board.pulserBPressed,
                    snapshotClockUnsupported(clockConnected, board.clockRunning, board.clockFrequencyHz, board.clockState), board.simulationMode)
                val snapshot = ProjectPersistence.serialize(board)
                val model = withContext(Dispatchers.Default) { LegacyProjectMigration.migrate(snapshot) }
                if (currentVersion != requestedVersion) return@launch
                if (!controller.start(model, request, engine) && controller.status.value !is SimulationStatus.Finished)
                    error = "Unable to start analysis"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = preparationFailure(e).displayMessage() }
            finally { if (generation == runGeneration) preparing = false }
        }
    }
    LaunchedEffect(autoRun, analysisKey, count, step, engineState.available) {
        if (autoRun && engineState.available) debouncer.schedule { startSnapshot() }
        else debouncer.cancel()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (digital) "Digital snapshot" else "Educational transient snapshot") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (digital) "Fresh unstepped board; evaluations have no physical duration. Running clocks and analog parts are unsupported."
                     else "Fresh unstepped board; fixed-step approximation with uncharged capacitors and no DC bias. Digital ICs are unsupported.")
                engineState.failure?.let { Text(it.displayMessage(), color = MaterialTheme.colorScheme.error) }
                OutlinedTextField(count, { count = it; controller.requestInvalidation(); showResult = false; error = null }, label = { Text(if (digital) "Evaluations (1–1000)" else "Steps (1–1000)") }, enabled = !running)
                if (!digital) OutlinedTextField(step, { step = it; controller.requestInvalidation(); showResult = false; error = null }, label = { Text("Step (seconds)") }, enabled = !running)
                Row {
                    Checkbox(checked = autoRun, onCheckedChange = { autoRun = it })
                    Text("Automatically rerun after changes", modifier = Modifier.padding(top = 12.dp))
                }
                if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (resultVersion == analysisKey) error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (showResult && resultVersion == analysisKey) when (val current = status) {
                    is SimulationStatus.Finished -> when (val result = current.result) {
                        is SimulationResult.Failure -> Text(result.displayMessage(), color = MaterialTheme.colorScheme.error)
                        is SimulationResult.Success -> {
                            result.diagnostics.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                            val vector = result.vectors.firstOrNull { it.name == selected } ?: result.vectors.firstOrNull()
                            var expanded by remember { mutableStateOf(false) }
                            if (vector != null && vector.real.isNotEmpty()) {
                                Box {
                                    TextButton(onClick = { expanded = true }) { Text(vector.name) }
                                    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                                        result.vectors.forEach { signal ->
                                            DropdownMenuItem(text = { Text(signal.name) }, onClick = { selected = signal.name; expanded = false })
                                        }
                                    }
                                }
                                Text("${vector.real.size} samples · last ${vector.real.last()}")
                            }
                        }
                    }
                    else -> Unit
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !running && engineState.available, onClick = {
                debouncer.cancel()
                startSnapshot()
            }) { Text("Run") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

/** These live bench states are not encoded in the legacy project snapshot. */
internal fun validateSnapshotInputs(pulserA: Boolean, pulserB: Boolean, clockUnsupported: Boolean, mode: SimulationMode) {
    if (pulserA || pulserB) throw UnsupportedSnapshotException(
        "Release the momentary pulsers before running a snapshot"
    )
    if (clockUnsupported) throw UnsupportedSnapshotException(
        "Snapshots cannot reproduce a running or high clock output; stop it low first"
    )
    if (mode != SimulationMode.IDEAL) throw UnsupportedSnapshotException(
        "Snapshots currently require ideal simulation mode"
    )
}

internal fun snapshotClockUnsupported(connected: Boolean, running: Boolean, frequency: Double, high: Boolean): Boolean =
    connected && (high || (running && frequency > 0.0))
