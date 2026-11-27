package xyz.chararom.catgirldownloadergo

import org.junit.Assert.*
import org.junit.Test

class DisguisePolicyTest {
    @Test fun secretsAreValidated() {
        assertTrue(DisguisePolicy.validSecret(Disguise.CALCULATOR, "0012"))
        listOf("", "123", "12+4", "１２３４", "1234567890123").forEach {
            assertFalse(DisguisePolicy.validSecret(Disguise.CALCULATOR, it))
        }
        assertTrue(DisguisePolicy.validSecret(Disguise.CALENDAR, "2024-02-29"))
        assertFalse(DisguisePolicy.validSecret(Disguise.CALENDAR, "2025-02-29"))
        assertFalse(DisguisePolicy.validSecret(Disguise.CALENDAR, "2026-2-01"))
        assertTrue(DisguisePolicy.validSecret(Disguise.CLOCK, "2"))
        assertTrue(DisguisePolicy.validSecret(Disguise.CLOCK, "10"))
        assertFalse(DisguisePolicy.validSecret(Disguise.CLOCK, "1"))
        assertFalse(DisguisePolicy.validSecret(Disguise.CLOCK, "11"))
    }
    @Test fun unlockRequiresExactValidSecret() {
        assertTrue(DisguisePolicy.unlock(Disguise.CALCULATOR, "0012", "0012"))
        assertFalse(DisguisePolicy.unlock(Disguise.CALCULATOR, "0012", "12"))
        assertFalse(DisguisePolicy.unlock(Disguise.CALCULATOR, "", ""))
        assertFalse(DisguisePolicy.unlock(Disguise.NONE, "", ""))
        assertTrue(DisguisePolicy.unlock(Disguise.CALENDAR, "2026-11-27", "2026-11-27"))
        assertFalse(DisguisePolicy.unlock(Disguise.CALENDAR, "2026-11-27", "2026-11-26"))
    }
    @Test fun arithmeticHasPrecedenceAndSafeErrors() {
        assertEquals("14", DisguisePolicy.calculate("2+3*4"))
        assertEquals("2", DisguisePolicy.calculate("8/2-2"))
        assertEquals("-4", DisguisePolicy.calculate("-2*2"))
        assertEquals("0.3", DisguisePolicy.calculate("0.1+0.2"))
        assertEquals("12", DisguisePolicy.calculate("0012"))
        listOf("", "1/0", "2+", "eval(1)", "1 2", "2.3.4").forEach {
            assertEquals("Error", DisguisePolicy.calculate(it))
        }
    }
}
