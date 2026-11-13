package continuum.core

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

class TaskInputIdentityTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun digestIsStableForUnchangedInputs() {
        val files = root.resolve("documents").also { it.createDirectories() }
        files.resolve("source.txt").writeText("version-one")
        val first = inputsFingerprint("Use version one.", files)
        val second = inputsFingerprint("Use version one.", files)
        assertEquals(first, second)
    }

    @Test
    fun digestFollowsPromptAndFiles() {
        val files = root.resolve("documents").also { it.createDirectories() }
        files.resolve("source.txt").writeText("version-one")
        val before = inputsFingerprint("Use version one.", files)
        assertNotEquals(before, inputsFingerprint("Use version two.", files))
        files.resolve("source.txt").writeText("version-two")
        val changed = inputsFingerprint("Use version one.", files)
        assertNotEquals(before, changed)
        files.resolve("extra.txt").writeText("more")
        assertNotEquals(changed, inputsFingerprint("Use version one.", files))
    }

    @Test
    fun digestIgnoresByproductsAndMissingMaterial() {
        val files = root.resolve("documents").also { it.createDirectories() }
        files.resolve("source.txt").writeText("version-one")
        val before = inputsFingerprint("Use version one.", files)
        Files.createDirectories(files.resolve("__pycache__"))
        Files.write(files.resolve("__pycache__/stale.pyc"), byteArrayOf(0))
        assertEquals(before, inputsFingerprint("Use version one.", files))
        assertEquals(
            inputsFingerprint("Use version one.", null),
            inputsFingerprint("Use version one.", root.resolve("absent")),
        )
    }

    @Test
    fun markerRefusesReuseUnderChangedInputs() {
        val runDir = root.resolve("run").also { it.createDirectories() }
        markComplete(runDir, runId = "r1", inputs = "aaaa")
        assertTrue(isComplete(runDir, inputs = "aaaa"))
        assertFalse(isComplete(runDir, inputs = "bbbb"))
        assertEquals("reusable", whyNot(runDir, inputs = "aaaa"))
        assertTrue(whyNot(runDir, inputs = "bbbb").contains("task inputs aaaa != bbbb"))
    }

    @Test
    fun markerWithoutInputsStaysReusable() {
        val runDir = root.resolve("run2").also { it.createDirectories() }
        markComplete(runDir, runId = "r1")
        val marker = JsonParser.parseString(runDir.resolve(MARK).readText()).asJsonObject
        assertFalse(marker.has("inputs"))
        assertTrue(isComplete(runDir, inputs = "aaaa"))
        assertEquals("reusable", whyNot(runDir, inputs = "aaaa"))
    }

    @Test
    fun summaryResumeHonorsInputIdentity() {
        val files = root.resolve("documents").also { it.createDirectories() }
        files.resolve("ledger.csv").writeText("amount\n1.00\n")
        val summary = root.resolve("summary.json")
        val adapter = fakeInputsAdapter(root, "Sum ledger.csv.", files)
        summary.writeText(
            """{
              "task_id": "task-1",
              "domain": "d",
              "k": 1,
              "status": "ok",
              "inputs": "${taskInputsOf(adapter, "task-1")}",
              "modes": {"agg": {"ok": true}},
              "selections": {"agg": {"ok": true, "chosen_label": "c1"}}
            }""",
        )
        files.resolve("ledger.csv").writeText("amount\n1.00\n2.00\n")
        val res = TaskResult("task-1", "d", 1)
        res.inputs = taskInputsOf(adapter, "task-1")
        assertFalse(resumeTaskSummary(summary, "task-1", 1, adapter, root, listOf("agg"), null, "", res))
        files.resolve("ledger.csv").writeText("amount\n1.00\n")
        summary.writeText(
            summary.readText().replace(taskInputsOf(adapter, "task-1")!!, "stale"),
        )
        res.inputs = taskInputsOf(adapter, "task-1")
        assertFalse(resumeTaskSummary(summary, "task-1", 1, adapter, root, listOf("agg"), null, "", res))
    }

    @Test
    fun writeSummaryDropsStaleModesWhenInputsChange() {
        val files = root.resolve("documents").also { it.createDirectories() }
        files.resolve("ledger.csv").writeText("amount\n1.00\n")
        val summary = root.resolve("summary.json")
        val adapter = fakeInputsAdapter(root, "Sum ledger.csv.", files)
        val inputs = taskInputsOf(adapter, "task-1")
        summary.writeText(
            """{
              "task_id": "task-1",
              "domain": "d",
              "k": 1,
              "status": "ok",
              "inputs": "$inputs",
              "modes": {"agg": {"ok": true}, "seq": {"ok": true}},
              "selections": {
                "agg": {"ok": true, "chosen_label": "c1"},
                "seq": {"ok": true, "chosen_label": "c1"}
              }
            }""",
        )
        files.resolve("ledger.csv").writeText("amount\n1.00\n2.00\n")
        val res = TaskResult("task-1", "d", 1)
        res.inputs = taskInputsOf(adapter, "task-1")
        res.status = "ok"
        res.modes["agg"] = mapOf("ok" to true)
        res.selections["agg"] = mapOf("ok" to true, "chosen_label" to "c2")
        writeTaskSummary(summary, res)
        val merged = JsonParser.parseString(summary.readText()).asJsonObject
        assertEquals(res.inputs, merged.get("inputs").asString)
        assertTrue(merged.getAsJsonObject("modes").has("agg"))
        assertFalse(merged.getAsJsonObject("modes").has("seq"))
        assertFalse(merged.getAsJsonObject("selections").has("seq"))
    }

    private fun fakeInputsAdapter(testRoot: Path, prompt: String, files: Path?): BenchmarkAdapter =
        object : BenchmarkAdapter {
            override val substrate = continuum.substrate.OpencodeSubstrate()
            override val spec = BenchSpec(
                name = "fake",
                runsRoot = testRoot,
                installMode = "workspace_config",
                prompts = BenchPrompts(""),
                channels = emptyMap(),
            )
            override fun tasks(split: String): List<String> = error("unused")
            override fun domainOf(taskId: String): String = "d"
            override fun taskPrompt(taskId: String): String = prompt
            override fun taskFiles(taskId: String): Path = files ?: testRoot.resolve("absent")
            override fun baseHarness(): Path = testRoot.resolve("base")
            override fun validateTree(harness: Tree) {}
            override fun execute(taskId: String, harnessDir: Path?, runId: String, timeout: Int?): Path =
                error("unused")
            override fun delivered(runDir: Path): Boolean = false
            override fun trajectory(runDir: Path, obsTrunc: Int): String = ""
            override fun deliverableText(runDir: Path): String = ""
            override fun deliverableFiles(runDir: Path): Map<String, String> = emptyMap()
        }

}
