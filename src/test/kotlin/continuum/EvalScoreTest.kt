package continuum

import continuum.cli.collectSelections
import continuum.cli.runReport
import continuum.core.judgeBases
import continuum.core.judgeSelections
import continuum.core.loadDemoEvalGold
import continuum.core.runDomain
import continuum.core.verifyAgainstGold
import continuum.core.writeBaseJudged
import continuum.core.writeScored
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/**
 * End-to-end scored eval against classpath gold (`eval/demo_gold.json`),
 * mirroring refine → judge (--bases) → report → uplift verification.
 */
class EvalScoreTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun demoGoldScorecardPassesWithUplift() {
        val adapter = DemoAdapter(root)
        val prop = DemoProposer()
        val result = runDomain(
            domain = "accounting",
            taskIds = adapter.tasks(),
            k = 1,
            adapter = adapter,
            prop = prop,
            runsRoot = adapter.spec.runsRoot,
            libraryRoot = root.resolve("library/1"),
            selectorProp = prop,
        )
        assertEquals(2, result["done"])

        val selections = collectSelections(adapter.spec.runsRoot)
        val refined = judgeSelections(adapter, selections)
        writeScored(refined, adapter.spec.runsRoot.resolve("demo-oc-agg1/judged.json"))
        val bases = judgeBases(adapter, adapter.spec.runsRoot)
        writeBaseJudged(bases, adapter.spec.runsRoot.resolve("base_judged.json"))

        val gold = loadDemoEvalGold()
        val verdict = verifyAgainstGold(gold, refined, bases)
        assertTrue(verdict.ok, verdict.messages.joinToString("; "))
        assertEquals(100.0, verdict.refinedMean)
        assertEquals(0.0, verdict.baseMean)
        assertEquals(100.0, verdict.uplift)

        val buf = ByteArrayOutputStream()
        val prev = System.out
        System.setOut(PrintStream(buf))
        val code = try {
            runReport(
                arrayOf(
                    "--runs", adapter.spec.runsRoot.toString(),
                    "--title", "continuum-eval",
                    "--bases",
                    "--verify-gold",
                ),
            )
        } finally {
            System.setOut(prev)
        }
        val out = buf.toString()
        assertEquals(0, code, out)
        assertTrue("UPLIFT" in out && "+100.00" in out, out)
        assertTrue("GOLD VERIFY  PASS" in out, out)
        val scorecard = adapter.spec.runsRoot.resolve("eval_scorecard.json")
        assertTrue(scorecard.isRegularFile(), "missing $scorecard; out=$out")
        val card = scorecard.readText().replace(Regex("\\s+"), "")
        assertTrue("\"ok\":true" in card, card)
    }
}
