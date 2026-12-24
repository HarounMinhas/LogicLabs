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

        val components = mutableListOf<ComponentInstance>()
        val nodes = linkedSetOf<String>()
        val refs = mutableSetOf<String>()
        var analysis: AnalysisRequest? = null
        var ended = false
        fun node(token: String): String {
            require(nodeSyntax.matches(token)) { "Invalid node name" }
            val n = token.lowercase(Locale.ROOT)
            nodes.add(n)
            require(nodes.size <= SpiceNetlistCompiler.MAX_NODES) { "Node limit exceeded" }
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
                    if (head == ".end") {
                        require(t.size == 1) { "Invalid .end" }
                        ended = true
                        continue
                    }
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
                        ".dc" -> {
                            require(t.size == 5 && refSyntax.matches(t[1]))
                            AnalysisRequest.DcSweep(t[1].lowercase(Locale.ROOT), number(t[2]), number(t[3]), number(t[4]))
                        }
                        else -> throw IllegalArgumentException("Unsupported directive: $head")
                    }
                    continue
                }

                require(components.size < SpiceNetlistCompiler.MAX_COMPONENTS && refSyntax.matches(t[0]) &&
                    refs.add(head) && t.size >= 4) { "Invalid, duplicate or excessive component" }
                val pins = linkedMapOf("a" to node(t[1]), "b" to node(t[2]))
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
                        pins["cp"] = node(t[3]); pins["cn"] = node(t[4]); params["gain"] = number(t[5])
                        if (head.first() == 'e') "vcvs" else "vccs"
                    }
                    else -> throw IllegalArgumentException("Unsupported element: ${t[0]}")
                }
                components.add(ComponentInstance(head, type, t[0], pins, params))
            } catch (e: IllegalArgumentException) {
                throw IllegalArgumentException("Line ${i + 2}: ${e.message ?: "invalid syntax"}", e)
            }
        }
        require(ended) { "Missing .end" }
        val circuit = CircuitModel(nodes.map { ElectricalNode(it) }, emptyList(), components, "0")
        val request = analysis ?: AnalysisRequest.OperatingPoint
        // Checks grounding, pin mapping, SI ranges and analysis resource limits.
        SpiceNetlistCompiler.compile(circuit, request)
        return Imported(circuit, request)
    }
}
