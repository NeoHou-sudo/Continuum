package continuum

import com.google.gson.JsonParser
import continuum.core.resolveChannelModel
import continuum.core.runDomain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.readText

class WorkflowTest {
    @TempDir
    lateinit var root: Path

  private fun adapter() = DemoAdapter(root)
    private fun proposer() = DemoProposer()

    private fun runStream(k: Int, adapter: DemoAdapter, prop: DemoProposer) =
        runDomain(
            domain = "accounting",
            taskIds = adapter.tasks(),
            k = k,
            adapter = adapter,
            prop = prop,
            runsRoot = adapter.spec.runsRoot,
            libraryRoot = root.resolve("library").resolve(k.toString()),
        )

    @Test
    fun recursionBudgetAndResume() {
        assertEquals("", resolveChannelModel(null, null).model)
        assertThrowsMessage {
            resolveChannelModel("opencode", "")
        }
        for (k in listOf(1, 2)) {
            val adapter = adapter()
            val prop = proposer()
            val result = runStream(k, adapter, prop)
            assertEquals(2, result["done"], "runDomain result=$result")
            assertEquals(0, result["failed"], "runDomain result=$result")
            for (taskId in adapter.tasks()) {
                val summary = JsonParser.parseString(
                    adapter.spec.runsRoot.resolve("demo-oc-agg$k").resolve(taskId).resolve("summary.json").readText(),
                ).asJsonObject
                for (mode in listOf("agg", "seq")) {
                    val ledger = summary.getAsJsonObject("modes").getAsJsonObject(mode).getAsJsonObject("ledger")
                    assertEquals(4 * k, ledger.get("R").asInt)
                    assertEquals(3 * k, ledger.get("P").asInt)
                    val selection = summary.getAsJsonObject("selections").getAsJsonObject(mode)
                    val expected = if (taskId == "ledger-1") "Total: 85.15\n" else "Total: 20.25\n"
                    val got = adapter.deliverableText(Path.of(selection.get("chosen_run_dir").asString))
                        .replace("\r\n", "\n")
                    assertEquals(expected, got)
                }
            }
            val executions = adapter.executionCount
            val calls = prop.calls.size
            val resumed = runDomain(
                domain = "accounting",
                taskIds = adapter.tasks(),
                k = k,
                adapter = adapter,
                prop = prop,
                runsRoot = adapter.spec.runsRoot,
                libraryRoot = root.resolve("library").resolve(k.toString()),
            )
            assertEquals(executions, adapter.executionCount)
            assertEquals(calls, prop.calls.size)
            val tasks = resumed["tasks"] as List<Map<String, Any?>>
            assertEquals(listOf("skipped", "skipped"), tasks.map { it["status"] })
        }
        val prop = proposer()
        assertFalse(
            prop.calls.any { it.label.startsWith("select.") && (it.label.endsWith(".agg1") || it.label.endsWith(".seq1")) },
        )
    }

    private inline fun assertThrowsMessage(block: () -> Unit) {
        try {
            block()
            throw AssertionError("expected exception")
        } catch (_: IllegalArgumentException) {
        }
    }
}
