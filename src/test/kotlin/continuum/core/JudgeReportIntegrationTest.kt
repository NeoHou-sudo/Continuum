package continuum.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JudgeReportIntegrationTest {
    @Test
    fun judgeThenSummariseProducesRenderableBlock() {
        val rows = listOf(
            Scored("ledger-1", "agg", 1, "agg1", "r1", false, nPassed = 2, nCriteria = 2, allPass = true),
            Scored("ledger-1", "seq", 1, "c1", "r2", false, nPassed = 1, nCriteria = 2, allPass = false),
            Scored("ledger-2", "agg", 1, "agg1", "r3", true, error = "selection not ok"),
        )
        val summaries = summarise(rows)
        val text = render(summaries, title = "demo-oc")
        assertTrue(text.startsWith("demo-oc"))
        assertTrue("NOISE FLOOR" in text)
        val agg = summaries.first { it.mode == "agg" }
        assertEquals(1, agg.n)
        assertEquals(1, agg.nUngraded)
        assertEquals(100.0, agg.score)
    }
}
