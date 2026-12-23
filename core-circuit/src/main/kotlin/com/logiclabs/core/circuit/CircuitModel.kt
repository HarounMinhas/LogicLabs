package com.logiclabs.core.circuit

/** Stable application identifiers are never interpolated into SPICE statements. */
data class ElectricalNode(val id: String, val label: String = id)
data class CircuitConnection(val first: String, val second: String)
data class CircuitPin(val id: String, val name: String, val role: String = "passive")
data class CircuitPosition(val x: Double, val y: Double, val rotationDegrees: Int = 0)
enum class SiUnit { OHM, FARAD, HENRY, VOLT, AMPERE, HERTZ, SECOND, WATT, CELSIUS, RATIO }

data class ComponentParameter(
    val id: String, val unit: SiUnit, val default: Double, val minimum: Double, val maximum: Double
) {
    init { require(default.isFinite() && minimum.isFinite() && maximum.isFinite() && default in minimum..maximum) }
}

enum class SpiceKind(val prefix: Char) {
    RESISTOR('R'), CAPACITOR('C'), INDUCTOR('L'), VOLTAGE('V'), CURRENT('I'),
    DIODE('D'), BJT('Q'), MOSFET('M'), JFET('J'), VCVS('E'), VCCS('G'),
    POTENTIOMETER('R'), PULSE('V'), SINE('V')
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
    val modelId: String? = null
)
data class ModelReference(val id: String, val version: Int = 1)

data class ComponentInstance(
    val id: String,
    val typeId: String,
    val reference: String,
    val pins: Map<String, String>,
    val parameters: Map<String, Double> = emptyMap(),
    val breadboardSockets: Map<String, Int> = emptyMap(),
    val schematicPosition: CircuitPosition? = null,
    val model: ModelReference? = null
)

data class CircuitModel(
    val nodes: List<ElectricalNode>,
    val connections: List<CircuitConnection>,
    val components: List<ComponentInstance>,
    val ground: String?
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
