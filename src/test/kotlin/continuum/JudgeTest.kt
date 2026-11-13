package continuum

import com.google.gson.JsonParser
import continuum.core.ProposerError
import continuum.core.Reply
import continuum.core.judgeSelections
import continuum.core.runDomain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.readText

class JudgeTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun failedSelectionIsNeverJudged() {
        val adapter = DemoAdapter(root)
        class FailedSelector : DemoProposer() {
            override fun call(
                mission: String,
                contextDir: Path?,
                label: String,
                harvest: String?,
                maxAttempts: Int?,
            ): Reply {
                if (label.startsWith("select.")) {
                    throw ProposerError("selection failed", attempts = 2, costUsd = 3.0)
                }
                return super.call(mission, contextDir, label, harvest, maxAttempts)
            }
        }
        runDomain(
            "accounting",
            adapter.tasks(),
            2,
            adapter,
            FailedSelector(),
            adapter.spec.runsRoot,
            root.resolve("library/2"),
        )
        val summary = JsonParser.parseString(
            adapter.spec.runsRoot.resolve("demo-oc-agg2/ledger-1/summary.json").readText(),
        ).asJsonObject
        val selections = listOf("agg", "seq").map { mode ->
            val obj = summary.getAsJsonObject("selections").getAsJsonObject(mode)
            linkedMapOf<String, Any?>(
                "task_id" to obj.get("task_id").asString,
                "mode" to mode,
                "k" to obj.get("k").asInt,
                "ok" to obj.get("ok").asBoolean,
                "chosen_label" to obj.get("chosen_label").asString,
                "chosen_run_id" to obj.get("chosen_run_id").asString,
                "chosen_run_dir" to obj.get("chosen_run_dir").asString,
                "usd" to obj.get("usd").asDouble,
            )
        }
        assertEquals(listOf(3.0, 3.0), selections.map { it["usd"] as Double })
        val calls = AtomicInteger(0)
        adapter.scoreFn = { _, _ ->
            calls.incrementAndGet()
            mapOf("n_passed" to 1, "n_criteria" to 1)
        }
        val rows = judgeSelections(adapter, selections)
        assertEquals(0, calls.get())
        assertFalse(rows[0].graded)
        assertEquals(null, rows[0].nPassed)
    }
}
