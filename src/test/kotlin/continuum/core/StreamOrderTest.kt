package continuum.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class StreamOrderTest {
    @Test
    fun streamOrderMatchesPythonStringSeeding() {
        val byDomain = mapOf(
            "accounting" to listOf("ledger-2", "ledger-1"),
            "other" to listOf("t2", "t1"),
        )
        val ordered = streamOrder(byDomain, seed = 7, referenceDomainOrder = emptyList())
        // Reference from Python 3: Random('7:__domains__') on sorted domains, Random('7:accounting') on tasks.
        assertEquals(
            listOf(
                "other" to "t1",
                "other" to "t2",
                "accounting" to "ledger-2",
                "accounting" to "ledger-1",
            ),
            ordered,
        )
    }

    @Test
    fun streamOrderWithoutSeedUsesReferenceList() {
        val order = streamOrder(
            mapOf("a" to listOf("x"), "b" to listOf("y")),
            seed = null,
            referenceDomainOrder = listOf("b", "a"),
        )
        assertEquals(listOf("b" to "y", "a" to "x"), order)
    }
}
