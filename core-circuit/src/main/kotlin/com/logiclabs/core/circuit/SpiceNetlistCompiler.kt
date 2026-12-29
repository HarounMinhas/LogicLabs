package com.logiclabs.core.circuit

import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.log10

data class SpiceNetlist(
    val lines: List<String>,
    val nodeNames: Map<String, String>,
    val componentNames: Map<String, String>,
    val vectors: List<String>,
    val diagnostics: List<String>
) {
    fun text(): String = lines.joinToString("\n", postfix = "\n")
}

/** Compiler accepts only structured, bounded, catalog-backed input, never raw SPICE commands. */
object SpiceNetlistCompiler {
    const val MAX_COMPONENTS = 512
    const val MAX_NODES = 1024
    const val MAX_SAMPLES = 100_000
    private fun number(x: Double) = EngineeringUnits.spice(x)

    fun compile(circuit: CircuitModel, analysis: AnalysisRequest): SpiceNetlist =
        compileWithLocalModels(circuit, analysis, emptyMap())

    /** Explicit per-component bindings; every declaration is parsed before it can reach SPICE. */
    fun compileWithLocalModels(circuit: CircuitModel, analysis: AnalysisRequest, bindings: Map<String, String>): SpiceNetlist {
        require(bindings.size <= MAX_COMPONENTS) { "Too many model bindings" }
        val explicit = bindings.mapValues { RestrictedSpiceModel.parse(it.value) }
        require(circuit.components.map { it.id }.toSet().containsAll(explicit.keys)) { "Unknown model binding component" }
        require(circuit.ad200 == null) { "AD-200 projects require an explicit simulation projection" }
        require(circuit.subcircuits.isEmpty()) {
            "Subcircuit compilation is not supported"
        }
        circuit.validateStructure()
        val localLibrary = circuit.localModels.associateBy { it.id to it.version }
        val parsedLibrary = localLibrary.mapValues { RestrictedSpiceModel.parse(it.value.content) }
        val parsed = linkedMapOf<String, RestrictedModel>()
        for (instance in circuit.components) {
            val explicitModel = explicit[instance.id]
            val reference = instance.model?.takeIf { origin -> origin == ModelOrigin.PROJECT }
            // Prevent explicit bindings from silently overriding existing built-in or conflicting model references.
            // Permit identical compatible references only: the explicit binding's model name must match the
            // component's existing model ID. IMPORTED origins are always rejected; PROJECT and BUILT_IN
            // models may only be overridden by an explicit binding referencing the identical model name.
            if (instance.model != null) {
                if (instance.model.origin == ModelOrigin.IMPORTED && explicitModel != null) {
                    throw IllegalArgumentException("Explicit binding may not override IMPORTED model reference ${instance.model.id}")
                }
                // Identical compatible reference: explicit binding model name must match existing model ID
                if (explicitModel != null && explicitModel.name != instance.model.id) {
                    throw IllegalArgumentException("Explicit binding ${explicitModel.name} conflicts with existing model ${instance.model.id}")
                }
            }
            if (reference != null) {
                if (reference.origin != ModelOrigin.PROJECT) {
                    throw IllegalArgumentException("IMPORTED model references are not supported in local model resolution")
                }
                val parsedLocal = requireNotNull(parsedLibrary[reference.id to reference.version]) {
                    "Unknown local model: ${reference.id}"
                }
                if (explicitModel != null) require(explicitModel == parsedLocal) { "Conflicting local model binding" }
                parsed[instance.id] = parsedLocal
            } else if (explicitModel != null) parsed[instance.id] = explicitModel
        }
        val allDeclarations = parsed.values + parsedLibrary.values
        val builtinNames = ComponentCatalog.models.keys.map { it.uppercase(Locale.ROOT) }.toSet()
        require(allDeclarations.groupBy { it.name }.values.all { entries -> entries.distinct().size == 1 }) {
            "Conflicting local model name"
        }
        fun emittedName(model: RestrictedModel) = "LL_LOCAL_${model.name}"
        require(allDeclarations.none { it.name in builtinNames || emittedName(it) in builtinNames }) {
            "Local model collides with built-in model"
        }
        require(circuit.components.isNotEmpty()) { "Empty circuit" }
        val nodes = circuit.nodes.map { it.id }
        require(circuit.ground != null) { "Explicit reference ground required" }

        val nets = circuit.topology().resolveNets()
        fun root(id: String) = nets.getValue(id)
        val ground = root(circuit.ground)
        val used = circuit.components.flatMap { it.pins.values }.toSet()
        val roots = used.map { root(it) }.toSet()
        require(ground in roots) { "Ground is not connected to a component" }
        val names = (roots - ground).sorted().mapIndexed { i, n -> n to "n${i + 1}" }.toMap() + (ground to "0")
        val mappedNodes = nodes.mapNotNull { n -> names[root(n)]?.let { n to it } }.toMap()
        val out = mutableListOf("LogicLabs circuit")
        val diagnostics = mutableListOf<String>()
        val models = sortedSetOf<String>()
        val localModels = sortedMapOf<String, RestrictedModel>()
        val elementNames = linkedMapOf<String, String>()
        val vectors = linkedSetOf<String>()
        val adjacency = roots.associateWith { mutableSetOf<String>() }
        var expanded = 0
        // Independent ideal voltage sources in a closed loop produce an
        // underdetermined branch current (even if their voltages agree).
        val idealSourceParent = names.values.associateWith { it }.toMutableMap()
        fun sourceRoot(node: String): String {
            var n = node
            while (idealSourceParent.getValue(n) != n) n = idealSourceParent.getValue(n)
            return n
        }

        for ((index, instance) in circuit.components.sortedWith(compareBy({ it.reference.lowercase(Locale.ROOT) }, { it.id })).withIndex()) {
            val def = requireNotNull(ComponentCatalog.find(instance.typeId)) { "Unsupported component: ${instance.typeId}" }
            require(analysis.kind in def.analyses) { "Unsupported analysis for ${instance.reference}" }
            fun p(id: String) = instance.parameters[id] ?: def.parameters.first { it.id == id }.default
            fun f(id: String) = number(p(id))
            val pins = def.pins.map { mappedNodes.getValue(instance.pins.getValue(it.id)) }
            val joined = pins.joinToString(" ")
            val a = pins[0]; val b = pins[1]
            val name = "${def.spiceKind.prefix}${index + 1}"
            elementNames[instance.id] = name
            val connected = instance.pins.values.map { root(it) }
            // Connectivity warning is topological, not a DC path/convergence guarantee.
            for (r in connected) adjacency.getValue(r).addAll(connected)
            val local = parsed[instance.id]
            if (local != null) {
                val expectedType = when (instance.typeId) {
                    "diode", "led" -> "D"
                    "npn" -> "NPN"; "pnp" -> "PNP"; "nmos" -> "NMOS"; "pmos" -> "PMOS"; "njfet" -> "NJF"
                    else -> throw IllegalArgumentException("Component does not accept a local model")
                }
                require(local.type == expectedType) { "Local model type does not match component" }
                localModels[local.name] = local
            }
            val model = local?.let { emittedName(it) } ?: def.modelId
            if (local == null && model != null) models.add(model)
            if (def.spiceKind in setOf(SpiceKind.VOLTAGE, SpiceKind.SINE, SpiceKind.PULSE, SpiceKind.VCVS)) {
                val resistance = instance.parameters["seriesResistance"] ?: 0.0
                require(a != b || resistance > 0) { "Shorted ideal voltage source: ${instance.reference}" }
                if (def.spiceKind != SpiceKind.VCVS && resistance == 0.0) {
                    val ra = sourceRoot(a); val rb = sourceRoot(b)
                    require(ra != rb) { "Loop of ideal voltage sources: ${instance.reference}" }
                    idealSourceParent[ra] = rb
                }
                vectors.add("i($name)")
            }
            when (def.spiceKind) {
                SpiceKind.RESISTOR -> out.add("$name $joined ${f("resistance")}")
                SpiceKind.CAPACITOR -> out.add("$name $joined ${f("capacitance")} IC=${f("initialVoltage")}")
                SpiceKind.INDUCTOR -> out.add("$name $joined ${f("inductance")} IC=${f("initialCurrent")}")
                SpiceKind.POTENTIOMETER -> {
                    val w = pins[2]
                    out.add("${name}a $a $w ${number((p("resistance") * p("position")).coerceAtLeast(0.01))}")
                    out.add("${name}b $w $b ${number((p("resistance") * (1 - p("position"))).coerceAtLeast(0.01))}")
                    expanded++
                }
                SpiceKind.VOLTAGE -> {
                    val positive = if (p("seriesResistance") == 0.0) a else "ni${index + 1}"
                    out.add("$name $positive $b DC ${f("dc")} AC ${f("ac")}")
                    if (positive != a) {
                        out.add("Rser${index + 1} $positive $a ${f("seriesResistance")}")
                        expanded++
                    }
                }
                SpiceKind.CURRENT -> out.add("$name $joined DC ${f("dc")} AC ${f("ac")}")
                SpiceKind.SINE -> out.add("$name $joined DC ${f("offset")} AC ${f("ac")} SIN(${f("offset")} ${f("amplitude")} ${f("frequency")})")
                SpiceKind.PULSE -> {
                    require(p("rise") + p("fall") + p("width") <= p("period")) { "Pulse edges and width exceed period" }
                    out.add("$name $joined PULSE(${f("low")} ${f("high")} ${f("delay")} ${f("rise")} ${f("fall")} ${f("width")} ${f("period")})")
                }
                SpiceKind.DIODE, SpiceKind.BJT, SpiceKind.JFET -> out.add("$name $joined $model")
                SpiceKind.MOSFET -> out.add("$name $joined $model W=1e-5 L=1e-6")
                SpiceKind.VCVS, SpiceKind.VCCS -> out.add("$name $joined ${f("gain")}")
            }
        }
        require(circuit.components.size + expanded <= MAX_COMPONENTS) { "Expanded component limit" }
        val seen = mutableSetOf(ground)
        val pending = ArrayDeque<String>().apply { add(ground) }
        while (pending.isNotEmpty()) for (n in adjacency.getValue(pending.removeFirst())) if (seen.add(n)) pending.add(n)
        if (seen.size != roots.size) diagnostics.add("Floating connected island; ngspice may reject the operating point")
        if (models.isNotEmpty()) diagnostics.add("Semiconductor models are generic, not manufacturer-calibrated")
        models.forEach { out.add(ComponentCatalog.models.getValue(it)) }
        if (localModels.isNotEmpty()) diagnostics.add("Local models are user-supplied and not independently calibrated")
        localModels.values.forEach { local ->
            val parameters = local.parameters.entries.joinToString(" ") { (key, value) -> "$key=${number(value)}" }
            out.add(".model ${emittedName(local)} ${local.type}($parameters)")
        }
        for (n in names.values.sorted()) if (n != "0") vectors.add("v($n)")
        require(vectors.isNotEmpty()) { "No result vectors" }
        out.add(".save " + vectors.joinToString(" "))
        out.add(analysisLine(analysis, circuit, elementNames))
        out.add(".end")
        return SpiceNetlist(out.toList(), mappedNodes, elementNames, vectors.toList(), diagnostics)
    }

    private fun analysisLine(request: AnalysisRequest, circuit: CircuitModel, names: Map<String, String>): String = when (request) {
        is AnalysisRequest.DigitalSteps -> throw IllegalArgumentException("Digital steps are not SPICE analyses")
        AnalysisRequest.OperatingPoint -> ".op"
        is AnalysisRequest.Transient -> {
            require(listOf(request.step, request.stop, request.maxStep).all { it.isFinite() && it > 0 }) { "Invalid transient time" }
            require(request.stop <= 100 && request.step <= request.stop && request.maxStep <= request.stop &&
                request.stop / minOf(request.step, request.maxStep) <= MAX_SAMPLES) { "Transient exceeds sample/time limits" }
            ".tran ${number(request.step)} ${number(request.stop)} 0 ${number(request.maxStep)}" +
                if (request.useInitialConditions) " UIC" else ""
        }
        is AnalysisRequest.AcSweep -> {
            require(request.startHz.isFinite() && request.stopHz.isFinite() && request.startHz > 0 &&
                request.startHz >= 1e-12 && request.stopHz >= request.startHz && request.stopHz <= 1e12 && request.points in 1..MAX_SAMPLES) { "Invalid AC sweep" }
            val ratio = request.stopHz / request.startHz
            val estimated = when (request.scale) {
                SweepScale.LINEAR -> request.points.toDouble()
                SweepScale.DECADE -> request.points * log10(ratio) + 1
                SweepScale.OCTAVE -> request.points * log2(ratio) + 1
            }
            require(estimated <= MAX_SAMPLES) { "AC sweep exceeds sample limit" }
            val scale = when (request.scale) { SweepScale.LINEAR -> "lin"; SweepScale.DECADE -> "dec"; SweepScale.OCTAVE -> "oct" }
            ".ac $scale ${request.points} ${number(request.startHz)} ${number(request.stopHz)}"
        }
        is AnalysisRequest.DcSweep -> {
            val source = circuit.components.singleOrNull { it.id == request.sourceId }
            require(source != null && source.typeId in setOf("voltage", "current")) { "Sweep requires an independent DC source" }
            val dc = requireNotNull(ComponentCatalog.find(source.typeId)).parameters.single { it.id == "dc" }
            require(listOf(request.start, request.stop, request.step).all { it.isFinite() } &&
                request.step != 0.0 && request.start in dc.minimum..dc.maximum &&
                request.stop in dc.minimum..dc.maximum) { "DC sweep exceeds source range" }
            val intervals = (request.stop - request.start) / request.step
            require(intervals >= 0 && intervals < MAX_SAMPLES &&
                request.start + request.step != request.start &&
                request.stop - request.step != request.stop &&
                abs(request.step) <= dc.maximum - dc.minimum) { "Invalid or oversized DC sweep" }
            ".dc ${names.getValue(request.sourceId)} ${number(request.start)} ${number(request.stop)} ${number(request.step)}"
        }
    }
}
