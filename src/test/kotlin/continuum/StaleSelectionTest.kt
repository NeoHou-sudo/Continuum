package continuum

import com.google.gson.JsonParser
import continuum.core.judgeSelections
import continuum.core.runDomain
import continuum.core.runModeOverride
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.readText
import kotlin.io.path.writeText

class StaleSelectionTest {
    @TempDir
    lateinit var root: Path

    @AfterEach
    fun clearHook() {
        runModeOverride = null
    }

    private fun runStream(adapter: DemoAdapter, prop: DemoProposer = DemoProposer()) =
        runDomain(
            "accounting",
            adapter.tasks(),
            1,
            adapter,
            prop,
            adapter.spec.runsRoot,
            root.resolve("library").resolve(adapter.rootName()),
            selectorProp = prop,
        )

    private fun DemoAdapter.rootName(): String = spec.runsRoot.parent.fileName.toString()

    @Test
    fun failedModeRerunClearsStaleSelections() {
        val adapter = DemoAdapter(root.resolve("mode"))
        runStream(adapter)
        val summaryPath = adapter.spec.runsRoot.resolve("demo-oc-agg1/ledger-1/summary.json")
        val initial = JsonParser.parseString(summaryPath.readText()).asJsonObject
        assertTrue(initial.getAsJsonObject("selections").getAsJsonObject("agg").get("ok").asBoolean)

        Path.of(
            initial.getAsJsonObject("selections").getAsJsonObject("agg").get("chosen_run_dir").asString,
        ).resolve("answer.txt").toFile().delete()

        runModeOverride = { _, _, _, _, _, _, _, _, _, _ ->
            throw RuntimeException("recursion failed on rerun")
        }
        val failedMode = runStream(adapter)
        @Suppress("UNCHECKED_CAST")
        assertEquals(listOf("partial", "skipped"), (failedMode["tasks"] as List<Map<String, Any?>>).map { it["status"] })
        val after = JsonParser.parseString(summaryPath.readText()).asJsonObject
        for (mode in listOf("agg", "seq")) {
            assertFalse(after.getAsJsonObject("modes").getAsJsonObject(mode).get("ok").asBoolean)
            val sel = after.getAsJsonObject("selections").getAsJsonObject(mode)
            assertFalse(sel.get("ok").asBoolean)
            assertEquals("", sel.get("chosen_label").asString)
        }
        val scoreCalls = AtomicInteger(0)
        adapter.scoreFn = { _, _ ->
            scoreCalls.incrementAndGet()
            mapOf("n_passed" to 1, "n_criteria" to 1)
        }
        val sels = listOf("agg", "seq").map { mode ->
            val obj = after.getAsJsonObject("selections").getAsJsonObject(mode)
            linkedMapOf<String, Any?>(
                "task_id" to obj.get("task_id").asString,
                "mode" to mode,
                "k" to 1,
                "ok" to false,
                "chosen_label" to "",
                "chosen_run_dir" to "",
            )
        }
        assertTrue(judgeSelections(adapter, sels).all { !it.graded })
        assertEquals(0, scoreCalls.get())
    }

    @Test
    fun baseFailureClearsSelections() {
        val disk = root.resolve("base")
        val adapter = DemoAdapter(disk)
        runStream(adapter)
        val summaryPath = adapter.spec.runsRoot.resolve("demo-oc-agg1/ledger-1/summary.json")
        Path.of(
            JsonParser.parseString(summaryPath.readText()).asJsonObject
                .getAsJsonObject("selections").getAsJsonObject("agg").get("chosen_run_dir").asString,
        ).resolve("answer.txt").toFile().delete()

        adapter.executeHook = { _, _, _, _ -> throw RuntimeException("executor down") }
        val failedBase = runDomain(
            "accounting",
            adapter.tasks(),
            1,
            adapter,
            DemoProposer(),
            adapter.spec.runsRoot,
            root.resolve("library/base"),
        )
        @Suppress("UNCHECKED_CAST")
        assertEquals(
            listOf("base-failed", "skipped"),
            (failedBase["tasks"] as List<Map<String, Any?>>).map { it["status"] },
        )
        val after = JsonParser.parseString(summaryPath.readText()).asJsonObject
        assertEquals("base-failed", after.get("status").asString)
        for (mode in listOf("agg", "seq")) {
            assertFalse(after.getAsJsonObject("modes").getAsJsonObject(mode).get("ok").asBoolean)
            assertFalse(after.getAsJsonObject("selections").getAsJsonObject(mode).get("ok").asBoolean)
        }
    }
}
