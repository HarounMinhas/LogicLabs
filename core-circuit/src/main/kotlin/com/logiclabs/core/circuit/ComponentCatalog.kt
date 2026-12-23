package com.logiclabs.core.circuit

object ComponentCatalog {
    private fun p(id: String, unit: SiUnit, default: Double, min: Double, max: Double) =
        ComponentParameter(id, unit, default, min, max)
    private val terminals = listOf(CircuitPin("a", "A"), CircuitPin("b", "B"))
    private val polarized = listOf(CircuitPin("a", "Positive/anode", "positive"), CircuitPin("b", "Negative/cathode", "negative"))
    private val controls = polarized + listOf(CircuitPin("cp", "Control +"), CircuitPin("cn", "Control −"))
    private val voltage = p("dc", SiUnit.VOLT, 5.0, -1e4, 1e4)
    private val ac = p("ac", SiUnit.VOLT, 0.0, 0.0, 1e4)
    private val resistance = p("resistance", SiUnit.OHM, 1000.0, 1e-6, 1e12)
    private val sourceResistance = p("seriesResistance", SiUnit.OHM, 0.0, 0.0, 1e12)
    private val definitions = listOf(
        ComponentDefinition("resistor", "Resistor", "Passive", "Ideal linear resistance", terminals,
            listOf(resistance), SpiceKind.RESISTOR),
        ComponentDefinition("capacitor", "Capacitor", "Passive", "Ideal capacitance", terminals,
            listOf(p("capacitance", SiUnit.FARAD, 100e-9, 1e-15, 1.0), p("initialVoltage", SiUnit.VOLT, 0.0, -1e4, 1e4)), SpiceKind.CAPACITOR),
        ComponentDefinition("inductor", "Inductor", "Passive", "Ideal inductance", terminals,
            listOf(p("inductance", SiUnit.HENRY, 1e-3, 1e-12, 1e4), p("initialCurrent", SiUnit.AMPERE, 0.0, -1e4, 1e4)), SpiceKind.INDUCTOR),
        ComponentDefinition("potentiometer", "Potentiometer", "Passive", "Two resistive track sections with 10 mΩ minimum", terminals + CircuitPin("w", "Wiper"),
            listOf(resistance, p("position", SiUnit.RATIO, 0.5, 0.0, 1.0)), SpiceKind.POTENTIOMETER),
        ComponentDefinition("voltage", "Voltage source", "Source", "Ideal DC/AC source with optional series resistance", polarized,
            listOf(voltage, ac, sourceResistance), SpiceKind.VOLTAGE),
        ComponentDefinition("current", "Current source", "Source", "Ideal DC current, positive A to B", polarized,
            listOf(p("dc", SiUnit.AMPERE, 1e-3, -100.0, 100.0), p("ac", SiUnit.AMPERE, 0.0, 0.0, 100.0)), SpiceKind.CURRENT),
        ComponentDefinition("sine", "Sine source", "Source", "Sinusoidal voltage", polarized,
            listOf(p("offset", SiUnit.VOLT, 0.0, -1e4, 1e4), p("amplitude", SiUnit.VOLT, 1.0, 0.0, 1e4),
                p("frequency", SiUnit.HERTZ, 1000.0, 1e-3, 1e9), ac), SpiceKind.SINE),
        ComponentDefinition("pulse", "Pulse source", "Source", "Finite rise/fall times", polarized,
            listOf(p("low", SiUnit.VOLT, 0.0, -1e4, 1e4), p("high", SiUnit.VOLT, 5.0, -1e4, 1e4),
                p("delay", SiUnit.SECOND, 0.0, 0.0, 100.0), p("rise", SiUnit.SECOND, 1e-6, 1e-12, 100.0),
                p("fall", SiUnit.SECOND, 1e-6, 1e-12, 100.0), p("width", SiUnit.SECOND, 0.0005, 1e-12, 100.0),
                p("period", SiUnit.SECOND, 0.001, 1e-12, 100.0)), SpiceKind.PULSE),
        ComponentDefinition("diode", "Silicon diode", "Semiconductor", "Illustrative exponential diode; not a vendor model", polarized, emptyList(), SpiceKind.DIODE, modelId = "LL_D"),
        ComponentDefinition("led", "LED", "Semiconductor", "Illustrative LED; not calibrated", polarized, emptyList(), SpiceKind.DIODE, modelId = "LL_LED"),
        ComponentDefinition("npn", "NPN", "Semiconductor", "Generic illustrative BJT", listOf(CircuitPin("c", "Collector"), CircuitPin("b", "Base"), CircuitPin("e", "Emitter")), emptyList(), SpiceKind.BJT, modelId = "LL_NPN"),
        ComponentDefinition("pnp", "PNP", "Semiconductor", "Generic illustrative BJT", listOf(CircuitPin("c", "Collector"), CircuitPin("b", "Base"), CircuitPin("e", "Emitter")), emptyList(), SpiceKind.BJT, modelId = "LL_PNP"),
        ComponentDefinition("nmos", "NMOS", "Semiconductor", "Illustrative level-1 MOSFET, explicit bulk", listOf(CircuitPin("d", "Drain"), CircuitPin("g", "Gate"), CircuitPin("s", "Source"), CircuitPin("b", "Bulk")), emptyList(), SpiceKind.MOSFET, modelId = "LL_NMOS"),
        ComponentDefinition("pmos", "PMOS", "Semiconductor", "Illustrative level-1 MOSFET, explicit bulk", listOf(CircuitPin("d", "Drain"), CircuitPin("g", "Gate"), CircuitPin("s", "Source"), CircuitPin("b", "Bulk")), emptyList(), SpiceKind.MOSFET, modelId = "LL_PMOS"),
        ComponentDefinition("njfet", "N-JFET", "Semiconductor", "Illustrative JFET", listOf(CircuitPin("d", "Drain"), CircuitPin("g", "Gate"), CircuitPin("s", "Source")), emptyList(), SpiceKind.JFET, modelId = "LL_NJFET"),
        ComponentDefinition("vcvs", "Controlled voltage", "Source", "Ideal voltage-controlled voltage source", controls,
            listOf(p("gain", SiUnit.RATIO, 1.0, -1e6, 1e6)), SpiceKind.VCVS),
        ComponentDefinition("vccs", "Controlled current", "Source", "Ideal transconductance source (A/V)", controls,
            listOf(p("gain", SiUnit.RATIO, 1e-3, -1e6, 1e6)), SpiceKind.VCCS)
    )
    private val byId = definitions.associateBy { it.typeId }
    fun all(): List<ComponentDefinition> = definitions.toList()
    fun find(id: String): ComponentDefinition? = byId[id]

    internal val models = mapOf(
        "LL_D" to ".model LL_D D(IS=1e-14 N=1 RS=2)",
        "LL_LED" to ".model LL_LED D(IS=1e-20 N=2 RS=10)",
        "LL_NPN" to ".model LL_NPN NPN(IS=1e-14 BF=100 VAF=100)",
        "LL_PNP" to ".model LL_PNP PNP(IS=1e-14 BF=100 VAF=100)",
        "LL_NMOS" to ".model LL_NMOS NMOS(LEVEL=1 VTO=2 KP=0.02 LAMBDA=0.02)",
        "LL_PMOS" to ".model LL_PMOS PMOS(LEVEL=1 VTO=-2 KP=0.01 LAMBDA=0.02)",
        "LL_NJFET" to ".model LL_NJFET NJF(VTO=-2 BETA=0.001)"
    )
}
