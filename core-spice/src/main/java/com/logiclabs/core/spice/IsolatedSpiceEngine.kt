package com.logiclabs.core.spice

import android.content.Context
import com.logiclabs.core.circuit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/** Only canonical compiler output crosses this boundary. The app never loads the solver. */
class IsolatedSpiceEngine internal constructor(
    private val worker: File,
    private val directory: File,
    private val timeoutMs: Long = 30_000
) : SimulationEngine {
    constructor(context: Context) : this(
        File(context.applicationInfo.nativeLibraryDir, "liblogiclabs_worker.so"), context.cacheDir
    )

    init { require(timeoutMs in 1..30_000) }
    override val isAvailable get() = worker.isFile && worker.canExecute()
    override val capabilities = SimulationCapabilities(setOf(
        AnalysisKind.OPERATING_POINT, AnalysisKind.TRANSIENT, AnalysisKind.AC, AnalysisKind.DC_SWEEP
    ))

    override suspend fun analyze(circuit: CircuitModel, request: AnalysisRequest): SimulationResult =
        withContext(Dispatchers.IO) {
            session.withLock {
                if (request.kind !in capabilities.analyses)
                    return@withLock SimulationResult.Failure(FailureKind.NOT_SUPPORTED, "Analysis is not supported by ngspice")
                if (!isAvailable) return@withLock SimulationResult.Failure(FailureKind.NOT_AVAILABLE, "Solver worker unavailable")
                val deck = try {
                    SpiceNetlistCompiler.compile(circuit, request)
                } catch (e: IllegalArgumentException) {
                    return@withLock SimulationResult.Failure(FailureKind.INVALID_INPUT, e.message ?: "Invalid circuit")
                }
                val axis = when (request) {
                    is AnalysisRequest.DigitalSteps -> error("Digital steps cannot be compiled as SPICE")
                    AnalysisRequest.OperatingPoint -> emptyList()
                    is AnalysisRequest.Transient -> listOf("time")
                    is AnalysisRequest.AcSweep -> listOf("frequency")
                    is AnalysisRequest.DcSweep -> listOf(
                        if (circuit.components.single { it.id == request.sourceId }.typeId == "current") "i-sweep" else "v-sweep"
                    )
                }
                val names = axis + deck.vectors
                if (names.size !in 1..512 || deck.lines.sumOf { it.length } > 262144) return@withLock limit("Reduce the circuit size or number of signals")
                val width = if (request is AnalysisRequest.AcSweep) 2 else 1
                val points = minOf(100000, 2000000 / (names.size * width))
                try {
                    val input = File.createTempFile("ll-in-", ".bin", directory)
                    try {
                        DataOutputStream(input.outputStream().buffered()).use { out ->
                            out.writeInt(points)
                            for (fields in listOf(names, deck.lines)) {
                                out.writeInt(fields.size)
                                for (field in fields) {
                                    val bytes = field.toByteArray(Charsets.US_ASCII)
                                    out.writeInt(bytes.size)
                                    out.write(bytes)
                                }
                            }
                        }
                        val output = File.createTempFile("ll-out-", ".bin", directory)
                        try {
                            execute(input, output, deck, names, points)
                        } finally { output.delete() }
                    } finally { input.delete() }
                } catch (e: IOException) {
                    SimulationResult.Failure(FailureKind.ENGINE_ERROR, "Solver communication failed")
                }
            }
        }

    private suspend fun execute(
        input: File, output: File, deck: SpiceNetlist, names: List<String>, points: Int
    ): SimulationResult {
        currentCoroutineContext().ensureActive()
        val start = System.nanoTime()
        fun expired() = System.nanoTime() - start >= timeoutMs * 1_000_000L
        val process = ProcessBuilder(worker.absolutePath)
            .redirectInput(input).redirectOutput(output).redirectError(File("/dev/null")).start()
        try {
            while (!process.waitFor(10, TimeUnit.MILLISECONDS)) {
                currentCoroutineContext().ensureActive()
                if (expired()) return timeout()
            }
            currentCoroutineContext().ensureActive()
            if (expired()) return timeout()
            when (process.exitValue()) {
                0 -> Unit
                20, 153 -> return limit()
                22 -> return SimulationResult.Failure(FailureKind.ENGINE_ERROR, "Worker rejected its input or could not apply safety limits")
                23 -> return SimulationResult.Failure(FailureKind.CONVERGENCE, "Check connections, initial conditions and source values")
                24 -> return SimulationResult.Failure(FailureKind.ENGINE_ERROR, "ngspice requested an early exit")
                25 -> return limit("Insufficient worker memory (256 MiB address space). Reduce circuit size")
                137 -> return workerKilled()
                142, 152 -> return timeout()
                else -> return SimulationResult.Failure(FailureKind.ENGINE_ERROR, "Solver worker failed")
            }
            if (output.length() > 16_002_048L) return limit()
            val vectors = mutableListOf<SignalVector>()
            var remaining = 2_000_000
            DataInputStream(output.inputStream().buffered()).use { stream ->
                val chunk = ByteArray(8192)
                fun values(size: Int): DoubleArray {
                    val result = DoubleArray(size)
                    var offset = 0
                    while (offset < size) {
                        val count = minOf(size - offset, chunk.size / 8)
                        stream.readFully(chunk, 0, count * 8)
                        ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer().get(result, offset, count)
                        offset += count
                    }
                    if (result.any { !it.isFinite() }) throw IOException("Nonfinite solver result")
                    return result
                }
                for (name in names) {
                    currentCoroutineContext().ensureActive()
                    val length = Integer.reverseBytes(stream.readInt())
                    val size = kotlin.math.abs(length)
                    if (size !in 1..points) return limit()
                    remaining -= size * if (length < 0) 2 else 1
                    if (remaining < 0) return limit()
                    if (vectors.isNotEmpty() && size != vectors.first().real.size) throw IOException("Mismatched vectors")
                    vectors.add(SignalVector(name, values(size), if (length < 0) values(size) else null))
                }
                if (stream.read() != -1) throw IOException("Unexpected solver data")
            }
            return if (expired()) timeout() else SimulationResult.Success(
                vectors, deck.diagnostics, deck.nodeNames, deck.componentNames
            )
        } finally {
            // Cancellation never releases the session until the OS confirms exit.
            if (process.isAlive) process.destroyForcibly()
            process.waitFor()
        }
    }

    private fun timeout() = limit("Solver time limit reached ($timeoutMs ms). Shorten the analysis")
    private fun limit(reason: String = "Reduce signal count, sweep points or transient samples") =
        SimulationResult.Failure(FailureKind.LIMIT, reason)

    private companion object {
        val session = Mutex()
    }
}

/** SIGKILL alone does not establish that a resource limit was reached. */
internal fun workerKilled() = SimulationResult.Failure(
    FailureKind.ENGINE_ERROR, "Solver worker was killed; resource pressure is one possible cause"
)
