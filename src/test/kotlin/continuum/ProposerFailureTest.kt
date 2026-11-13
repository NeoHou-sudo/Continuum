package continuum

import com.google.gson.JsonParser
import continuum.core.Library
import continuum.core.Proposer
import continuum.core.ProposerError
import continuum.core.Reply
import continuum.core.readTree
import continuum.core.runDomain
import continuum.core.runStage
import continuum.core.runTask
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText

class ProposerFailureTest {
    @TempDir
    lateinit var root: Path

    private fun adapter() = DemoAdapter(root)

    private class FirstCandidateSelector : DemoProposer() {
        override fun call(
            mission: String,
            contextDir: Path?,
            label: String,
            harvest: String?,
            maxAttempts: Int?,
        ): Reply {
            if (label.startsWith("select.")) {
                val ctx = contextDir ?: throw ProposerError("missing context")
                val chosen = Files.list(ctx.resolve("candidates")).use { stream ->
                    stream.filter { it.fileName.toString().endsWith(".md") }
                        .sorted(compareBy { it.fileName.toString() })
                        .findFirst()
                        .orElseThrow()
                        .fileName.toString().removeSuffix(".md")
                }
                val reply = Reply(label, "```choice\n$chosen\n```", ok = true, attempts = 1)
                calls += reply
                return reply
            }
            return super.call(mission, contextDir, label, harvest, maxAttempts)
        }
    }

    private class OutageProposer : DemoProposer() {
        override fun call(
            mission: String,
            contextDir: Path?,
            label: String,
            harvest: String?,
            maxAttempts: Int?,
        ): Reply = throw ProposerError("offline outage", attempts = 2, costUsd = 0.25)
    }

    private fun runStream(k: Int, proposer: Proposer, selector: Proposer) =
        runDomain(
            domain = "accounting",
            taskIds = adapter().tasks(),
            k = k,
            adapter = adapter(),
            prop = proposer,
            runsRoot = adapter().spec.runsRoot,
            libraryRoot = root.resolve("library").resolve(k.toString()),
            selectorProp = selector,
        )

    @Test
    fun outageIsPartialThenHealthyRerunSucceedsAndSkips() {
        for (k in listOf(1, 2)) {
            val adapter = DemoAdapter(root.resolve("outage$k"))
            val selector = FirstCandidateSelector()
            var executions = adapter.executionCount
            val failed = runDomain(
                "accounting",
                adapter.tasks(),
                k,
                adapter,
                OutageProposer(),
                adapter.spec.runsRoot,
                root.resolve("library").resolve("$k-outage"),
                selectorProp = selector,
            )
            assertEquals(0, failed["done"])
            assertEquals(2, failed["failed"])
            @Suppress("UNCHECKED_CAST")
            assertEquals(List(2) { "partial" }, (failed["tasks"] as List<Map<String, Any?>>).map { it["status"] })
            for (taskId in adapter.tasks()) {
                val summary = JsonParser.parseString(summaryPath(k, taskId, adapter).readText()).asJsonObject
                assertEquals("partial", summary.get("status").asString)
                assertEquals(6 * k, summary.getAsJsonArray("errors").size())
                for (mode in listOf("agg", "seq")) {
                    val record = summary.getAsJsonObject("modes").getAsJsonObject(mode)
                    assertFalse(record.get("ok").asBoolean)
                    assertTrue(summary.getAsJsonObject("selections").getAsJsonObject(mode).get("ok").asBoolean)
                    for (stage in record.getAsJsonArray("stages")) {
                        val s = stage.asJsonObject
                        assertTrue(s.get("execution_failed").asBoolean)
                        assertTrue(s.get("fell_back").asBoolean)
                        assertFalse(s.get("cached").asBoolean)
                        assertEquals(2, s.get("attempts").asInt)
                        assertEquals(0.25, s.get("usd").asDouble, 0.001)
                        assertTrue(
                            summary.getAsJsonArray("errors").any {
                                it.asString == "$mode: ${s.get("label").asString}: proposer execution failed: offline outage"
                            },
                        )
                    }
                    val ledger = record.getAsJsonObject("ledger")
                    assertEquals(4 * k, ledger.get("R").asInt)
                    assertEquals(3 * k, ledger.get("P").asInt)
                    assertEquals(6 * k, ledger.get("session_attempts").asInt)
                    assertEquals(0.75 * k, ledger.get("session_usd").asDouble, 0.001)
                    val chosen = Path.of(summary.getAsJsonObject("selections").getAsJsonObject(mode).get("chosen_run_dir").asString)
                    assertTrue(adapter.delivered(chosen))
                }
            }
            assertEquals(14 * k, adapter.executionCount - executions)
            val proposer = DemoProposer()
            executions = adapter.executionCount
            val healthy = runDomain(
                "accounting",
                adapter.tasks(),
                k,
                adapter,
                proposer,
                adapter.spec.runsRoot,
                root.resolve("library").resolve("$k-healthy"),
                selectorProp = proposer,
            )
            @Suppress("UNCHECKED_CAST")
            assertEquals(List(2) { "ok" }, (healthy["tasks"] as List<Map<String, Any?>>).map { it["status"] })
            assertEquals(14 * k, adapter.executionCount - executions)
            for (taskId in adapter.tasks()) {
                val summary = JsonParser.parseString(summaryPath(k, taskId, adapter).readText()).asJsonObject
                assertEquals("ok", summary.get("status").asString)
                assertEquals(0, summary.getAsJsonArray("errors").size())
                for (mode in listOf("agg", "seq")) {
                    val record = summary.getAsJsonObject("modes").getAsJsonObject(mode)
                    assertTrue(record.get("ok").asBoolean)
                    assertTrue(record.getAsJsonArray("stages").all { !it.asJsonObject.get("execution_failed").asBoolean })
                    assertEquals(3 * k, record.getAsJsonObject("ledger").get("session_attempts").asInt)
                    assertEquals(0.0, record.getAsJsonObject("ledger").get("session_usd").asDouble, 0.001)
                }
            }
            executions = adapter.executionCount
            val calls = proposer.calls.size
            val resumed = runDomain(
                "accounting",
                adapter.tasks(),
                k,
                adapter,
                proposer,
                adapter.spec.runsRoot,
                root.resolve("library").resolve("$k-healthy"),
                selectorProp = proposer,
            )
            @Suppress("UNCHECKED_CAST")
            assertEquals(List(2) { "skipped" }, (resumed["tasks"] as List<Map<String, Any?>>).map { it["status"] })
            assertEquals(executions, adapter.executionCount)
            assertEquals(calls, proposer.calls.size)
        }
    }

  private fun summaryPath(k: Int, taskId: String, adapter: DemoAdapter) =
        adapter.spec.runsRoot.resolve("demo-oc-agg$k").resolve(taskId).resolve("summary.json")

    @Test
    fun oneFailedStageOnlyFailsItsMode() {
        for (k in listOf(1, 2)) {
            for (mode in listOf("agg", "seq")) {
                val labels = if (mode == "agg") listOf("inv$k", "dom$k", "agg$k") else listOf("inv$k", "dom$k", "c$k")
                for (label in labels) {
                    val adapter = DemoAdapter(root.resolve("$mode$k-$label"))
                    val surface = adapter.substrate.surface()
                    val libs = mapOf(
                        "agg" to Library(root.resolve("lib-$label-agg"), "accounting", surface),
                        "seq" to Library(root.resolve("lib-$label-seq"), "accounting", surface),
                    )
                    val proposer = object : DemoProposer() {
                        override fun call(
                            mission: String,
                            contextDir: Path?,
                            callLabel: String,
                            harvest: String?,
                            maxAttempts: Int?,
                        ): Reply {
                            val ctx = contextDir?.toString().orEmpty()
                            if ("demo-oc-$mode$k" in ctx && callLabel == "$label.a1") {
                                throw ProposerError("one stage failed", attempts = 2, costUsd = 0.25)
                            }
                            return super.call(mission, contextDir, callLabel, harvest, maxAttempts)
                        }
                    }
                    val result = runTask(
                        "ledger-1",
                        k,
                        adapter,
                        proposer,
                        adapter.spec.runsRoot,
                        libraries = libs,
                        selectorProp = FirstCandidateSelector(),
                    )
                    assertEquals("partial", result.status)
                    assertEquals(listOf("$mode: $label: proposer execution failed: one stage failed"), result.errors)
                    for ((recordedMode, record) in result.modes) {
                        @Suppress("UNCHECKED_CAST")
                        val map = record as Map<String, Any?>
                        assertEquals(recordedMode != mode, map["ok"])
                        @Suppress("UNCHECKED_CAST")
                        val stages = map["stages"] as List<Map<String, Any?>>
                        assertEquals(
                            if (recordedMode == mode) listOf(label) else emptyList(),
                            stages.filter { it["execution_failed"] == true }.map { it["label"] },
                        )
                        assertTrue((result.selections[recordedMode] as Map<*, *>)["ok"] == true)
                        @Suppress("UNCHECKED_CAST")
                        val ledger = map["ledger"] as Map<String, Any?>
                        assertEquals(4 * k, ledger["R"])
                        assertEquals(3 * k, ledger["P"])
                    }
                }
            }
        }
    }

    @Test
    fun rejectedEditsKeepSuccessfulFallbackAndResume() {
        val invalid = object : DemoProposer() {
            override fun call(
                mission: String,
                contextDir: Path?,
                label: String,
                harvest: String?,
                maxAttempts: Int?,
            ): Reply {
                val workspace = contextDir!!.resolve("harness")
                workspace.resolve("scripts/summarize.py").writeText("def broken(:\n")
                val reply = Reply(label, "invalid edit", ok = true, costUsd = 0.25, attempts = 1, workspace = workspace)
                calls += reply
                return reply
            }
        }
        for (k in listOf(1, 2)) {
            val adapter = DemoAdapter(root.resolve("invalid$k"))
            val selector = FirstCandidateSelector()
            val result = runDomain(
                "accounting",
                adapter.tasks(),
                k,
                adapter,
                invalid,
                adapter.spec.runsRoot,
                root.resolve("library").resolve("invalid$k"),
                selectorProp = selector,
            )
            @Suppress("UNCHECKED_CAST")
            assertEquals(List(2) { "ok" }, (result["tasks"] as List<Map<String, Any?>>).map { it["status"] })
            for (taskId in adapter.tasks()) {
                val summary = JsonParser.parseString(summaryPath(k, taskId, adapter).readText()).asJsonObject
                assertEquals(0, summary.getAsJsonArray("errors").size())
                for (record in summary.getAsJsonObject("modes").entrySet()) {
                    for (stage in record.value.asJsonObject.getAsJsonArray("stages")) {
                        val s = stage.asJsonObject
                        assertTrue(s.get("fell_back").asBoolean)
                        assertFalse(s.get("execution_failed").asBoolean)
                        assertTrue(s.get("error").asString.isNotBlank())
                        assertEquals(2, s.get("attempts").asInt)
                        assertEquals(0.5, s.get("usd").asDouble, 0.001)
                    }
                    val ledger = record.value.asJsonObject.getAsJsonObject("ledger")
                    assertEquals(6 * k, ledger.get("session_attempts").asInt)
                    assertEquals(1.5 * k, ledger.get("session_usd").asDouble, 0.001)
                }
            }
            val executions = adapter.executionCount
            val calls = invalid.calls.size to selector.calls.size
            val resumed = runDomain(
                "accounting",
                adapter.tasks(),
                k,
                adapter,
                invalid,
                adapter.spec.runsRoot,
                root.resolve("library").resolve("invalid$k"),
                selectorProp = selector,
            )
            @Suppress("UNCHECKED_CAST")
            assertEquals(List(2) { "skipped" }, (resumed["tasks"] as List<Map<String, Any?>>).map { it["status"] })
            assertEquals(executions, adapter.executionCount)
            assertEquals(calls, invalid.calls.size to selector.calls.size)
        }
    }

    @Test
    fun rejectedEditThenOutagePreservesAttemptsAndCosts() {
        val proposer = object : DemoProposer() {
            override fun call(
                mission: String,
                contextDir: Path?,
                label: String,
                harvest: String?,
                maxAttempts: Int?,
            ): Reply {
                if (label.endsWith(".a2")) {
                    throw ProposerError("offline outage", attempts = 2, costUsd = 0.25)
                }
                val workspace = contextDir!!.resolve("harness")
                workspace.resolve("scripts/summarize.py").writeText("def broken(:\n")
                val reply = Reply(label, "invalid edit", ok = true, costUsd = 0.5, attempts = 1, workspace = workspace)
                calls += reply
                return reply
            }
        }
        val adapter = adapter()
        val fallback = readTree(adapter.substrate.surface(), adapter.baseHarness())
        val stage = runStage(
            label = "inv1",
            dim = "INV",
            job = "Repair the script",
            fallback = fallback,
            adapter = adapter,
            prop = proposer,
            ctxDir = root.resolve("context"),
            taskId = "ledger-1",
            rollouts = emptyList(),
            harnessDir = adapter.baseHarness(),
            libraryDir = null,
        )
        assertTrue(stage.executionFailed)
        assertTrue(stage.fellBack)
        assertEquals(fallback, stage.tree)
        assertEquals(Triple(3, 0.75, false), Triple(stage.attempts, stage.usd, stage.cached))
    }

    @Test
    fun legacyOkSummaryWithoutDiscriminatorStillSkips() {
        val adapter = DemoAdapter(root.resolve("legacy"))
        val proposer = DemoProposer()
        runDomain(
            "accounting",
            adapter.tasks(),
            1,
            adapter,
            proposer,
            adapter.spec.runsRoot,
            root.resolve("library").resolve("legacy"),
            selectorProp = proposer,
        )
        for (taskId in adapter.tasks()) {
            val path = summaryPath(1, taskId, adapter)
            val summary = JsonParser.parseString(path.readText()).asJsonObject.deepCopy()
            for (record in summary.getAsJsonObject("modes").entrySet()) {
                for (stage in record.value.asJsonObject.getAsJsonArray("stages")) {
                    stage.asJsonObject.remove("execution_failed")
                    stage.asJsonObject.addProperty("error", "offline outage")
                }
            }
            path.writeText(summary.toString())
        }
        val executions = adapter.executionCount
        val calls = proposer.calls.size
        val resumed = runDomain(
            "accounting",
            adapter.tasks(),
            1,
            adapter,
            proposer,
            adapter.spec.runsRoot,
            root.resolve("library").resolve("legacy"),
            selectorProp = proposer,
        )
        @Suppress("UNCHECKED_CAST")
        assertEquals(List(2) { "skipped" }, (resumed["tasks"] as List<Map<String, Any?>>).map { it["status"] })
        assertEquals(executions, adapter.executionCount)
        assertEquals(calls, proposer.calls.size)
    }
}
