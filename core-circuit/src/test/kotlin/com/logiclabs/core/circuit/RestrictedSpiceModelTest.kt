package com.logiclabs.core.circuit

import org.junit.Assert.*
import org.junit.Test

class RestrictedSpiceModelTest {
    @Test fun validModelsAreParsed() {
        val inputs = listOf(".model led D(IS=1e-20 N=2 RS=10)",
            ".MODEL transistor NPN(IS=1e-14 BF=100 VAF=100)",
            ".model fet NMOS(LEVEL=1 VTO=-2 KP=2m LAMBDA=0)")
        val models = RestrictedSpiceModel.parseUnique(inputs)
        assertEquals(0.002, models[2].parameters.getValue("KP"), 0.0)
        assertEquals("LED", models[0].name)
        assertEquals("NPN", models[1].type)
    }

    @Test fun unsafeUnsupportedAndAmbiguousModelsAreRejected() {
        val invalid = listOf(".include /tmp/a", ".model X D(IS=1)\n.control", ".model X D(IS={1})",
            ".model X D(IS=NaN)", ".model X D(IS=1e999)", ".model X D(IS=1 IS=2)",
            ".model X D(IS=1 BAD=2)", ".model X NMOS(LEVEL=2)", ".model X D(IS=-1)",
            ".model X D(IS=1); shell", ".model X D(IS=1)" + 0.toChar(), ".model X D()")
        invalid.forEach { text -> assertThrows(IllegalArgumentException::class.java) { RestrictedSpiceModel.parse(text) } }
        assertThrows(IllegalArgumentException::class.java) {
            RestrictedSpiceModel.parseUnique(listOf(".model x D(IS=1)", ".model X D(IS=2)"))
        }
        for (name in listOf("LL_D", "ll_d", "Ll_NpN")) {
            assertThrows(IllegalArgumentException::class.java) {
                RestrictedSpiceModel.parse(".model $name D(IS=1)")
            }
        }
    }
}
