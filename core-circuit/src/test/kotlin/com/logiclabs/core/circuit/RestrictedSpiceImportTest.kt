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
}
