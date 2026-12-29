package com.logiclabs.core.data.persistence

import com.logiclabs.core.bridge.topology.AD200Topology
import com.logiclabs.core.circuit.AnalysisRequest
import com.logiclabs.core.circuit.SweepScale
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.CharacterCodingException

/** Persisted front-panel controls; acquisition is not resumed implicitly on load. */
enum class ProjectScopeChannels { CH1, CH2, DUAL }
data class ProjectScopeSettings(
    val timePerDivisionMs: Double,
    val voltsPerDivision: Double,
    val channels: ProjectScopeChannels,
    val probe1Socket: Int?,
    val probe2Socket: Int?,
    val acquisitionIntervalMs: Double
)

data class ProjectSettings(val analysis: AnalysisRequest? = null, val scope: ProjectScopeSettings? = null)

internal object ProjectSettingsCodec {
    private fun positive(value: Double) = value.isFinite() && value > 0.0
    private fun sourceBytes(value: String): ByteArray = try {
        value.encodeToByteArray(throwOnInvalidSequence = true)
    } catch (e: CharacterCodingException) {
        throw IllegalArgumentException("Invalid source ID", e)
    }
    private fun DataOutputStream.flag(value: Boolean) = writeByte(if (value) 1 else 0)
    private fun DataInputStream.flag(): Boolean = when (readUnsignedByte()) {
        0 -> false; 1 -> true; else -> throw IllegalArgumentException("Invalid settings flag")
    }
    private fun DataOutputStream.socket(value: Int?) { writeInt(value ?: -1) }
    private fun DataInputStream.socket(): Int? = readInt().let { if (it == -1) null else it }

    fun write(out: DataOutputStream, settings: ProjectSettings) {
        validate(settings)
        when (val a = settings.analysis) {
            null -> out.writeByte(0)
            AnalysisRequest.OperatingPoint -> out.writeByte(1)
            is AnalysisRequest.DigitalSteps -> { out.writeByte(2); out.writeInt(a.ticks) }
            is AnalysisRequest.Transient -> { out.writeByte(3); out.writeDouble(a.step); out.writeDouble(a.stop); out.writeDouble(a.maxStep); out.flag(a.useInitialConditions) }
            is AnalysisRequest.AcSweep -> { out.writeByte(4); out.writeByte(a.scale.ordinal); out.writeInt(a.points); out.writeDouble(a.startHz); out.writeDouble(a.stopHz) }
            is AnalysisRequest.DcSweep -> {
                out.writeByte(5)
                val source = sourceBytes(a.sourceId)
                out.writeInt(source.size); out.write(source)
                out.writeDouble(a.start); out.writeDouble(a.stop); out.writeDouble(a.step)
            }
        }
        out.flag(settings.scope != null)
        settings.scope?.let { s ->
            out.writeDouble(s.timePerDivisionMs); out.writeDouble(s.voltsPerDivision)
            out.writeByte(s.channels.ordinal); out.socket(s.probe1Socket); out.socket(s.probe2Socket)
            out.writeDouble(s.acquisitionIntervalMs)
        }
    }

    fun read(input: DataInputStream): ProjectSettings {
        val analysis = when (input.readUnsignedByte()) {
            0 -> null
            1 -> AnalysisRequest.OperatingPoint
            2 -> AnalysisRequest.DigitalSteps(input.readInt())
            3 -> AnalysisRequest.Transient(input.readDouble(), input.readDouble(), input.readDouble(), input.flag())
            4 -> {
                val scale = SweepScale.entries.getOrNull(input.readUnsignedByte()) ?: throw IllegalArgumentException("Invalid sweep scale")
                AnalysisRequest.AcSweep(scale, input.readInt(), input.readDouble(), input.readDouble())
            }
            5 -> {
                val length = input.readInt()
                require(length in 1..4096 && length <= input.available()) { "Invalid source ID size" }
                val source = ByteArray(length).also(input::readFully).decodeToString(throwOnInvalidSequence = true)
                AnalysisRequest.DcSweep(source, input.readDouble(), input.readDouble(), input.readDouble())
            }
            else -> throw IllegalArgumentException("Unknown analysis settings")
        }
        val scope = if (input.flag()) {
            val time = input.readDouble(); val volts = input.readDouble()
            val channels = ProjectScopeChannels.entries.getOrNull(input.readUnsignedByte()) ?: throw IllegalArgumentException("Invalid scope channels")
            ProjectScopeSettings(time, volts, channels, input.socket(), input.socket(), input.readDouble())
        } else null
        return ProjectSettings(analysis, scope).also(::validate)
    }

    private fun validate(s: ProjectSettings) {
        when (val a = s.analysis) {
            null, AnalysisRequest.OperatingPoint -> Unit
            is AnalysisRequest.DigitalSteps -> require(a.ticks > 0)
            is AnalysisRequest.Transient -> require(positive(a.step) && positive(a.stop) && positive(a.maxStep))
            is AnalysisRequest.AcSweep -> require(a.points > 0 && positive(a.startHz) && a.stopHz.isFinite() && a.stopHz >= a.startHz)
            is AnalysisRequest.DcSweep -> {
                require(a.sourceId.isNotBlank() && a.sourceId.length <= 4096 && sourceBytes(a.sourceId).size <= 4096)
                require(a.start.isFinite() && a.stop.isFinite() && a.step.isFinite() && a.step != 0.0)
                require(a.stop == a.start || (a.stop > a.start) == (a.step > 0))
            }
        }
        s.scope?.let { scope ->
            require(positive(scope.timePerDivisionMs) && positive(scope.voltsPerDivision) && positive(scope.acquisitionIntervalMs))
            require(listOfNotNull(scope.probe1Socket, scope.probe2Socket).all { it in 0 until AD200Topology.TOTAL_ACTIVE_SOCKETS })
        }
    }
}
