package com.logiclabs.core.circuit

/** Stable application identifiers are never interpolated into SPICE statements. */
data class ElectricalNode(val id: String, val label: String = id)
data class CircuitConnection(val first: String, val second: String)
enum class PinFunction {
    PASSIVE, WIPER, OUTPUT, CONTROL, ANODE, CATHODE, COLLECTOR, BASE, EMITTER, DRAIN, GATE, SOURCE, BULK
}
enum class PinPolarity { NONE, POSITIVE, NEGATIVE }
data class CircuitPin(
    val id: String, val name: String,
    val function: PinFunction = PinFunction.PASSIVE,
    val polarity: PinPolarity = PinPolarity.NONE
) {
    init { require(id.isNotBlank() && name.isNotBlank()) }
}
data class CircuitPosition(val x: Double, val y: Double, val rotationDegrees: Int = 0) {
    init { require(x.isFinite() && y.isFinite()) { "Invalid position" } }
}
enum class SiUnit { OHM, FARAD, HENRY, VOLT, AMPERE, HERTZ, SECOND, WATT, SIEMENS, CELSIUS, RATIO }

data class ComponentParameter(
    val id: String, val unit: SiUnit, val default: Double, val minimum: Double, val maximum: Double
) {
    init { require(id.isNotBlank() && default.isFinite() && minimum.isFinite() && maximum.isFinite() && default in minimum..maximum) }
}

enum class SpiceKind(val prefix: Char) {
    RESISTOR('R'), CAPACITOR('C'), INDUCTOR('L'), VOLTAGE('V'), CURRENT('I'),
    DIODE('D'), BJT('Q'), MOSFET('M'), JFET('J'), VCVS('E'), VCCS('G'),
    POTENTIOMETER('R'), PULSE('V'), SINE('V')
}

enum class ModelQuality { IDEAL, GENERIC }

/** Optional absolute maxima in SI. Empty means unspecified, never inferred from solver bounds. */
data class ComponentRatings(
    val maxVolts: Double? = null, val maxAmps: Double? = null, val maxWatts: Double? = null
) {
    init { require(listOfNotNull(maxVolts, maxAmps, maxWatts).all { it.isFinite() && it > 0 }) }
}

/** Catalog versions and model IDs are explicit; only vetted, built-in models are compiled. */
data class ComponentDefinition(
    val typeId: String,
    val name: String,
    val category: String,
    val description: String,
    val pins: List<CircuitPin>,
    val parameters: List<ComponentParameter>,
    val spiceKind: SpiceKind,
    val renderingKey: String = typeId,
    val modelVersion: Int = 1,
    val digitalMapping: String? = null,
    val modelId: String? = null,
    val quality: ModelQuality = if (modelId == null) ModelQuality.IDEAL else ModelQuality.GENERIC,
    val ratings: ComponentRatings = ComponentRatings(),
    /** Participation in a circuit analysis, independent of eligibility as the swept source. */
    val analyses: Set<AnalysisKind> = setOf(
        AnalysisKind.OPERATING_POINT, AnalysisKind.TRANSIENT, AnalysisKind.AC, AnalysisKind.DC_SWEEP
    )
) {
    init {
        require(listOfNotNull(typeId, name, category, description, renderingKey, digitalMapping, modelId).all { it.isNotBlank() })
        require(modelVersion > 0 && analyses.isNotEmpty())
        require(pins.isNotEmpty() && pins.distinctBy { it.id }.size == pins.size)
        require(parameters.distinctBy { it.id }.size == parameters.size)
    }
}
enum class ModelOrigin { BUILT_IN, PROJECT, IMPORTED }
data class ModelReference(val id: String, val version: Int = 1, val origin: ModelOrigin = ModelOrigin.BUILT_IN)

/** Untrusted project-local model text; only explicit restricted parsing may compile it. */
data class CircuitLocalModel(val id: String, val version: Int, val source: String, val content: String)

data class ComponentInstance(
    val id: String,
    val typeId: String,
    val reference: String,
    val pins: Map<String, String>,
    val parameters: Map<String, Double> = emptyMap(),
    val breadboardSockets: Map<String, Int> = emptyMap(),
    val schematicPosition: CircuitPosition? = null,
    val model: ModelReference? = null,
    val breadboardPosition: CircuitPosition? = null
) {
    init {
        require(breadboardSockets.keys.all { it in pins }) { "Socket mapped to unknown pin" }
        require(breadboardSockets.values.all { it >= 0 }) { "Invalid socket index" }
    }
}

data class CircuitModel(
    val nodes: List<ElectricalNode>,
    val connections: List<CircuitConnection>,
    val components: List<ComponentInstance>,
    val ground: String?,
    val subcircuits: List<SubcircuitDefinition> = emptyList(),
    val ad200: Ad200Layout? = null,
    val localModels: List<CircuitLocalModel> = emptyList()
)

object EngineeringUnits {
    private val syntax = Regex("""([+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]+)?)([fpnuµμmkKMGT]?)""")
    /** Human notation is case-sensitive: M = mega, m = milli; no locale-dependent commas. */
    fun parse(text: String): Double {
        val match = requireNotNull(syntax.matchEntire(text.trim())) { "Expected a number with optional SI prefix" }
        val scale = when (match.groupValues[2]) {
            "f" -> 1e-15; "p" -> 1e-12; "n" -> 1e-9; "u", "µ", "μ" -> 1e-6
            "m" -> 1e-3; "k", "K" -> 1e3; "M" -> 1e6; "G" -> 1e9; "T" -> 1e12
            else -> 1.0
        }
        val value = match.groupValues[1].toDouble() * scale
        require(value.isFinite()) { "Value must be finite" }
        return value
    }

    /** Explicit scientific notation avoids SPICE's case-insensitive M (milli). */
    fun spice(value: Double): String {
        require(value.isFinite()) { "Value must be finite" }
        return if (value == 0.0) "0" else value.toString()
    }
}

/** AD-200 editor fields with no analogue in a flat SPICE netlist. Wire order matches connections. */
data class WireStyle(val id: String, val color: String, val manhattan: Boolean)
data class Ad200Layout(
    val projectId: String, val title: String, val timestampMillis: Long, val activeLabId: String?,
    val sourceVersion: Int, val switches: List<Boolean>, val masterPower: Boolean,
    val clockFrequencyHz: Double, val clockRunning: Boolean, val wires: List<WireStyle>,
    /** Exact integer ohms/pF for lossless conversion of legacy Long values to and from SI doubles. */
    val nominalIntegers: Map<String, Long>
)
