package continuum.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class LedgerTest {
    @Test
    fun budgetIdentityForK1AndK2() {
        val ledger = Ledger("agg", "ledger-1", 2)
        ledger.rollout("base1")
        ledger.rollout("base2")
        ledger.rollout("inv1")
        ledger.rollout("dom1")
        ledger.rollout("inv2")
        ledger.rollout("dom2")
        ledger.rollout("agg1")
        ledger.rollout("agg2")
        ledger.session("inv1")
        ledger.session("dom1")
        ledger.session("agg1")
        ledger.session("inv2")
        ledger.session("dom2")
        ledger.session("agg2")
        ledger.assertIdentity()
        assertEquals(8, ledger.r)
        assertEquals(6, ledger.p)
        assertEquals(8, expectedRollouts(2))
        assertEquals(6, expectedSessions(2))
    }

    @Test
    fun duplicateLabelsFailBeforeCountChecks() {
        val ledger = Ledger("seq", "task", 1)
        repeat(4) { ledger.rollout("base1") }
        repeat(3) { ledger.session("inv1") }
        val err = assertThrows<BudgetError> { ledger.assertIdentity() }
        assertTrue(err.message?.contains("DUPLICATE") == true)
    }
}
