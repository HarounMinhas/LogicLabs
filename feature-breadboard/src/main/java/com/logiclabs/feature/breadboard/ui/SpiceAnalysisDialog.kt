package com.logiclabs.feature.breadboard.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.logiclabs.core.bridge.circuit.BreadboardCircuit
import com.logiclabs.core.bridge.topology.AD200Topology
import com.logiclabs.core.circuit.*
import com.logiclabs.core.data.persistence.ProjectLocalModel
import com.logiclabs.core.data.persistence.ProjectModelKey
import com.logiclabs.core.data.persistence.ProjectModelProjection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.*

internal fun SimulationResult.Failure.displayMessage(): String {
    val title = when (kind) {
        FailureKind.NOT_AVAILABLE -> "Solver unavailable"
        FailureKind.NOT_SUPPORTED -> "Unsupported analysis"
        FailureKind.INVALID_INPUT -> "Invalid circuit or settings"
        FailureKind.CONVERGENCE -> "Solver did not converge"
        FailureKind.LIMIT -> "Resource limit reached"
        FailureKind.CANCELLED -> "Analysis cancelled"
        FailureKind.ENGINE_ERROR -> "Solver error"
    }
    return if (title == message) title else "$title — $message"
}

internal data class EngineUiState(
    val capabilities: SimulationCapabilities?,
    val available: Boolean,
    val failure: SimulationResult.Failure?
)

internal fun readEngineUiState(engine: SimulationEngine): EngineUiState = try {
    val capabilities = engine.capabilities
    val available = engine.isAvailable
    EngineUiState(capabilities, available, if (available) null else
        SimulationResult.Failure(FailureKind.NOT_AVAILABLE, "Selected solver is unavailable"))
} catch (e: CancellationException) {
    throw e
} catch (e: LinkageError) {
    EngineUiState(null, false, SimulationResult.Failure(FailureKind.ENGINE_ERROR, e.message ?: "Engine linkage failure"))
} catch (e: Exception) {
    EngineUiState(null, false, SimulationResult.Failure(FailureKind.ENGINE_ERROR, e.message ?: "Engine error"))
}

internal class AnalysisLimitException(message: String) : Exception(message)
internal class UnsupportedSnapshotException(message: String) : Exception(message)

internal fun preparationFailure(error: Exception): SimulationResult.Failure {
    if (error is CancellationException) throw error
    return SimulationResult.Failure(
        when (error) {
            is AnalysisLimitException -> FailureKind.LIMIT
            is UnsupportedSnapshotException -> FailureKind.NOT_SUPPORTED
            is IllegalArgumentException -> FailureKind.INVALID_INPUT
            else -> FailureKind.ENGINE_ERROR
        },
        error.message ?: if (error is IllegalArgumentException) "Invalid input" else "Unable to prepare analysis"
    )
}

internal fun analysisProgress(status: SimulationStatus, elapsedSeconds: Long) = when (status) {
    SimulationStatus.Idle -> "Preparing analysis"
    SimulationStatus.Running -> "Running analysis · $elapsedSeconds s elapsed"
    is SimulationStatus.Finished -> "Finishing analysis"
}

@Composable
internal fun SpiceAnalysisDialog(board: BreadboardCircuit, engine: SimulationEngine, analysisKey: BoardAnalysisKey,
    localModels: List<ProjectLocalModel> = emptyList(), modelBindings: Map<String, ProjectModelKey> = emptyMap(), onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val controller = remember(scope, engine) { SimulationController(scope, listOf(engine)) }
    DisposableEffect(controller) {
        onDispose {
            // Disposal cannot suspend and the composition scope is being cancelled.
            controller.requestClose()
            CoroutineScope(Dispatchers.Default).launch { controller.close() }
        }
    }
    var ground by remember { mutableStateOf(AD200Topology.TERM_POWER_GND.toString()) }
    var mode by remember { mutableStateOf(AnalysisKind.OPERATING_POINT) }
    var first by remember { mutableStateOf("0.001") }
    var last by remember { mutableStateOf("1") }
    var step by remember { mutableStateOf("0.001") }
    var maxStep by remember { mutableStateOf("0.001") }
    var useInitialConditions by remember { mutableStateOf(true) }
    var acScale by remember { mutableStateOf(SweepScale.DECADE) }
    var sourceRef by remember { mutableStateOf("") }
    var runJob by remember { mutableStateOf<Job?>(null) }
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var vectors by remember { mutableStateOf<List<SignalVector>>(emptyList()) }
    var diagnostics by remember { mutableStateOf<List<String>>(emptyList()) }
    var nodeNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var resultMode by remember { mutableStateOf(AnalysisKind.OPERATING_POINT) }
    var selected by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var showPhase by remember { mutableStateOf(false) }
    // Null identifies a separately imported netlist, which is independent of board edits.
    var resultVersion by remember { mutableStateOf<BoardAnalysisKey?>(null) }
    val engineState = readEngineUiState(engine)
    val modes = listOf(AnalysisKind.OPERATING_POINT, AnalysisKind.TRANSIENT, AnalysisKind.AC, AnalysisKind.DC_SWEEP)
        .filter { it in (engineState.capabilities?.analyses ?: emptySet()) }
    suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest): SimulationResult {
        val started = controller.start(circuit, request)
        if (!started) return (controller.status.value as? SimulationStatus.Finished)?.result
            ?: SimulationResult.Failure(FailureKind.NOT_AVAILABLE, "Analysis controller unavailable")
        return try {
            (controller.status.first { it is SimulationStatus.Finished } as SimulationStatus.Finished).result
        } finally {
            // The controller job belongs to the composition scope, not this request job.
            // Wait for cleanup even when the request was cancelled by Stop or dismissal.
            withContext(NonCancellable) { controller.invalidate() }
        }
    }
    fun label(kind: AnalysisKind) = when (kind) {
        AnalysisKind.OPERATING_POINT -> "Operating point"
        AnalysisKind.TRANSIENT -> "Transient"
        AnalysisKind.AC -> "AC sweep"
        AnalysisKind.DC_SWEEP -> "DC sweep"
        else -> kind.name
    }
    fun close() { runJob?.cancel(); onDismiss() }
    fun clearResults() {
        // Setting edits must synchronously clear controller state, like the snapshot dialog.
        controller.requestInvalidation()
        error = null
        vectors = emptyList()
        diagnostics = emptyList()
        selected = null
        nodeNames = emptyMap()
        exportMessage = null
    }
    LaunchedEffect(analysisKey) {
        if (invalidateObsoleteBoardAnalysis(resultVersion, analysisKey, controller) { runJob?.cancel() }) {
            clearResults()
        }
    }
    StopAnalysisOnBackground {
        stopAnalysis(controller, runJob)
        clearResults()
    }
    fun acceptResult(result: SimulationResult, kind: AnalysisKind, messages: List<String> = emptyList()) {
        when (result) {
            is SimulationResult.Success -> {
                nodeNames = result.nodeNames
                diagnostics = messages + result.diagnostics
                vectors = result.vectors
                selected = vectors.firstOrNull { it.name.startsWith("v(") }?.name
                resultMode = kind
            }
            is SimulationResult.Failure -> error = result.displayMessage()
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null && !running && (resultVersion == null || resultVersion == analysisKey) && vectors.isNotEmpty()) {
            val snapshot = vectors
            exporting = true
            exportMessage = null
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        requireNotNull(resolver.openOutputStream(uri, "wt")) { "Cannot write selected file" }
                            .bufferedWriter(Charsets.UTF_8).use { ResultCsv.write(snapshot, it) }
                    }
                    exportMessage = "CSV exported."
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { exportMessage = e.message ?: "CSV export failed" }
                finally { exporting = false }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !running && !exporting && engineState.available) {
            error = null; diagnostics = emptyList(); vectors = emptyList(); resultVersion = null; running = true
            runJob = scope.launch {
                try {
                    val imported = withContext(Dispatchers.IO) {
                        requireNotNull(resolver.openInputStream(uri)) { "Cannot read selected file" }
                            .use { RestrictedSpiceImport.read(it) }
                    }
                    acceptResult(analyze(imported.circuit, imported.analysis), imported.analysis.kind,
                        listOf("Imported netlist only; the breadboard project is unchanged."))
                } catch (e: CancellationException) {
                    error = if (readEngineUiState(engine).available) "Import or analysis cancelled" else "Native session requires process restart"
                    throw e
                }
                catch (e: Exception) { error = e.message ?: "Import failed" }
                finally { running = false }
            }
        }
    }
    AlertDialog(
        onDismissRequest = { close() },
        title = { Text("SPICE analysis") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                engineState.failure?.let { Text(it.displayMessage(), color = MaterialTheme.colorScheme.error) }
                OutlinedButton(enabled = engineState.available && !running && !exporting, onClick = {
                    importLauncher.launch(arrayOf("*/*"))
                }) { Text("Import and analyze local netlist") }
                Text("Restricted SPICE: R/C/L, DC/AC V/I, E/G, one analysis. Project-bound local models are validated; no includes or arbitrary files.",
                    style = MaterialTheme.typography.bodySmall)
                Text("Analog-only AD-200 circuits. Select an explicit reference socket; digital chips and unsupported console signals are rejected.")
                OutlinedTextField(ground, { ground = it; clearResults() }, label = { Text("Ground socket") }, singleLine = true, enabled = !running)
                for (kind in modes) Row {
                    RadioButton(mode == kind, onClick = {
                        mode = kind
                        clearResults()
                        when (kind) {
                            AnalysisKind.TRANSIENT -> { step = "1m"; maxStep = "1m"; last = "1" }
                            AnalysisKind.AC -> { first = "1"; last = "10k"; step = "20" }
                            AnalysisKind.DC_SWEEP -> { first = "0"; last = "5"; step = "0.1" }
                            else -> Unit
                        }
                    }, enabled = !running)
                    Text(label(kind), modifier = Modifier.padding(top = 12.dp))
                }
                if (mode == AnalysisKind.TRANSIENT) {
                    OutlinedTextField(last, { last = it; clearResults() }, label = { Text("Stop time (s)") }, enabled = !running)
                    OutlinedTextField(step, { step = it; clearResults() }, label = { Text("Requested output step (s)") }, enabled = !running)
                    OutlinedTextField(maxStep, { maxStep = it; clearResults() }, label = { Text("Maximum internal step (s)") }, enabled = !running)
                    Row {
                        Checkbox(checked = useInitialConditions, onCheckedChange = { useInitialConditions = it; clearResults() }, enabled = !running)
                        Text("Use component initial conditions (skip DC bias)", modifier = Modifier.padding(top = 12.dp))
                    }
                    Text("Actual solver samples may be adaptive.", style = MaterialTheme.typography.bodySmall)
                } else if (mode == AnalysisKind.AC || mode == AnalysisKind.DC_SWEEP) {
                    if (mode == AnalysisKind.AC) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (scale in SweepScale.entries) {
                            FilterChip(selected = acScale == scale, onClick = { acScale = scale; clearResults() },
                                enabled = !running, label = { Text(scale.name.lowercase().replaceFirstChar { it.uppercase() }) })
                        }
                    }
                    OutlinedTextField(first, { first = it; clearResults() }, label = { Text(if (mode == AnalysisKind.AC) "Start (Hz)" else "Start (V)") }, enabled = !running)
                    OutlinedTextField(last, { last = it; clearResults() }, label = { Text(if (mode == AnalysisKind.AC) "Stop (Hz)" else "Stop (V)") }, enabled = !running)
                    OutlinedTextField(step, { step = it; clearResults() }, label = { Text(
                        if (mode != AnalysisKind.AC) "Step (V)" else when (acScale) {
                            SweepScale.LINEAR -> "Total points"
                            SweepScale.DECADE -> "Points per decade"
                            SweepScale.OCTAVE -> "Points per octave"
                        }
                    ) }, enabled = !running)
                    OutlinedTextField(sourceRef, { sourceRef = it; clearResults() }, label = { Text("Source ref (blank = first voltage source)") }, enabled = !running)
                    if (mode == AnalysisKind.AC) Text("Selected voltage source receives an analysis-only 1 V AC stimulus; project data is unchanged.")
                }
                if (running) {
                    val status by controller.status.collectAsState()
                    val elapsed by produceState(0L, status) {
                        value = 0L
                        val start = System.nanoTime()
                        while (status == SimulationStatus.Running) {
                            delay(1000)
                            value = (System.nanoTime() - start) / 1_000_000_000L
                        }
                    }
                    Text(analysisProgress(status, elapsed))
                }
                if (running || exporting) LinearProgressIndicator(Modifier.fillMaxWidth())
                val resultIsCurrent = resultVersion == null || resultVersion == analysisKey
                if (resultIsCurrent) error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (resultIsCurrent) exportMessage?.let { Text(it) }
                if (resultIsCurrent) diagnostics.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (resultIsCurrent && vectors.isNotEmpty()) {
                    val curve = vectors.firstOrNull { it.name == selected } ?: vectors.first()
                    val sockets = nodeNames.filterValues { "v($it)" == curve.name }.keys.take(8)
                    Text("Results — ${label(resultMode)}")
                    OutlinedButton(enabled = !exporting && !running, onClick = {
                        exportLauncher.launch("logiclabs-results.csv")
                    }) { Text("Export CSV") }
                    if (sockets.isNotEmpty()) Text("Nodes: ${sockets.joinToString()}", style = MaterialTheme.typography.bodySmall)
                    Box {
                        TextButton(onClick = { menu = true }) { Text(curve.name) }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            vectors.forEach { signal ->
                                DropdownMenuItem(text = { Text(signal.name) }, onClick = { selected = signal.name; menu = false })
                            }
                        }
                    }
                    val v = curve.real.last()
                    val im = curve.imaginary?.lastOrNull()
                    Text(if (im == null) String.format(Locale.ROOT, "%d samples · last %.6g", curve.real.size, v)
                         else String.format(Locale.ROOT, "%d samples · last magnitude %.6g · phase %.2f°",
                             curve.real.size, hypot(v, im), atan2(im, v) * 180 / PI))
                    val axis = vectors.firstOrNull { it.name in listOf("time", "frequency", "v-sweep", "i-sweep") }
                    if (axis != null && curve.real.size > 1 && axis.name != curve.name) {
                        val color = MaterialTheme.colorScheme.primary
                        val ac = resultMode == AnalysisKind.AC && curve.imaginary != null
                        if (ac) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !showPhase, onClick = { showPhase = false }, label = { Text("Magnitude dB") })
                            FilterChip(selected = showPhase, onClick = { showPhase = true }, label = { Text("Phase °") })
                        }
                        SignalPreview(axis.real, curve, ac, showPhase && ac, color)
                        Text(if (ac) {
                            if (showPhase) "Phase (degrees), log-frequency axis"
                            else "Magnitude (dB relative to one unit; gain for unit stimulus), log-frequency axis"
                        } else "Signal against ${axis.name}", style = MaterialTheme.typography.bodySmall)
                        Text(String.format(Locale.ROOT, "Axis range: %.5g to %.5g", axis.real.first(), axis.real.last()),
                            style = MaterialTheme.typography.bodySmall)
                        if (resultMode == AnalysisKind.TRANSIENT && curve.imaginary == null) {
                            val metrics by produceState<TimeSignalMetrics?>(null, axis, curve) {
                                value = null
                                value = withContext(Dispatchers.Default) {
                                    runCatching { SignalAnalysis.timeMetrics(axis.real, curve.real) }.getOrNull()
                                }
                            }
                            metrics?.let { m ->
                                Text(String.format(Locale.ROOT, "Min %.5g · Max %.5g · Peak-to-peak %.5g · Mean %.5g · RMS %.5g",
                                    m.minimum, m.maximum, m.peakToPeak, m.average, m.rms),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = engineState.available && mode in modes && !running && !exporting, onClick = {
                error = null; diagnostics = emptyList(); vectors = emptyList()
                resultVersion = analysisKey
                try {
                    require(board.passives.size <= SpiceNetlistCompiler.MAX_COMPONENTS && board.wires.size <= 8192) { "Circuit exceeds analysis limits" }
                    val projection = ProjectModelProjection.projectAd200(
                        board, ground.toInt(), localModels, modelBindings
                    )
                    var circuit = projection.circuit
                    val requestedMode = mode
                    fun source(): ComponentInstance = requireNotNull(circuit.components.firstOrNull {
                        it.typeId == "voltage" && (sourceRef.isBlank() || it.reference.equals(sourceRef.trim(), true))
                    }) { "No matching voltage source" }
                    val request = when (requestedMode) {
                        AnalysisKind.OPERATING_POINT -> AnalysisRequest.OperatingPoint
                        AnalysisKind.TRANSIENT -> AnalysisRequest.Transient(EngineeringUnits.parse(step), EngineeringUnits.parse(last),
                            EngineeringUnits.parse(maxStep), useInitialConditions)
                        AnalysisKind.AC -> {
                            val s = source()
                            circuit = circuit.copy(components = circuit.components.map {
                                if (it.id == s.id) it.copy(parameters = it.parameters + ("ac" to 1.0)) else it
                            })
                            AnalysisRequest.AcSweep(acScale, step.toInt(), EngineeringUnits.parse(first), EngineeringUnits.parse(last))
                        }
                        AnalysisKind.DC_SWEEP -> AnalysisRequest.DcSweep(source().id, EngineeringUnits.parse(first), EngineeringUnits.parse(last), EngineeringUnits.parse(step))
                        else -> throw IllegalArgumentException("Unsupported analysis")
                    }
                    running = true
                    runJob = scope.launch {
                        try {
                            acceptResult(analyze(circuit, request), requestedMode, projection.diagnostics)
                        } catch (e: CancellationException) {
                            error = if (readEngineUiState(engine).available) "Analysis cancelled" else "Native session requires process restart"
                            throw e
                        }
                        catch (e: Exception) { error = e.message ?: "Analysis failed" }
                        finally { running = false }
                    }
                } catch (e: Exception) { error = preparationFailure(e).displayMessage() }
            }) { Text("Run") }
        },
        dismissButton = {
            TextButton(onClick = { if (running) runJob?.cancel() else close() }) { Text(if (running) "Stop" else "Close") }
        }
    )
}

@Composable
private fun SignalPreview(x: DoubleArray, signal: SignalVector, logX: Boolean, phase: Boolean, color: Color) {
    // Limit draw work; result buffers are retained separately with their native sample times.
    val points = remember(x, signal, logX, phase) {
        val n = minOf(x.size, signal.real.size)
        val count = minOf(n, 600)
        List(count) { i ->
            val idx = if (count < 2) 0 else (i.toLong() * (n - 1) / (count - 1)).toInt()
            val y = if (logX && signal.imaginary != null) {
                val imaginary = requireNotNull(signal.imaginary)[idx]
                if (phase) SignalAnalysis.phaseDegrees(signal.real[idx], imaginary)
                else SignalAnalysis.magnitudeDb(signal.real[idx], imaginary)
            } else signal.real[idx]
            val abscissa = if (logX) log10(x[idx]) else x[idx]
            if (y != null && y.isFinite() && abscissa.isFinite()) abscissa to y else null
        }
    }
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        val valid = points.filterNotNull()
        if (valid.size < 2) return@Canvas
        val x0 = valid.minOf { it.first }; val x1 = valid.maxOf { it.first }
        val y0 = valid.minOf { it.second }; val y1 = valid.maxOf { it.second }
        val dx = (x1 - x0).takeIf { it > 0 } ?: 1.0
        val dy = (y1 - y0).takeIf { it > 0 } ?: 1.0
        fun point(p: Pair<Double, Double>) = Offset(
            ((p.first - x0) / dx * size.width).toFloat(),
            (size.height - (p.second - y0) / dy * size.height).toFloat()
        )
        for (i in 1 until points.size) {
            val a = points[i-1]; val b = points[i]
            if (a != null && b != null && (!phase || abs(a.second - b.second) <= 180))
                drawLine(color, point(a), point(b), 2f)
        }
    }
}
