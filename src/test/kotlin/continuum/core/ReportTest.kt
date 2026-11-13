package continuum.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReportTest {
    @Test
    fun summariseAndRenderNoiseFloorAtK1() {
        val rows = listOf(
            Scored("t1", "agg", 1, "agg1", "r1", chosenIsBase = false, nPassed = 1, nCriteria = 1, allPass = true),
            Scored("t1", "seq", 1, "c1", "r2", chosenIsBase = false, nPassed = 1, nCriteria = 2, allPass = false),
            Scored("t2", "agg", 1, "agg1", "r3", chosenIsBase = true, nPassed = null, nCriteria = null),
        )
        val summaries = summarise(rows)
        assertEquals(2, summaries.size)
        val agg = summaries.first { it.mode == "agg" }
        assertEquals(1, agg.n)
        assertEquals(1, agg.nUngraded)
        assertEquals(100.0, agg.score)
        val text = render(summaries, title = "demo")
        assertTrue("NOISE FLOOR" in text)
        assertTrue("parallel k=1" in text)
    }

    @Test
    fun pickKindClassifiesFinals() {
        assertEquals("final", pickKind(Scored("t", "agg", 2, "agg2", "r", false)))
        assertEquals("candidate", pickKind(Scored("t", "agg", 2, "inv1", "r", false)))
        assertEquals("final", pickKind(Scored("t", "seq", 2, "c2", "r", false)))
        assertEquals("base", pickKind(Scored("t", "agg", 1, "base1", "r", true)))
    }
}
