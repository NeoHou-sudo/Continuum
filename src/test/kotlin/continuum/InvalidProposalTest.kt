package continuum

import continuum.core.Reply
import continuum.core.readTree
import continuum.core.runStage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

class InvalidProposalTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun invalidProposalRetriesWithFeedbackAndAccumulatesCost() {
        val adapter = DemoAdapter(root)
        class RepairProposer : DemoProposer() {
            var feedback = ""
            override fun call(
                mission: String,
                contextDir: Path?,
                label: String,
                harvest: String?,
                maxAttempts: Int?,
            ): Reply {
                val script = contextDir!!.resolve("harness/scripts/summarize.py")
                if (label.endsWith(".a1")) {
                    script.writeText("def broken(:\n")
                    return Reply(
                        label,
                        "invalid edit",
                        ok = true,
                        costUsd = 1.0,
                        attempts = 1,
                        workspace = script.parent.parent,
                    ).also { calls += it }
                }
                feedback = mission
                script.writeText(BASE_SCRIPT)
                val reply = super.call(mission, contextDir, label, harvest, maxAttempts)
                return reply.copy(costUsd = 2.0)
            }
        }
        val proposer = RepairProposer()
        val stage = runStage(
            label = "inv1",
            dim = "INV",
            job = "Repair the script",
            fallback = readTree(adapter.substrate.surface(), adapter.baseHarness()),
            adapter = adapter,
            prop = proposer,
            ctxDir = root.resolve("context"),
            taskId = "ledger-1",
            rollouts = emptyList(),
            harnessDir = adapter.baseHarness(),
            libraryDir = null,
        )
        assertFalse(stage.fellBack)
        assertEquals(2, stage.attempts)
        assertEquals(3.0, stage.usd, 0.001)
        assertTrue("PREVIOUS ATTEMPT WAS REJECTED" in proposer.feedback)
    }
}
