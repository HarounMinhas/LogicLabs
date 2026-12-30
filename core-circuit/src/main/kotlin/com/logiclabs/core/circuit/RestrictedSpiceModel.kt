package com.logiclabs.core.circuit

import java.util.Locale

/** An allowlisted model declaration; raw input must never be passed to a solver. */
data class RestrictedModel(val name: String, val type: String, val parameters: Map<String, Double>)

/** Deliberately narrow subset of .MODEL; subcircuits, expressions and includes are unsupported. */
object RestrictedSpiceModel {
    private const val MAX_LENGTH = 4096
    private val builtInNames = ComponentCatalog.models.keys.map { it.uppercase(Locale.ROOT) }.toSet()
    private val syntax = Regex("""(?i)\.model\s+([a-z][a-z0-9_]{0,30})\s+(d|npn|pnp|nmos|pmos|njf)\s*\(([^()]*)\)""")
    private val token = Regex("""(?i)([a-z][a-z0-9_]*)\s*=\s*([^\s,]+)""")
    private val allowed = mapOf(
        "D" to setOf("IS", "N", "RS"),
        "NPN" to setOf("IS", "BF", "VAF"), "PNP" to setOf("IS", "BF", "VAF"),
        "NMOS" to setOf("LEVEL", "VTO", "KP", "LAMBDA"),
        "PMOS" to setOf("LEVEL", "VTO", "KP", "LAMBDA"), "NJF" to setOf("VTO", "BETA")
    )

    fun parse(text: String): RestrictedModel {
        require(text.length <= MAX_LENGTH && text.all { it.code in 32..126 }) { "Invalid model text" }
        val match = requireNotNull(syntax.matchEntire(text.trim())) { "Unsupported model declaration" }
        val name = match.groupValues[1].uppercase(Locale.ROOT)
        require(name !in builtInNames) { "Local model collides with built-in model" }
        val type = match.groupValues[2].uppercase(Locale.ROOT)
        val body = match.groupValues[3].trim()
        require(body.isNotEmpty()) { "Model parameters required" }
        val values = sortedMapOf<String, Double>()
        var cursor = 0
        for (entry in token.findAll(body)) {
            require(body.substring(cursor, entry.range.first).all { it == ' ' || it == ',' }) { "Invalid model parameter syntax" }
            val key = entry.groupValues[1].uppercase(Locale.ROOT)
            require(key in allowed.getValue(type) && key !in values) { "Unsupported or duplicate model parameter" }
            val value = RestrictedSpiceImport.number(entry.groupValues[2])
            require(if (key == "VTO") value.isFinite() else if (key == "LAMBDA" || key == "RS") value >= 0.0 else value > 0.0) { "Invalid model parameter value" }
            require(key != "LEVEL" || value == 1.0) { "Only level 1 is supported" }
            values[key] = value
            cursor = entry.range.last + 1
        }
        require(cursor > 0 && body.substring(cursor).all { it == ' ' || it == ',' }) { "Invalid model parameter syntax" }
        return RestrictedModel(name, type, values)
    }

    fun parseUnique(texts: List<String>): List<RestrictedModel> {
        require(texts.size <= 128) { "Too many models" }
        val models = texts.map(::parse)
        require(models.map { it.name }.toSet().size == models.size) { "Duplicate model name" }
        return models
    }

    /** SPICE model type required by a catalog component, or null if it cannot bind a local model. */
    fun expectedType(componentTypeId: String): String? = when (componentTypeId) {
        "diode", "led" -> "D"
        "npn" -> "NPN"
        "pnp" -> "PNP"
        "nmos" -> "NMOS"
        "pmos" -> "PMOS"
        "njfet" -> "NJF"
        else -> null
    }
}
