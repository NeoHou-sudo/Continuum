package continuum

import com.google.gson.JsonParser
import continuum.core.Library
import continuum.core.ProposerError
import continuum.core.Reply
import continuum.core.assertTreeHasNoGraderVerdicts
import continuum.core.runDomain
import continuum.core.runSweep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.writeText

class WorkflowEvidenceTest {
    @TempDir
    lateinit var root: Path

    private fun runStream(adapter: DemoAdapter, k: Int = 2, prop: DemoProposer = DemoProposer()) =
        runDomain(
            "accounting",
            adapter.tasks(),
            k,
            adapter,
            prop,
            adapter.spec.runsRoot,
            root.resolve("library").resolve(k.toString()),
            selectorProp = prop,
        )

    @Test
    fun completeEvidenceAndLibraryPrefix() {
        val adapter = DemoAdapter(root)
        adapter.taskFiles("ledger-1").resolve("reference_answer.txt").writeText("\"pass_rate\": 1")
        runStream(adapter)
        val work = adapter.spec.runsRoot.resolve("demo-oc-seq2/ledger-1")
        val reflection = work.resolve("reflection/seq2")
        val required = listOf(
            "source/ledger.csv",
            "rollouts/base1.md",
            "rollouts/c2.md",
            "pool/inv1/harness.diff",
            "decisions/c1.md",
            "adoption.json",
            "base_harness/scripts/summarize.py",
            "harness/scripts/summarize.py",
        )
        assertEquals(emptyList<String>(), required.filter { !reflection.resolve(it).isRegularFile() })
        assertTrue(work.resolve("context/inv2/pool/c1/rollout.md").isRegularFile())
        assertEquals(emptyList<Path>(), Files.walk(work).use { stream ->
            stream.filter { it.fileName.toString() == "reference_answer.txt" }.toList()
        })
        val nextContext = work.parent.resolve("ledger-2/context/inv1/library/harnesses")
        assertEquals(listOf("ledger-1"), Files.list(nextContext).use { it.map { p -> p.fileName.toString() }.sorted().toList() })
        assertThrows<IllegalArgumentException> {
            assertTreeHasNoGraderVerdicts(mapOf("EXPERIENCE.md" to "\"pass_rate\": 1"))
        }
    }

    @Test
    fun fingerprintChangeForcesRerunThenAnswerDeletion() {
        val adapter = DemoAdapter(root)
        val prop = DemoProposer()
        runStream(adapter, k = 2, prop = prop)
        val summaryPath = adapter.spec.runsRoot.resolve("demo-oc-agg2/ledger-1/summary.json")
        val work = adapter.spec.runsRoot.resolve("demo-oc-seq2/ledger-1")
        val chosen = JsonParser.parseString(summaryPath.readText()).asJsonObject
            .getAsJsonObject("selections").getAsJsonObject("seq")
        work.resolve("harnesses").resolve(chosen.get("chosen_label").asString)
            .resolve("scripts/summarize.py").writeText("changed after selection\n")
        val repaired = runStream(adapter, k = 2, prop = prop)
        @Suppress("UNCHECKED_CAST")
        assertEquals(listOf("ok", "skipped"), (repaired["tasks"] as List<Map<String, Any?>>).map { it["status"] })
        val chosenAgg = JsonParser.parseString(summaryPath.readText()).asJsonObject
            .getAsJsonObject("selections").getAsJsonObject("agg")
        Path.of(chosenAgg.get("chosen_run_dir").asString).resolve("answer.txt").toFile().delete()
        val repaired2 = runStream(adapter, k = 2, prop = prop)
        @Suppress("UNCHECKED_CAST")
        assertEquals(listOf("ok", "skipped"), (repaired2["tasks"] as List<Map<String, Any?>>).map { it["status"] })
    }

    @Test
    fun noEntryStaysOutOfLibraryOnResume() {
        val adapter = DemoAdapter(root)
        class NoExperience : DemoProposer() {
            override fun call(
                mission: String,
                contextDir: Path?,
                label: String,
                harvest: String?,
                maxAttempts: Int?,
            ): Reply {
                if (label.startsWith("experience.")) {
                    if (label.endsWith("seq1")) {
                        throw ProposerError("reflection failed", attempts = 2, costUsd = 2.0)
                    }
                    return Reply(label, "NO_ENTRY", ok = true, costUsd = 1.0).also { calls += it }
                }
                return super.call(mission, contextDir, label, harvest, maxAttempts)
            }
        }
        val prop = NoExperience()
        runStream(adapter, k = 1, prop = prop)
        runStream(adapter, k = 1, prop = prop)
        for (mode in listOf("agg", "seq")) {
            val library = Library(root.resolve("library/1/$mode"), "accounting", adapter.substrate.surface())
            assertEquals(emptyList<String>(), library.entries())
        }
        val selections = JsonParser.parseString(
            adapter.spec.runsRoot.resolve("demo-oc-agg1/ledger-1/summary.json").readText(),
        ).asJsonObject.getAsJsonObject("selections")
        assertEquals(listOf(1.0, 2.0), listOf("agg", "seq").map { selections.getAsJsonObject(it).get("usd").asDouble })
    }

    @Test
    fun runSweepCoversAccountingDomain() {
        val adapter = DemoAdapter(root)
        val sweep = runSweep(
            k = 1,
            adapter = adapter,
            prop = DemoProposer(),
            runsRoot = adapter.spec.runsRoot,
            libraryRoot = root.resolve("library/sweep"),
            onlyDomains = listOf("accounting"),
            maxTasks = 1,
        )
        assertEquals(1, sweep["n_domains"])
        assertEquals(listOf("accounting"), sweep["domain_order"])
        @Suppress("UNCHECKED_CAST")
        val domains = sweep["domains"] as List<Map<String, Any?>>
        assertEquals(1, domains.single()["done"])
    }
}
