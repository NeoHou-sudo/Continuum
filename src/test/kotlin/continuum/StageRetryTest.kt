package continuum

import continuum.core.Proposer
import continuum.core.ProposerError
import continuum.core.Reply
import continuum.core.readTree
import continuum.core.runStage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText

class StageRetryTest {
    @TempDir
    lateinit var root: Path

    private fun adapter() = DemoAdapter(root)

    private class RetryProposer(
        private val defect: String,
        private val extra: String,
    ) : Proposer {
        val seen = mutableListOf<String>()
        val missions = mutableListOf<String>()

        override fun call(
            mission: String,
            contextDir: Path?,
            label: String,
            harvest: String?,
            maxAttempts: Int?,
        ): Reply {
            val ctx = contextDir ?: throw ProposerError("missing context")
            val harness = ctx.resolve("harness")
            val script = harness.resolve("scripts/summarize.py")
            seen += script.readText()
            missions += mission
            if ("PREVIOUS ATTEMPT WAS REJECTED" !in mission) {
                harness.resolve(defect).writeText(extra)
                script.writeText(script.readText().replace(" if amount > 0", ""))
            } else if (Files.isRegularFile(harness.resolve(defect))) {
                Files.deleteIfExists(harness.resolve(defect))
            }
            return Reply(
                label = label,
                text = "<notes>Keep signed amounts.</notes>",
                ok = true,
                attempts = 1,
                workspace = harness,
            )
        }
    }

    @Test
    fun retryKeepsRejectedAttemptsEdits() {
        for ((defect, extra) in listOf(
            "scripts/check.py" to "def broken(:\n",
            "scripts/summarize.py.bak" to "# an editor's backup, off the editable surface\n",
        )) {
            val adapter = adapter()
            val surface = adapter.substrate.surface()
            val work = root.resolve(defect.replace("/", "_"))
            val prop = RetryProposer(defect, extra)
            val fallback = readTree(surface, adapter.baseHarness())
            val stage = runStage(
                label = "inv1",
                dim = "INV",
                job = "Repair the script",
                fallback = fallback,
                adapter = adapter,
                prop = prop,
                ctxDir = work.resolve("context"),
                taskId = "ledger-1",
                rollouts = emptyList(),
                harnessDir = adapter.baseHarness(),
                libraryDir = null,
            )
            assertTrue(defect in prop.missions[1])
            assertFalse(" if amount > 0" in prop.seen[1])
            assertEquals(Triple(false, false, 2), Triple(stage.fellBack, stage.keptBase, stage.attempts))
            assertFalse(" if amount > 0" in stage.tree["scripts/summarize.py"].orEmpty())
            assertFalse(defect in stage.tree.keys)
        }
    }

}
