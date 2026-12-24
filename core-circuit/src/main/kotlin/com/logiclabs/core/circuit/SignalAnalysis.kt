package com.logiclabs.core.circuit

import java.io.Writer
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.PI
import kotlin.math.sqrt

data class TimeSignalMetrics(
    val minimum: Double,
    val maximum: Double,
    val average: Double,
    val rms: Double
) {
    val peakToPeak get() = maximum - minimum
}

/** Time-weighted measures for adaptive samples, assuming linear interpolation between them. */
object SignalAnalysis {
    fun timeMetrics(time: DoubleArray, values: DoubleArray): TimeSignalMetrics {
        require(time.size == values.size && time.size >= 2 && time.size <= SpiceNetlistCompiler.MAX_SAMPLES)
        require(time.all { it.isFinite() } && values.all { it.isFinite() })
        val duration = time.last() - time.first()
        require(duration.isFinite() && duration > 0) { "A nonzero time range is required" }
        var integral = 0.0
        var energy = 0.0
        for (i in 1 until time.size) {
            val dt = time[i] - time[i - 1]
            require(dt >= 0) { "Sample times must be monotonic" }
            val a = values[i - 1]
            val b = values[i]
            val weight = dt / duration
            integral += weight * (a / 2 + b / 2)
            // Exact integral of squared piecewise-linear interpolation.
            energy += weight * (a * a + a * b + b * b) / 3
        }
        require(integral.isFinite() && energy.isFinite() && energy >= 0) { "Signal exceeds metric range" }
        return TimeSignalMetrics(values.min(), values.max(), integral, sqrt(energy))
    }

    /** Absolute magnitude relative to one unit; only a unit-amplitude reference implies gain. */
    fun magnitudeDb(real: Double, imaginary: Double): Double? {
        val magnitude = hypot(real, imaginary)
        return if (!magnitude.isFinite() || magnitude <= 0) null else 20 * log10(magnitude)
    }

    fun phaseDegrees(real: Double, imaginary: Double): Double? =
        if (!real.isFinite() || !imaginary.isFinite() || (real == 0.0 && imaginary == 0.0)) null
        else atan2(imaginary, real) * 180 / PI
}

/** Export only bounded structured results. No general expression or raw CSV cell passthrough. */
object ResultCsv {
    private val voltage = Regex("v\\([A-Za-z0-9_]+\\)")
    private val current = Regex("i\\([A-Za-z0-9_]+\\)")
    private fun header(name: String): String = when {
        name == "time" -> "time_s"
        name == "frequency" -> "frequency_Hz"
        name == "v-sweep" -> "sweep_V"
        name == "i-sweep" -> "sweep_A"
        voltage.matches(name) -> "${name}_V"
        current.matches(name) -> "${name}_A"
        else -> throw IllegalArgumentException("Unrecognized vector: $name")
    }

    fun write(vectors: List<SignalVector>, out: Writer) {
        require(vectors.isNotEmpty() && vectors.size <= 1536 && vectors.map { it.name }.toSet().size == vectors.size)
        val rows = vectors.first().real.size
        val columns = vectors.size + vectors.count { it.imaginary != null }
        require(rows in 1..SpiceNetlistCompiler.MAX_SAMPLES && rows.toLong() * columns <= 4_000_000L)
        require(vectors.all { it.real.size == rows && it.real.all(Double::isFinite) &&
            (it.imaginary == null || (it.imaginary.size == rows && it.imaginary.all(Double::isFinite))) })
        val headings = vectors.flatMap {
            val base = header(it.name)
            if (it.imaginary == null) listOf(base) else listOf("${base}_real", "${base}_imag")
        }
        out.appendLine(headings.joinToString(","))
        for (i in 0 until rows) {
            var first = true
            for (v in vectors) {
                if (!first) out.append(',') else first = false
                out.append(v.real[i].toString())
                v.imaginary?.let { out.append(',').append(it[i].toString()) }
            }
            out.append('\n')
        }
    }
}
