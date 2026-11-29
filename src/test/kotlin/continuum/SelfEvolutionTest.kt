package continuum

import continuum.cli.collectSelections
import continuum.core.judgeOne
import continuum.core.judgeSelections
import continuum.core.render
import continuum.core.runDomain
import continuum.core.summarise
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory

/**
 * Portable self-evolution gate mirroring the refine → blind judge → report protocol:
 * base harness fails the signed-total criterion; Propose–Probe–Compose + selection
 * adopts a fixed script that passes; domain library transfers to later tasks.
 */
class SelfEvolutionTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun refinedSelectionsBeatBaseAndTransferLibrary() {
        val adapter = DemoAdapter(root)
        val prop = DemoProposer()
        val libraryRoot = root.resolve("library/1")
        val result = runDomain(
            domain = "accounting",
            taskIds = adapter.tasks(),
            k = 1,
            adapter = adapter,
            prop = prop,
            runsRoot = adapter.spec.runsRoot,
            libraryRoot = libraryRoot,
            selectorProp = prop,
        )
        assertEquals(2, result["done"])
        assertEquals(0, result["failed"])

        val selections = collectSelections(adapter.spec.runsRoot)
        assertEquals(4, selections.size) // 2 tasks × agg/seq
        assertTrue(selections.all { it["ok"] == true })
        assertTrue(selections.none { it["chosen_is_base"] == true })

        val refined = judgeSelections(adapter, selections)
        assertTrue(refined.all { it.graded && it.allPass && it.nPassed == 1 && it.nCriteria == 1 })
        val summaries = summarise(refined)
        assertTrue(summaries.isNotEmpty())
        assertTrue(summaries.all { it.score == 100.0 && it.keptBase == 0 })
        val report = render(summaries, title = "continuum-self-evolution")
        assertTrue(report.startsWith("continuum-self-evolution"))
        assertTrue("score 100.00%" in report)

        for (taskId in adapter.tasks()) {
            val baseRun = adapter.execute(taskId, adapter.baseHarness(), "base-check-$taskId")
            val baseScore = judgeOne(
                adapter,
                taskId,
                mode = "base",
                k = 0,
                label = "base1",
                runId = "base-check-$taskId",
                runDir = baseRun,
                chosenIsBase = true,
            )
            assertTrue(baseScore.graded)
            assertEquals(0, baseScore.nPassed)
            assertFalse(baseScore.allPass)
            assertTrue(adapter.deliverableText(baseRun).trim() != adapter.expectedTotalLine(taskId).trim())
        }

        for (mode in listOf("agg", "seq")) {
            val libHarnesses = libraryRoot.resolve(mode).resolve("accounting").resolve("harnesses")
            assertTrue(libHarnesses.isDirectory(), "missing library for $mode")
            val names = Files.list(libHarnesses).use { stream ->
                stream.map { it.fileName.toString() }.sorted().toList()
            }
            assertTrue("ledger-1" in names, "library $mode entries=$names")
        }
        val ledger2Prefix = adapter.spec.runsRoot.resolve("demo-oc-agg1/ledger-2/context/inv1/library/harnesses")
        assertTrue(ledger2Prefix.isDirectory())
        assertEquals(
            listOf("ledger-1"),
            Files.list(ledger2Prefix).use { it.map { p -> p.fileName.toString() }.sorted().toList() },
        )
    }
}
