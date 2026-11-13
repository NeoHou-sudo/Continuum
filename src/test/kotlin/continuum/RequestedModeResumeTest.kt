package continuum

import com.google.gson.JsonParser
import continuum.core.Proposer
import continuum.core.ProposerError
import continuum.core.Reply
import continuum.core.runDomain
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.readText

class RequestedModeResumeTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun validParallelModeResumesWhenSequentialSelectionFailed() {
        val adapter = DemoAdapter(root)
        val proposer = object : DemoProposer() {
            override fun call(
                mission: String,
                contextDir: Path?,
                label: String,
                harvest: String?,
                maxAttempts: Int?,
            ): Reply {
                if (label == "select.seq2") {
                    throw ProposerError("temporary sequential selector failure", attempts = 1)
                }
                return super.call(mission, contextDir, label, harvest, maxAttempts)
            }
        }
        fun run(modes: List<String>) = runDomain(
            domain = "accounting",
            taskIds = listOf("ledger-1"),
            k = 2,
            adapter = adapter,
            prop = proposer,
            runsRoot = adapter.spec.runsRoot,
            libraryRoot = root.resolve("library"),
            modes = modes,
        )
        @Suppress("UNCHECKED_CAST")
        assertEquals("partial", (run(listOf("agg", "seq"))["tasks"] as List<Map<String, Any?>>)[0]["status"])
        val summary = JsonParser.parseString(
            adapter.spec.runsRoot.resolve("demo-oc-agg2").resolve("ledger-1").resolve("summary.json").readText(),
        ).asJsonObject
        assertTrue(summary.getAsJsonObject("selections").getAsJsonObject("agg").get("ok").asBoolean)
        assertFalse(summary.getAsJsonObject("selections").getAsJsonObject("seq").get("ok").asBoolean)
        val counts = adapter.executionCount to proposer.calls.size
        repeat(2) {
            @Suppress("UNCHECKED_CAST")
            assertEquals("skipped", (run(listOf("agg"))["tasks"] as List<Map<String, Any?>>)[0]["status"])
            assertEquals(counts, adapter.executionCount to proposer.calls.size)
        }
        @Suppress("UNCHECKED_CAST")
        assertEquals("partial", (run(listOf("seq"))["tasks"] as List<Map<String, Any?>>)[0]["status"])
        assertTrue(adapter.executionCount > counts.first)
    }
}
