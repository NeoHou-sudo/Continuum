package continuum.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SelectionTest {
    @Test
    fun pythonRandomMatchesReferenceSeed() {
        val rng = PythonRandom(120398865327534L)
        assertEquals(624, rng.stateIndex())
        assertEquals(
            listOf(2147483648L, 2380926616L, 3633318702L, 2485424649L, 629500727L),
            rng.stateHead(),
        )
        assertEquals(1110125019L, rng.getrandbits(32))
        assertEquals(1425908211L, rng.getrandbits(32))
        assertEquals(3164393136L, rng.getrandbits(32))
    }

    @Test
    fun assignIdsIsDeterministicAndMatchesPythonReference() {
        val labels = listOf("c2", "c1", "agg3", "agg1")
        val first = assignIds(labels, taskId = "ledger-1", k = 2, mode = "agg")
        val second = assignIds(labels, taskId = "ledger-1", k = 2, mode = "agg")
        assertEquals(first, second)
        assertEquals(
            mapOf("A" to "c2", "B" to "agg1", "C" to "agg3", "D" to "c1"),
            first,
        )
    }

    @Test
    fun anonIdLabelsMatchPythonConvention() {
        assertEquals("A", anonId(0))
        assertEquals("Z", anonId(25))
        assertEquals("AA", anonId(26))
    }

    @Test
    fun selectionPoolUsesModeConvention() {
        val rv = RunView("x", "r", java.nio.file.Path.of("."), ok = true, delivered = true)
        val rollouts = mapOf(
            "agg1" to rv.copy(label = "agg1"),
            "agg2" to rv.copy(label = "agg2"),
            "c1" to rv.copy(label = "c1"),
            "c2" to rv.copy(label = "c2"),
        )
        assertEquals(setOf("agg1", "agg2"), selectionPool("agg", 2, rollouts, emptyList()).keys)
        assertEquals(setOf("c1", "c2"), selectionPool("seq", 2, rollouts, emptyList()).keys)
    }
}
