package com.logiclabs.core.circuit

import org.junit.Assert.*
import org.junit.Test

class SpiceCompilerTest {
    private fun instance(id: String, kind: String, ref: String, a: String, b: String, vararg p: Pair<String, Double>) =
        ComponentInstance(id, kind, ref, mapOf("a" to a, "b" to b), p.toMap())

    private fun divider() = CircuitModel(
        listOf("g", "in", "out", "alias").map { ElectricalNode(it) },
        listOf(CircuitConnection("out", "alias")),
        listOf(instance("b", "voltage", "V1", "in", "g", "dc" to 10.0),
            instance("r1", "resistor", "R1", "in", "out"),
            instance("r2", "resistor", "R2", "alias", "g")), "g")

    @Test fun dividerGoldenAndOrderIndependence() {
        val c = divider()
        val compiled = SpiceNetlistCompiler.compile(c, AnalysisRequest.OperatingPoint)
        assertEquals("""LogicLabs circuit
R1 n2 n1 1000.0
R2 n1 0 1000.0
V3 n2 0 DC 10.0 AC 0
.save i(V3) v(n1) v(n2)
.op
.end
""", compiled.text())
        assertEquals(compiled.text(), SpiceNetlistCompiler.compile(c.copy(
            nodes = c.nodes.reversed(), connections = c.connections.reversed(), components = c.components.reversed()),
            AnalysisRequest.OperatingPoint).text())
        assertEquals(compiled.nodeNames["out"], compiled.nodeNames["alias"])
    }

    @Test fun unitsAndLocale() {
        val previous = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.FRANCE)
            for ((input, expected) in mapOf("4.7k" to 4700.0, "1M" to 1e6, "2.2m" to .0022, "100n" to 1e-7, "10u" to 1e-5, "1p" to 1e-12))
                assertEquals(expected, EngineeringUnits.parse(input), expected * 1e-12)
            assertFalse(EngineeringUnits.spice(1e6).contains("M"))
            assertThrows(IllegalArgumentException::class.java) { EngineeringUnits.parse("1,2k") }
            assertThrows(IllegalArgumentException::class.java) { EngineeringUnits.parse("NaN") }
            assertThrows(IllegalArgumentException::class.java) { EngineeringUnits.parse("1e999") }
        } finally { java.util.Locale.setDefault(previous) }
    }

    @Test fun analysesAndSourceMapping() {
        val c = divider()
        assertTrue(SpiceNetlistCompiler.compile(c, AnalysisRequest.Transient(.01, 1.0, .01, true)).text().contains(".tran 0.01 1.0 0 0.01 UIC"))
        assertTrue(SpiceNetlistCompiler.compile(c, AnalysisRequest.AcSweep(SweepScale.DECADE, 20, 1.0, 1000.0)).text().contains(".ac dec 20 1.0 1000.0"))
        assertTrue(SpiceNetlistCompiler.compile(c, AnalysisRequest.DcSweep("b", 0.0, 5.0, .1)).text().contains(".dc V3 0 5.0 0.1"))
    }

    @Test fun refusesUntrustedAndOversizedInput() {
        val c = divider()
        for (invalid in listOf(
            c.copy(ground = null),
            c.copy(components = c.components + c.components.first()),
            c.copy(components = c.components.map { it.copy(reference = "R1\n.control") }),
            c.copy(components = c.components.map { it.copy(parameters = mapOf("not-a-parameter" to 1.0)) }),
            c.copy(components = c.components.map { it.copy(model = ModelReference("../evil")) }),
            c.copy(connections = c.connections + CircuitConnection("g", "in"))
        )) assertThrows(IllegalArgumentException::class.java) { SpiceNetlistCompiler.compile(invalid, AnalysisRequest.OperatingPoint) }
        assertThrows(IllegalArgumentException::class.java) { SpiceNetlistCompiler.compile(c, AnalysisRequest.Transient(1e-12, 1.0)) }
        assertThrows(IllegalArgumentException::class.java) { SpiceNetlistCompiler.compile(c, AnalysisRequest.DcSweep("b", 0.0, 1.0, 0.0)) }
    }

    @Test fun semiconductorAndPotentiometerMapping() {
        val nodes = listOf("a", "b", "w", "g").map { ElectricalNode(it) }
        val c = CircuitModel(nodes, emptyList(), listOf(
            ComponentInstance("d", "led", "D1", mapOf("a" to "a", "b" to "g")),
            ComponentInstance("p", "potentiometer", "R1", mapOf("a" to "a", "b" to "g", "w" to "w"),
                mapOf("resistance" to 10000.0, "position" to .25)),
            ComponentInstance("q", "npn", "Q1", mapOf("c" to "a", "b" to "b", "e" to "g"))
        ), "g")
        val n = SpiceNetlistCompiler.compile(c, AnalysisRequest.OperatingPoint)
        assertTrue(n.text().contains(".model LL_LED D("))
        assertTrue(n.text().contains(".model LL_NPN NPN("))
        assertTrue(n.text().contains("R3a n1 n3 2500.0"))
        assertTrue(n.text().contains("R3b n3 0 7500.0"))
    }
    @Test fun dcSweepRespectsSourceTypeAndRepresentableStep() {
        val c = divider().copy(components = divider().components.map {
            if (it.id == "b") it.copy(typeId = "current", parameters = mapOf("dc" to 0.01)) else it
        })
        assertTrue(SpiceNetlistCompiler.compile(c, AnalysisRequest.DcSweep("b", -0.01, 0.01, 0.001)).text().contains(".dc I3"))
        for (request in listOf(
            AnalysisRequest.DcSweep("b", 0.0, 101.0, 1.0),
            AnalysisRequest.DcSweep("b", 100.0, 100.0, 1e-20),
            AnalysisRequest.DcSweep("b", 1.0, 0.0, 0.1)
        )) assertThrows(IllegalArgumentException::class.java) { SpiceNetlistCompiler.compile(c, request) }
    }

    @Test fun rejectsIdealVoltageSourceLoopsButAllowsSeriesResistance() {
        val c = divider()
        val second = instance("v2", "voltage", "V2", "in", "g", "dc" to 10.0)
        assertThrows(IllegalArgumentException::class.java) {
            SpiceNetlistCompiler.compile(c.copy(components = c.components + second), AnalysisRequest.OperatingPoint)
        }
        val safe = second.copy(parameters = second.parameters + ("seriesResistance" to 1.0))
        assertTrue(SpiceNetlistCompiler.compile(c.copy(components = c.components + safe),
            AnalysisRequest.OperatingPoint).text().contains("Rser"))
        val loop = c.copy(components = c.components + listOf(
            instance("v2", "voltage", "V2", "in", "out"),
            instance("v3", "voltage", "V3", "out", "g")
        ))
        assertThrows(IllegalArgumentException::class.java) { SpiceNetlistCompiler.compile(loop, AnalysisRequest.OperatingPoint) }
    }

    @Test fun rejectsExtremeAcStartEvenForLinearSweep() {
        assertThrows(IllegalArgumentException::class.java) {
            SpiceNetlistCompiler.compile(divider(), AnalysisRequest.AcSweep(SweepScale.LINEAR, 2, Double.MIN_VALUE, 1.0))
        }
    }
    @Test fun circuitBoundLocalModelsCompileAfterRestrictedValidation() {
        val base = CircuitModel(listOf("g", "out").map(::ElectricalNode), emptyList(), listOf(
            ComponentInstance("d", "diode", "D1", mapOf("a" to "out", "b" to "g")),
            instance("v", "voltage", "V1", "out", "g", "dc" to 0.5)
        ), "g")
        val model = CircuitLocalModel("custom", 2, "User entry", ".model Custom D(IS=1e-14 N=2 RS=10)")
        val bound = base.copy(
            components = base.components.map { if (it.id == "d") it.copy(
                model = ModelReference("custom", 2, ModelOrigin.PROJECT)) else it },
            localModels = listOf(model)
        )
        val compiled = SpiceNetlistCompiler.compile(bound, AnalysisRequest.OperatingPoint)
        assertTrue(compiled.text().contains(".model LL_LOCAL_CUSTOM D(IS=1.0E-14 N=2.0 RS=10.0)"))
        assertFalse(compiled.text().contains(".model LL_D"))
        assertTrue(compiled.text().contains(" LL_LOCAL_CUSTOM"))
        val withUnused = bound.copy(localModels = bound.localModels +
            CircuitLocalModel("unused", 1, "Library", ".model Unused D(IS=1e-12)"))
        assertTrue(SpiceNetlistCompiler.compile(withUnused, AnalysisRequest.OperatingPoint)
            .lines.none { it.contains("UNUSED") })
        val invalid = listOf(
            bound.copy(components = bound.components.map { if (it.id == "d") it.copy(
                model = ModelReference("custom", 1, ModelOrigin.PROJECT)) else it }),
            bound.copy(localModels = listOf(model.copy(content = ".include file"))),
            bound.copy(localModels = listOf(model.copy(content = ".model Custom NPN(IS=1)"))),
            bound.copy(localModels = listOf(model.copy(content = ".model LL_D D(IS=1)"))),
            bound.copy(localModels = listOf(model, model.copy(id = "other", version = 1, content = ".model Custom D(IS=2e-14)")))
        )
        invalid.forEach { assertThrows(IllegalArgumentException::class.java) {
            SpiceNetlistCompiler.compile(it, AnalysisRequest.OperatingPoint)
        } }
    }

    @Test fun explicitLocalModelBindingsAreValidatedAndCanonicallyCompiled() {
        val c = CircuitModel(listOf("g", "out").map(::ElectricalNode), emptyList(), listOf(
            ComponentInstance("d", "diode", "D1", mapOf("a" to "out", "b" to "g")),
            instance("v", "voltage", "V1", "out", "g", "dc" to 0.5)
        ), "g")
        val compiled = SpiceNetlistCompiler.compileWithLocalModels(c, AnalysisRequest.OperatingPoint,
            mapOf("d" to ".model Custom D(IS=1e-14 N=2 RS=10)"))
        assertTrue(compiled.text().contains(".model LL_LOCAL_CUSTOM D(IS=1.0E-14 N=2.0 RS=10.0)"))
        assertFalse(compiled.text().contains(".model LL_D"))
        assertTrue(compiled.text().contains(" LL_LOCAL_CUSTOM"))
        val invalid = listOf(mapOf("missing" to ".model X D(IS=1)"),
            mapOf("d" to ".model LL_D D(IS=1)"), mapOf("d" to ".model X NPN(IS=1)"),
            mapOf("d" to ".model X D(IS=1)\n.control"), mapOf("v" to ".model X D(IS=1)"))
        invalid.forEach { assertThrows(IllegalArgumentException::class.java) {
            SpiceNetlistCompiler.compileWithLocalModels(c, AnalysisRequest.OperatingPoint, it)
        } }
        val two = c.copy(components = c.components + ComponentInstance("d2", "diode", "D2", mapOf("a" to "out", "b" to "g")))
        val same = mapOf("d" to ".model X D(IS=1e-14)", "d2" to ".model X D(IS=1e-14)")
        assertEquals(1, SpiceNetlistCompiler.compileWithLocalModels(two, AnalysisRequest.OperatingPoint, same)
            .lines.count { it.startsWith(".model LL_LOCAL_X ") })
        assertThrows(IllegalArgumentException::class.java) {
            SpiceNetlistCompiler.compileWithLocalModels(two, AnalysisRequest.OperatingPoint,
                same + ("d2" to ".model x D(IS=2e-14)"))
        }
    }
}
