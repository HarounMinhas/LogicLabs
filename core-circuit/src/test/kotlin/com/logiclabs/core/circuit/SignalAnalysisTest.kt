package com.logiclabs.core.circuit

import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter
import kotlin.math.sqrt

class SignalAnalysisTest {
    @Test fun nonUniformRampUsesTimeWeightedMeasures() {
        val metrics = SignalAnalysis.timeMetrics(doubleArrayOf(0.0, .1, 1.0), doubleArrayOf(0.0, .1, 1.0))
        assertEquals(.5, metrics.average, 1e-12)
        assertEquals(1 / sqrt(3.0), metrics.rms, 1e-12)
        assertEquals(1.0, metrics.peakToPeak, 0.0)
    }
    @Test fun invalidTimesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            SignalAnalysis.timeMetrics(doubleArrayOf(0.0, 1.0, .5, 2.0), doubleArrayOf(1.0, 2.0, 3.0, 4.0))
        }
    }
    @Test fun complexMagnitudeAndPhase() {
        assertEquals(-3.0102999566, SignalAnalysis.magnitudeDb(.5, -.5)!!, 1e-9)
        assertEquals(-45.0, SignalAnalysis.phaseDegrees(.5, -.5)!!, 1e-9)
        assertNull(SignalAnalysis.magnitudeDb(0.0, 0.0))
        assertNull(SignalAnalysis.phaseDegrees(0.0, 0.0))
    }
    @Test fun writesRealAndComplexColumns() {
        val writer = StringWriter()
        ResultCsv.write(listOf(SignalVector("frequency", doubleArrayOf(100.0)),
            SignalVector("v(n1)", doubleArrayOf(.5), doubleArrayOf(-.5))), writer)
        assertEquals("frequency_Hz,v(n1)_V_real,v(n1)_V_imag\n100.0,0.5,-0.5\n", writer.toString())
    }
    @Test fun rejectsMalformedResults() {
        assertThrows(IllegalArgumentException::class.java) {
            ResultCsv.write(listOf(SignalVector("v(n1)", doubleArrayOf(Double.NaN))), StringWriter())
        }
        assertThrows(IllegalArgumentException::class.java) {
            ResultCsv.write(listOf(SignalVector("=hello", doubleArrayOf(1.0))), StringWriter())
        }
    }
    @Test fun averagePowerUsesExactProductOfAdaptiveLinearTraces() {
        val time = doubleArrayOf(0.0, 0.1, 2.0)
        val voltage = doubleArrayOf(0.0, 0.1, 2.0)
        val current = doubleArrayOf(0.0, 0.2, 4.0)
        val metrics = SignalAnalysis.powerMetrics(time, voltage, current)
        assertEquals(8.0 / 3, metrics.averageWatts, 1e-12)
        assertEquals(16.0 / 3, metrics.energyJoules, 1e-12)
        assertEquals(8.0 / 3, metrics.apparentVoltAmperes, 1e-12)
        val delivered = SignalAnalysis.powerMetrics(time, voltage, current.map { -it }.toDoubleArray())
        assertEquals(-metrics.averageWatts, delivered.averageWatts, 1e-12)
        assertEquals(metrics.apparentVoltAmperes, delivered.apparentVoltAmperes, 1e-12)
    }

    @Test fun powerRejectsMalformedAndOverflowingTraces() {
        val time = doubleArrayOf(0.0, 1.0)
        assertThrows(IllegalArgumentException::class.java) {
            SignalAnalysis.powerMetrics(time, doubleArrayOf(1.0, 1.0), doubleArrayOf(1.0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            SignalAnalysis.powerMetrics(time, doubleArrayOf(1e300, 1e300), doubleArrayOf(1.0, 1.0))
        }
    }
}
