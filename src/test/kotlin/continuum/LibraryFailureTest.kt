package continuum

import com.google.gson.JsonParser
import continuum.core.Reply
import continuum.core.libraryAddOverride
import continuum.core.runDomain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.readText

class LibraryFailureTest {
    @TempDir
    lateinit var root: Path

    @AfterEach
    fun clear() {
        libraryAddOverride = null
    }

    @Test
    fun libraryAddFailurePreservesReflectionUsdAndClearsSelection() {
        val adapter = DemoAdapter(root)
        class PaidReflection : DemoProposer() {
            override fun call(
                mission: String,
                contextDir: Path?,
                label: String,
                harvest: String?,
                maxAttempts: Int?,
            ): Reply {
                val reply = super.call(mission, contextDir, label, harvest, maxAttempts)
                return if (label.startsWith("experience.")) reply.copy(costUsd = 4.0) else reply
            }
        }
        val prop = PaidReflection()
        runDomain(
            "accounting",
            adapter.tasks(),
            1,
            adapter,
            prop,
            adapter.spec.runsRoot,
            root.resolve("library/1"),
            selectorProp = prop,
        )
        val summaryPath = adapter.spec.runsRoot.resolve("demo-oc-agg1/ledger-1/summary.json")
        Path.of(
            JsonParser.parseString(summaryPath.readText()).asJsonObject
                .getAsJsonObject("selections").getAsJsonObject("agg").get("chosen_run_dir").asString,
        ).resolve("answer.txt").toFile().delete()

        libraryAddOverride = { _, taskId, _, _, _, _, _ ->
            if (taskId == "ledger-1") throw RuntimeException("library write failed")
            null
        }
        val paid = PaidReflection()
        val failed = runDomain(
            "accounting",
            adapter.tasks(),
            1,
            adapter,
            paid,
            adapter.spec.runsRoot,
            root.resolve("library/1"),
            selectorProp = paid,
        )
        @Suppress("UNCHECKED_CAST")
        assertEquals(listOf("partial", "skipped"), (failed["tasks"] as List<Map<String, Any?>>).map { it["status"] })
        val summary = JsonParser.parseString(summaryPath.readText()).asJsonObject
        for (mode in listOf("agg", "seq")) {
            val sel = summary.getAsJsonObject("selections").getAsJsonObject(mode)
            assertFalse(sel.get("ok").asBoolean)
            assertEquals(4.0, sel.get("usd").asDouble, 0.001)
        }
    }
}
