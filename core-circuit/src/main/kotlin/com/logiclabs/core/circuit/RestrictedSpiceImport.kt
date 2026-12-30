package com.logiclabs.core.circuit

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale

/** Strict, intentionally small SPICE dialect. Input never becomes native commands. */
object RestrictedSpiceImport {
    const val MAX_BYTES = 128 * 1024
    private const val MAX_LINE = 1024
    private val nodeSyntax = Regex("[A-Za-z0-9_]{1,63}")
    private val refSyntax = Regex("[A-Za-z][A-Za-z0-9_]{0,30}")
    private val quantity = Regex("([+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:e[+-]?[0-9]+)?)(meg|[fpnumkgt])?", RegexOption.IGNORE_CASE)

    data class Imported(val circuit: CircuitModel, val analysis: AnalysisRequest)

    private data class PendingCall(val callee: String, val nodes: List<String>)
    private class ScopeBuilder {
        val nodes = linkedSetOf<String>()
        val components = mutableListOf<ComponentInstance>()
        val refs = mutableSetOf<String>()
        val calls = mutableMapOf<String, PendingCall>()
    }
    private class DefinitionBuilder(val name: String, val pins: List<String>, val scope: ScopeBuilder)

    /** Caller owns the stream. Bound reads even if its reported length is absent or false. */
    fun read(input: InputStream): Imported {
        val bytes = ByteArray(MAX_BYTES + 1)
        var used = 0
        while (used < bytes.size) {
            val count = input.read(bytes, used, bytes.size - used)
            if (count < 0) break
            if (count == 0) {
                val one = input.read()
                if (one < 0) break
                bytes[used++] = one.toByte()
            } else used += count
        }
        require(used <= MAX_BYTES) { "Netlist exceeds 128 KiB" }
        val text = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, 0, used)).toString()
        return parse(text)
    }

    /** SPICE notation is case-insensitive: M = milli, MEG = mega. No expressions. */
    fun number(token: String): Double {
        val match = requireNotNull(quantity.matchEntire(token)) { "Invalid SPICE number: $token" }
        val scale = when (match.groupValues[2].lowercase(Locale.ROOT)) {
            "f" -> 1e-15; "p" -> 1e-12; "n" -> 1e-9; "u" -> 1e-6
            "m" -> 1e-3; "k" -> 1e3; "meg" -> 1e6; "g" -> 1e9; "t" -> 1e12
            else -> 1.0
        }
        return (match.groupValues[1].toDouble() * scale).also { require(it.isFinite()) { "Non-finite value" } }
    }

    fun parse(text: String): Imported {
        require(text.length <= MAX_BYTES && text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Netlist exceeds 128 KiB" }
        require(text.all { it == '\n' || it == '\r' || it == '\t' || it.code in 32..126 }) { "Only ASCII SPICE text is supported" }
        val lines = text.lines()
        require(lines.size <= 2048 && lines.all { it.length <= MAX_LINE }) { "Too many or too long netlist lines" }
        require(lines.firstOrNull()?.isNotBlank() == true) { "A SPICE title line is required" }

        val root = ScopeBuilder()
        val definitions = linkedMapOf<String, DefinitionBuilder>()
        var current: DefinitionBuilder? = null
        var analysis: AnalysisRequest? = null
        var ended = false
        fun node(scope: ScopeBuilder, token: String): String {
            require(nodeSyntax.matches(token)) { "Invalid node name" }
            val n = token.lowercase(Locale.ROOT)
            scope.nodes.add(n)
            require(scope.nodes.size <= SpiceNetlistCompiler.MAX_NODES) { "Node limit exceeded" }
            return n
        }
        for ((i, raw) in lines.drop(1).withIndex()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("*")) continue
            try {
                require(!ended) { "Content after .end" }
                val t = line.split(Regex("\\s+"))
                val head = t[0].lowercase(Locale.ROOT)
                if (head.startsWith(".")) {
                    when (head) {
                        ".end" -> {
                            require(t.size == 1) { "Invalid .end" }
                            require(current == null) { "Missing .ends before .end" }
                            ended = true
                            continue
                        }
                        ".subckt" -> {
                            require(current == null) { "Nested .subckt definitions are not supported" }
                            require(t.size in 3..(SubcircuitDefinition.MAX_PORTS + 2)) { "Invalid subcircuit declaration" }
                            require(refSyntax.matches(t[1])) { "Invalid subcircuit name" }
                            require(definitions.size < SubcircuitDefinition.MAX_DEFINITIONS) { "Subcircuit definition limit exceeded" }
                            val name = t[1].lowercase(Locale.ROOT)
                            require(name !in definitions) { "Duplicate subcircuit name" }
                            val pins = t.drop(2).map { token ->
                                require(nodeSyntax.matches(token)) { "Invalid subcircuit pin name" }
                                token.lowercase(Locale.ROOT)
                            }
                            require(pins.distinct().size == pins.size) { "Duplicate subcircuit pin" }
                            require("0" !in pins) { "Subcircuit pin may not be ground node 0" }
                            val scope = ScopeBuilder()
                            scope.nodes.addAll(pins)
                            val definition = DefinitionBuilder(name, pins, scope)
                            definitions[name] = definition
                            current = definition
                            continue
                        }
                        ".ends" -> {
                            val active = requireNotNull(current) { "Unexpected .ends" }
                            require(t.size in 1..2) { "Invalid .ends" }
                            if (t.size == 2) require(t[1].equals(active.name, true)) { "Mismatched .ends name" }
                            current = null
                            continue
                        }
                        ".op", ".tran", ".ac", ".dc" -> {
                            require(current == null) { "Analysis directive not allowed inside .subckt" }
                            require(analysis == null) { "Only one analysis is supported" }
                            analysis = when (head) {
                                ".op" -> {
                                    require(t.size == 1); AnalysisRequest.OperatingPoint
                                }
                                ".tran" -> {
                                    val uic = t.last().equals("uic", true)
                                    val args = (if (uic) t.dropLast(1) else t).drop(1).map(::number)
                                    require(args.size in 2..4 && (args.size < 3 || args[2] == 0.0)) { "Only zero transient start time is supported" }
                                    AnalysisRequest.Transient(args[0], args[1], args.getOrElse(3) { args[0] }, uic)
                                }
                                ".ac" -> {
                                    require(t.size == 5)
                                    val scale = when (t[1].lowercase(Locale.ROOT)) {
                                        "lin" -> SweepScale.LINEAR; "dec" -> SweepScale.DECADE; "oct" -> SweepScale.OCTAVE
                                        else -> throw IllegalArgumentException("Invalid .ac scale")
                                    }
                                    AnalysisRequest.AcSweep(scale, t[2].toInt(), number(t[3]), number(t[4]))
                                }
                                else -> {
                                    require(t.size == 5 && refSyntax.matches(t[1]))
                                    AnalysisRequest.DcSweep(t[1].lowercase(Locale.ROOT), number(t[2]), number(t[3]), number(t[4]))
                                }
                            }
                            continue
                        }
                        else -> throw IllegalArgumentException("Unsupported directive: $head")
                    }
                }

                val scope = current?.scope ?: root
                require(refSyntax.matches(t[0])) { "Invalid component reference" }
                require(scope.components.size < SpiceNetlistCompiler.MAX_COMPONENTS) { "Component limit exceeded" }
                require(scope.refs.add(head)) { "Duplicate component reference" }
                if (head.first() == 'x') {
                    require(t.size >= 3) { "Subcircuit call requires nodes and name" }
                    require(t.size - 2 <= SubcircuitDefinition.MAX_PORTS) { "Too many subcircuit call pins" }
                    require(refSyntax.matches(t.last())) { "Invalid subcircuit name" }
                    val callee = t.last().lowercase(Locale.ROOT)
                    val callNodes = t.subList(1, t.size - 1).map { node(scope, it) }
                    val component = ComponentInstance(head, SubcircuitDefinition.TYPE_ID, t[0], emptyMap(),
                        model = ModelReference(callee, 1, ModelOrigin.PROJECT))
                    scope.components.add(component)
                    scope.calls[component.id] = PendingCall(callee, callNodes)
                    continue
                }
                require(t.size >= 4) { "Invalid, duplicate or excessive component" }
                val pins = linkedMapOf("a" to node(scope, t[1]), "b" to node(scope, t[2]))
                val params = mutableMapOf<String, Double>()
                val type = when (head.first()) {
                    'r', 'c', 'l' -> {
                        require(t.size == 4 || (head.first() != 'r' && t.size == 5 && t[4].startsWith("IC=", true))) { "Unsupported passive syntax" }
                        val (typeId, key, initial) = when (head.first()) {
                            'r' -> Triple("resistor", "resistance", null)
                            'c' -> Triple("capacitor", "capacitance", "initialVoltage")
                            else -> Triple("inductor", "inductance", "initialCurrent")
                        }
                        params[key] = number(t[3])
                        if (t.size == 5 && initial != null) params[initial] = number(t[4].substring(3))
                        typeId
                    }
                    'v', 'i' -> {
                        val args = t.drop(3)
                        var cursor = 0
                        if (args[cursor].equals("dc", true)) {
                            cursor++
                            require(cursor < args.size && !args[cursor].equals("ac", true)) { "DC value required" }
                        }
                        if (cursor < args.size && !args[cursor].equals("ac", true)) params["dc"] = number(args[cursor++])
                        else params["dc"] = 0.0
                        if (cursor < args.size) {
                            require(args[cursor++].equals("ac", true) && cursor < args.size) { "Only DC/AC source values are supported" }
                            params["ac"] = number(args[cursor++])
                        }
                        require(cursor == args.size) { "Invalid source values" }
                        if (head.first() == 'v') "voltage" else "current"
                    }
                    'e', 'g' -> {
                        require(t.size == 6) { "Control nodes and gain required" }
                        pins["cp"] = node(scope, t[3]); pins["cn"] = node(scope, t[4]); params["gain"] = number(t[5])
                        if (head.first() == 'e') "vcvs" else "vccs"
                    }
                    else -> throw IllegalArgumentException("Unsupported element: ${t[0]}")
                }
                scope.components.add(ComponentInstance(head, type, t[0], pins, params))
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("Line ${i + 2}: ${e.message ?: "invalid syntax"}", e)
            }
        }
        require(ended) { if (current != null) "Missing .ends and .end" else "Missing .end" }
        require(current == null) { "Missing .ends" }

        fun resolveCalls(scope: ScopeBuilder) {
            for ((id, call) in scope.calls) {
                val definition = requireNotNull(definitions[call.callee]) { "Unknown subcircuit: ${call.callee}" }
                require(call.nodes.size == definition.pins.size) {
                    "Subcircuit ${definition.name} expects ${definition.pins.size} pins"
                }
                val pins = linkedMapOf<String, String>()
                definition.pins.forEachIndexed { index, pin -> pins[pin] = call.nodes[index] }
                val componentIndex = scope.components.indexOfFirst { it.id == id }
                scope.components[componentIndex] = scope.components[componentIndex].copy(
                    pins = pins, model = ModelReference(definition.name, 1, ModelOrigin.PROJECT)
                )
            }
        }
        resolveCalls(root)
        definitions.values.forEach { resolveCalls(it.scope) }

        fun buildScope(scope: ScopeBuilder, ground: String?): CircuitModel =
            CircuitModel(scope.nodes.map { ElectricalNode(it) }, emptyList(), scope.components.toList(), ground)

        val library = definitions.values.map { definition ->
            val bodyGround = if ("0" in definition.scope.nodes) "0" else null
            SubcircuitDefinition(
                ModelReference(definition.name, 1, ModelOrigin.PROJECT), definition.name,
                definition.pins.map { SubcircuitPort(CircuitPin(it, it), it) },
                buildScope(definition.scope, bodyGround)
            )
        }
        val circuit = CircuitModel(root.nodes.map { ElectricalNode(it) }, emptyList(), root.components.toList(), "0",
            subcircuits = library)
        val request = analysis ?: AnalysisRequest.OperatingPoint
        // Checks grounding, hierarchy, pin mapping, SI ranges and analysis resource limits.
        SpiceNetlistCompiler.compile(circuit, request)
        return Imported(circuit, request)
    }
}
