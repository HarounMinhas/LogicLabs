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
        require(circuit.components.none { it.typeId == SubcircuitDefinition.TYPE_ID && it.id in explicit }) {
            "Subcircuit instances do not accept model bindings"
        }
        require(circuit.ad200 == null) { "AD-200 projects require an explicit simulation projection" }
        circuit.validateStructure()
        val library = circuit.subcircuits.associateBy { it.reference.id }

        val reachable = sortedSetOf<String>()
        fun collect(scope: CircuitModel) {
            for (part in scope.components) {
                if (part.typeId != SubcircuitDefinition.TYPE_ID) continue
                val id = requireNotNull(part.model).id
                if (reachable.add(id)) collect(library.getValue(id).body)
            }
        }
        collect(circuit)
        val definitionOrder = mutableListOf<SubcircuitDefinition>()
        val ordered = mutableSetOf<String>()
        fun order(id: String) {
            if (!ordered.add(id)) return
            val def = library.getValue(id)
            def.body.components
                .filter { it.typeId == SubcircuitDefinition.TYPE_ID }
                .map { requireNotNull(it.model).id }
                .distinct().sorted().forEach(::order)
            definitionOrder.add(def)
        }
        reachable.sorted().forEach(::order)
        val emittedSubcircuits = definitionOrder.withIndex()
            .associate { (index, def) -> def.reference.id to "LL_SUBCKT_${index + 1}" }

        // Bound actual hierarchical expansion, not just source line count.
        val subcircuitCosts = mutableMapOf<String, Long>()
        fun cappedAdd(a: Long, b: Long): Long =
            if (a > MAX_COMPONENTS || b > MAX_COMPONENTS || a + b > MAX_COMPONENTS) MAX_COMPONENTS + 1L else a + b
        fun directCost(part: ComponentInstance): Long = when {
            part.typeId == "potentiometer" -> 2L
            part.typeId == "voltage" && (part.parameters["seriesResistance"] ?: 0.0) != 0.0 -> 2L
            else -> 1L
        }
        fun subcircuitCost(id: String): Long = subcircuitCosts.getOrPut(id) {
            var total = 0L
            for (part in library.getValue(id).body.components) {
                val cost = if (part.typeId == SubcircuitDefinition.TYPE_ID) {
                    1L + subcircuitCost(requireNotNull(part.model).id)
                } else directCost(part)
                total = cappedAdd(total, cost)
            }
            total
        }
        var totalCost = 0L
        for (part in circuit.components) {
            val cost = if (part.typeId == SubcircuitDefinition.TYPE_ID) {
                1L + subcircuitCost(requireNotNull(part.model).id)
            } else directCost(part)
            totalCost = cappedAdd(totalCost, cost)
        }
        require(totalCost <= MAX_COMPONENTS) { "Expanded component limit" }

        val parsedRootLibrary = circuit.localModels.associateBy { it.id to it.version }
            .mapValues { RestrictedSpiceModel.parse(it.value.content) }
        val parsedBodyLibraries = reachable.associateWith { id ->
            library.getValue(id).body.localModels.associateBy { it.id to it.version }
                .mapValues { RestrictedSpiceModel.parse(it.value.content) }
        }
        fun resolveLocal(
            instance: ComponentInstance,
            scopeLibrary: Map<Pair<String, Int>, RestrictedModel>,
            explicitModel: RestrictedModel?
        ): RestrictedModel? {
            if (instance.typeId == SubcircuitDefinition.TYPE_ID) return null
            val ref = instance.model
            val parsedReference = if (ref != null && ref.origin == ModelOrigin.PROJECT) {
                requireNotNull(scopeLibrary[ref.id to ref.version]) { "Unknown local model: ${ref.id}" }
            } else null
            if (explicitModel != null) {
                require(ref == null || ref.origin == ModelOrigin.PROJECT) {
                    "Explicit binding may not override ${ref?.origin ?: "built-in"} model reference"
                }
                if (parsedReference != null) require(explicitModel == parsedReference) { "Conflicting local model binding" }
                return explicitModel
            }
            require(ref == null || ref.origin != ModelOrigin.IMPORTED) {
                "IMPORTED model references are not supported in local model resolution"
            }
            return parsedReference
        }
        val rootResolved = circuit.components.filter { it.typeId != SubcircuitDefinition.TYPE_ID }
            .associate { it.id to resolveLocal(it, parsedRootLibrary, explicit[it.id]) }
        val allDeclarations = rootResolved.values.filterNotNull() + parsedRootLibrary.values +
            parsedBodyLibraries.values.flatMap { it.values }
        val builtinNames = ComponentCatalog.models.keys.map { it.uppercase(Locale.ROOT) }.toSet()
        fun emittedName(model: RestrictedModel) = "LL_LOCAL_${model.name}"
        require(allDeclarations.groupBy { it.name }.values.all { entries -> entries.distinct().size == 1 }) {
            "Conflicting local model name"
        }
        require(allDeclarations.none { it.name in builtinNames || emittedName(it) in builtinNames }) {
            "Local model collides with built-in model"
        }
        require(emittedSubcircuits.values.none { name -> name in builtinNames || allDeclarations.any { emittedName(it) == name } }) {
            "Subcircuit name collides with a model name"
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
        val diagnostics = mutableListOf<String>()
        val models = sortedSetOf<String>()
        val localModels = sortedMapOf<String, RestrictedModel>()
        val elementNames = linkedMapOf<String, String>()
        val vectors = linkedSetOf<String>()
        val adjacency = roots.associateWith { mutableSetOf<String>() }
        val rootLines = mutableListOf<String>()
        val definitionLines = linkedMapOf<String, MutableList<String>>()

        fun bodyNodeNames(def: SubcircuitDefinition): Map<String, String> {
            val bodyNets = def.body.topology().resolveNets()
            val groundRoot = def.body.ground?.let { bodyNets.getValue(it) }
            val portRoots = def.ports.map { bodyNets.getValue(it.nodeId) }
            require(portRoots.toSet().size == portRoots.size) { "Subcircuit ports share a local net" }
            if (groundRoot != null) require(groundRoot !in portRoots) { "Subcircuit port connected to global ground" }
            val rootNames = mutableMapOf<String, String>()
            def.ports.forEachIndexed { i, port -> rootNames[bodyNets.getValue(port.nodeId)] = "p${i + 1}" }
            if (groundRoot != null) rootNames[groundRoot] = "0"
            (bodyNets.values.toSet() - rootNames.keys).sorted().forEachIndexed { i, n -> rootNames[n] = "n${i + 1}" }
            return def.body.nodes.associate { it.id to rootNames.getValue(bodyNets.getValue(it.id)) }
        }

        fun emitScope(
            scope: CircuitModel,
            lines: MutableList<String>,
            isRoot: Boolean,
            nodeMap: Map<String, String>,
            scopeLibrary: Map<Pair<String, Int>, RestrictedModel>
        ) {
            val sourceParent = nodeMap.values.toSet().associateWith { it }.toMutableMap()
            fun sourceRoot(node: String): String {
                var n = node
                while (sourceParent.getValue(n) != n) n = sourceParent.getValue(n)
                return n
            }
            val orderedParts = scope.components.sortedWith(
                compareBy({ it.reference.lowercase(Locale.ROOT) }, { it.id })
            )
            for ((index, instance) in orderedParts.withIndex()) {
                if (instance.typeId == SubcircuitDefinition.TYPE_ID) {
                    val ref = requireNotNull(instance.model)
                    val callee = requireNotNull(library[ref.id]) { "Unknown subcircuit: ${ref.id}" }
                    require(callee.reference == ref) { "Mismatched subcircuit version or origin" }
                    val pins = callee.ports.map { port -> nodeMap.getValue(instance.pins.getValue(port.pin.id)) }
                    val name = "X${index + 1}"
                    if (isRoot) elementNames[instance.id] = name
                    lines.add("$name ${pins.joinToString(" ")} ${emittedSubcircuits.getValue(ref.id)}")
                    if (isRoot) {
                        val connected = instance.pins.values.map { root(it) }
                        for (r in connected) adjacency.getValue(r).addAll(connected)
                    }
                    continue
                }
                val def = requireNotNull(ComponentCatalog.find(instance.typeId)) { "Unsupported component: ${instance.typeId}" }
                require(analysis.kind in def.analyses) { "Unsupported analysis for ${instance.reference}" }
                fun p(id: String) = instance.parameters[id] ?: def.parameters.first { it.id == id }.default
                fun f(id: String) = number(p(id))
                val pins = def.pins.map { nodeMap.getValue(instance.pins.getValue(it.id)) }
                val joined = pins.joinToString(" ")
                val a = pins[0]; val b = pins[1]
                val name = "${def.spiceKind.prefix}${index + 1}"
                if (isRoot) elementNames[instance.id] = name
                val connected = if (isRoot) instance.pins.values.map { root(it) } else emptyList()
                if (isRoot) for (r in connected) adjacency.getValue(r).addAll(connected)
                val local = if (isRoot) rootResolved[instance.id] else resolveLocal(instance, scopeLibrary, null)
                if (local != null) {
                    val expected = RestrictedSpiceModel.expectedType(instance.typeId)
                        ?: throw IllegalArgumentException("Component does not accept a local model")
                    require(local.type == expected) { "Local model type does not match component" }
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
                        sourceParent[ra] = rb
                    }
                    if (isRoot) vectors.add("i($name)")
                }
                when (def.spiceKind) {
                    SpiceKind.RESISTOR -> lines.add("$name $joined ${f("resistance")}")
                    SpiceKind.CAPACITOR -> lines.add("$name $joined ${f("capacitance")} IC=${f("initialVoltage")}")
                    SpiceKind.INDUCTOR -> lines.add("$name $joined ${f("inductance")} IC=${f("initialCurrent")}")
                    SpiceKind.POTENTIOMETER -> {
                        val w = pins[2]
                        lines.add("${name}a $a $w ${number((p("resistance") * p("position")).coerceAtLeast(0.01))}")
                        lines.add("${name}b $w $b ${number((p("resistance") * (1 - p("position"))).coerceAtLeast(0.01))}")
                    }
                    SpiceKind.VOLTAGE -> {
                        val positive = if (p("seriesResistance") == 0.0) a else "ni${index + 1}"
                        lines.add("$name $positive $b DC ${f("dc")} AC ${f("ac")}")
                        if (positive != a) lines.add("Rser${index + 1} $positive $a ${f("seriesResistance")}")
                    }
                    SpiceKind.CURRENT -> lines.add("$name $joined DC ${f("dc")} AC ${f("ac")}")
                    SpiceKind.SINE -> lines.add("$name $joined DC ${f("offset")} AC ${f("ac")} SIN(${f("offset")} ${f("amplitude")} ${f("frequency")})")
                    SpiceKind.PULSE -> {
                        require(p("rise") + p("fall") + p("width") <= p("period")) { "Pulse edges and width exceed period" }
                        lines.add("$name $joined PULSE(${f("low")} ${f("high")} ${f("delay")} ${f("rise")} ${f("fall")} ${f("width")} ${f("period")})")
                    }
                    SpiceKind.DIODE, SpiceKind.BJT, SpiceKind.JFET -> lines.add("$name $joined $model")
                    SpiceKind.MOSFET -> lines.add("$name $joined $model W=1e-5 L=1e-6")
                    SpiceKind.VCVS, SpiceKind.VCCS -> lines.add("$name $joined ${f("gain")}")
                }
            }
        }

        for (def in definitionOrder) {
            val lines = mutableListOf<String>()
            emitScope(def.body, lines, false, bodyNodeNames(def),
                parsedBodyLibraries.getValue(def.reference.id))
            definitionLines[def.reference.id] = lines
        }
        emitScope(circuit, rootLines, true, mappedNodes, parsedRootLibrary)

        val seen = mutableSetOf(ground)
        val pending = ArrayDeque<String>().apply { add(ground) }
        while (pending.isNotEmpty()) for (n in adjacency.getValue(pending.removeFirst())) if (seen.add(n)) pending.add(n)
        if (seen.size != roots.size) diagnostics.add("Floating connected island; ngspice may reject the operating point")
        if (models.isNotEmpty()) diagnostics.add("Semiconductor models are generic, not manufacturer-calibrated")
        if (localModels.isNotEmpty()) diagnostics.add("Local models are user-supplied and not independently calibrated")

        val out = mutableListOf("LogicLabs circuit")
        for (def in definitionOrder) {
            val generated = emittedSubcircuits.getValue(def.reference.id)
            val ports = (1..def.ports.size).joinToString(" ") { "p$it" }
            out.add(".subckt $generated $ports")
            out.addAll(definitionLines.getValue(def.reference.id))
            out.add(".ends $generated")
        }
        out.addAll(rootLines)
        models.forEach { out.add(ComponentCatalog.models.getValue(it)) }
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
