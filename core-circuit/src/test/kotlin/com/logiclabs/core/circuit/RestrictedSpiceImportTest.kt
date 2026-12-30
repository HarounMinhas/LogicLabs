package com.logiclabs.core.circuit

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class RestrictedSpiceImportTest {
    @Test fun dividerAndUnits() {
        val parsed = RestrictedSpiceImport.parse("Divider\nV1 IN 0 DC 10\nR1 In out 1MEG\nR2 OUT 0 1meg\n.op\n.end")
        assertEquals(1e6, parsed.circuit.components[1].parameters.getValue("resistance"), 0.0)
        assertEquals(0.001, RestrictedSpiceImport.number("1M"), 0.0)
        assertEquals(3, parsed.circuit.nodes.size)
        val netlist = SpiceNetlistCompiler.compile(parsed.circuit, parsed.analysis)
        assertTrue(netlist.lines.contains(".op"))
        assertTrue(netlist.lines.any { it.startsWith("R") && it.endsWith("1000000.0") })
    }

    @Test fun transientAndSweep() {
        val rc = RestrictedSpiceImport.parse("RC\nV1 a 0 5\nR1 a b 10k\nC1 b 0 100u IC=0\n.tran 1m 1 0 1m UIC\n.end")
        assertEquals(AnalysisRequest.Transient(.001, 1.0, .001, true), rc.analysis)
        val dc = RestrictedSpiceImport.parse("DC\nVSupply a 0 5\nR1 a 0 1k\n.dc VSUPPLY 0 5 .1\n.end")
        assertEquals(AnalysisRequest.DcSweep("vsupply", 0.0, 5.0, .1), dc.analysis)
        val ac = RestrictedSpiceImport.parse("AC\nV1 a 0 AC 1\nR1 a b 1k\nC1 b 0 1u\n.ac dec 20 1 1k\n.end")
        assertEquals(0.0, ac.circuit.components.first().parameters.getValue("dc"), 0.0)
        assertEquals(AnalysisRequest.AcSweep(SweepScale.DECADE, 20, 1.0, 1e3), ac.analysis)
    }

    @Test fun rejectsUnsafeDirectivesAndSyntax() {
        val malicious = listOf(".control\nshell echo hi\n.endc", ".include ../../etc/passwd", ".lib file p", ".model x d()", ".subckt x a b", "B1 a 0 v=1", "+ shell", ".tran 1n 100", ".op\n.op", "R2 a 0 NaN", "R2 a 0 1e309", "R1 a 0 20")
        for (line in malicious) assertThrows(line, IllegalArgumentException::class.java) {
            RestrictedSpiceImport.parse("Title\nV1 a 0 1\nR1 a 0 1k\n$line\n.end")
        }
    }

    @Test fun rejectsMissingGroundAndEnd() {
        assertThrows(IllegalArgumentException::class.java) { RestrictedSpiceImport.parse("Title\nR1 a b 1k\n.end") }
        assertThrows(IllegalArgumentException::class.java) { RestrictedSpiceImport.parse("Title\nR1 a 0 1k") }
        assertThrows(IllegalArgumentException::class.java) { RestrictedSpiceImport.parse("Title\nR1 a 0 1k\n.end\nV1 a 0 1") }
    }

    @Test fun boundsReadsAndComponentCounts() {
        assertThrows(IllegalArgumentException::class.java) {
            RestrictedSpiceImport.read(ByteArrayInputStream(ByteArray(RestrictedSpiceImport.MAX_BYTES + 1)))
        }
        val oversized = (1..513).joinToString("\n") { "R$it a 0 1k" }
        assertThrows(IllegalArgumentException::class.java) { RestrictedSpiceImport.parse("Title\n$oversized\n.end") }
    }
    @Test fun subcircuitParsingMapsPinsAndCompilesGoldenNetlist() {
        val parsed = RestrictedSpiceImport.parse("""
Divider subcircuit
.subckt DIVIDER in out
Rtop in mid 1k
Rbot mid out 2k
.ends divider
V1 src 0 DC 10
Xload src load DIVIDER
Rload load 0 1k
.op
.end
""".trimIndent())
        val definition = parsed.circuit.subcircuits.single()
        assertEquals("divider", definition.reference.id)
        assertEquals(listOf("in", "out"), definition.ports.map { it.pin.id })
        assertTrue(definition.body.ground == null)
        assertEquals(2, definition.body.components.size)
        val call = parsed.circuit.components.single { it.typeId == SubcircuitDefinition.TYPE_ID }
        assertEquals("xload", call.id)
        assertEquals("Xload", call.reference)
        assertEquals(ModelReference("divider", 1, ModelOrigin.PROJECT), call.model)
        assertEquals(mapOf("in" to "src", "out" to "load"), call.pins)
        val netlist = SpiceNetlistCompiler.compile(parsed.circuit, parsed.analysis)
        assertEquals("""LogicLabs circuit
.subckt LL_SUBCKT_1 p1 p2
R1 n1 p2 2000.0
R2 p1 n1 1000.0
.ends LL_SUBCKT_1
R1 n1 0 1000.0
V2 n2 0 DC 10.0 AC 0
X3 n2 n1 LL_SUBCKT_1
.save i(V2) v(n1) v(n2)
.op
.end
""", netlist.text())
    }

    @Test fun nestedSubcircuitsDeduplicateAndUseGlobalGroundWhenReferenced() {
        val parsed = RestrictedSpiceImport.parse("""
Cascade
.subckt inner a b
R1 a b 1k
.ends inner
.subckt outer a b
X1 a mid inner
X2 mid b inner
.ends
V1 in 0 DC 10
X1 in out outer
R1 out 0 1k
.op
.end
""".trimIndent())
        val netlist = SpiceNetlistCompiler.compile(parsed.circuit, parsed.analysis)
        assertEquals("""LogicLabs circuit
.subckt LL_SUBCKT_1 p1 p2
R1 p1 p2 1000.0
.ends LL_SUBCKT_1
.subckt LL_SUBCKT_2 p1 p2
X1 p1 n1 LL_SUBCKT_1
X2 n1 p2 LL_SUBCKT_1
.ends LL_SUBCKT_2
R1 n2 0 1000.0
V2 n1 0 DC 10.0 AC 0
X3 n1 n2 LL_SUBCKT_2
.save i(V2) v(n1) v(n2)
.op
.end
""", netlist.text())
        assertEquals(2, netlist.lines.count { it.startsWith(".subckt ") })

        val grounded = RestrictedSpiceImport.parse("""
Ground subcircuit
.subckt load a
R1 a 0 1k
.ends load
V1 in 0 5
Rtop in out 1k
X1 out load
.op
.end
""".trimIndent())
        val body = grounded.circuit.subcircuits.single().body
        assertEquals("0", body.ground)
        val groundedNetlist = SpiceNetlistCompiler.compile(grounded.circuit, grounded.analysis)
        assertTrue(groundedNetlist.lines.contains("R1 p1 0 1000.0"))
        assertTrue(groundedNetlist.lines.contains(".subckt LL_SUBCKT_1 p1"))
    }

    @Test fun rejectsInvalidAndRecursiveSubcircuits() {
        fun reject(text: String) = assertThrows(text, IllegalArgumentException::class.java) {
            RestrictedSpiceImport.parse(text)
        }
        reject("Title\n.subckt x a b\nR1 a b 1k\n.end")
        reject("Title\n.subckt x a b\nR1 a b 1k\n.ends wrong\n.end")
        reject("Title\n.ends\n.end")
        reject("Title\n.subckt x a b\n.subckt y c d\n.ends\n.ends\n.end")
        reject("Title\n.subckt x a b\nR1 a b 1k\n.ends\n.subckt X c d\nR1 c d 1k\n.ends\n.end")
        reject("Title\n.subckt x a a\n.ends\n.end")
        reject("Title\n.subckt x a 0\n.ends\n.end")
        reject("Title\n.subckt x\n.ends\n.end")
        reject("Title\n.subckt 1x a b\n.ends\n.end")
        reject("Title\n.subckt x a b\nR1 a b 1k\nR1 a b 2k\n.ends\n.end")
        reject("Title\n.subckt x a b\n.op\n.ends\n.end")
        reject("Title\n.subckt x a b PARAMS:r=1k\n.ends\n.end")
        reject("Title\n.subckt x a b\n.ends\nV1 in 0 1\nX1 in out missing\n.end")
        reject("Title\n.subckt x a b\n.ends\nV1 in 0 1\nX1 in x\n.end")
        reject("Title\n.subckt x a b\n.ends\nX1 in out x extra=1\n.end")
        reject("Title\n.subckt loop a b\nX1 a b loop\n.ends\nV1 a 0 1\nX1 a b loop\n.end")
        reject("Title\n.subckt a x y\nX1 x y b\n.ends\n.subckt b x y\nX1 x y a\n.ends\nV1 in 0 1\nX1 in out a\n.end")
        val defs = (1..65).joinToString("\n") { ".subckt d$it a b\nR1 a b 1k\n.ends" }
        reject("Too many definitions\n$defs\nV1 in 0 1\nX1 in out d1\n.end")
        val chain = (1..17).joinToString("\n") { i ->
            val body = if (i == 17) "R1 a b 1k" else "X1 a b s${i + 1}"
            ".subckt s$i a b\n$body\n.ends"
        }
        reject("Too deep\n$chain\nV1 in 0 1\nX1 in out s1\nR1 out 0 1k\n.end")
    }

}
