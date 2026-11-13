package continuum.core

import java.nio.file.Files
import kotlin.io.path.readText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryTest {
    private val surface = SurfaceSpec(
        name = "test",
        alwaysOn = listOf("systemprompt.md"),
        alwaysOnMax = 1000,
        alwaysOnCapReason = "test",
        skillDir = "skills",
        skillNameRule = "must_match",
        triggerHint = "hint",
        autotriggerFile = "guardrails.md",
        triggerLine = "line",
        subagentRequiresMode = true,
        pluginDir = null,
        hooksFile = null,
    )

    @Test
    fun libraryRoundTripWritesHarnessIndexAndExperience() {
        val root = Files.createTempDirectory("continuum-lib-")
        val library = Library(root.resolve("agg"), "accounting", surface)
        val harness = mapOf(
            "systemprompt.md" to "do work",
            "scripts/run.py" to "print('ok')\n",
        )
        val experience = mapOf(
            "cue" to "when totals disagree",
            "lesson" to "reconcile in one pass",
            "evidence" to "ledger-1 run",
            "confidence" to "high",
        )
        val added = library.add(
            taskId = "ledger-1",
            harness = harness,
            why = "best deliverable",
            label = "agg1",
            runId = "run-1",
            experience = experience,
        )
        val entryDir = requireNotNull(added)
        assertTrue(library.exists())
        assertEquals(listOf("ledger-1"), library.entries())
        val roundTrip = library.treeOf("ledger-1")
        assertEquals(harness, roundTrip)
        val index = library.index.readText()
        assertTrue(index.contains("# Library — accounting"))
        assertTrue(index.contains("harnesses/ledger-1/"))
        val experienceMd = entryDir.resolve("EXPERIENCE.md").readText()
        assertTrue(experienceMd.contains("## Transferable lesson"))
        assertTrue(experienceMd.contains("**cue**: when totals disagree"))
        library.forget(listOf("ledger-1"))
        assertEquals(emptyList<String>(), library.entries())
        assertTrue(library.index.readText().contains("first task in this domain"))
    }
}
