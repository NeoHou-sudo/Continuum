@file:OptIn(kotlin.io.path.ExperimentalPathApi::class)

package continuum.core

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.walk
import kotlin.io.path.writeText

fun slug(taskId: String): String = taskId.replace("/", "__")

fun hasExperience(experience: Map<String, String>?): Boolean {
    if (experience == null) return false
    return listOf("cue", "lesson", "evidence").all { key ->
        experience[key]?.isNotBlank() == true
    }
}

fun domainDir(domain: String): String {
    val collapsed = Regex("""\s*[/\\]\s*""").replace(domain, "__").trim()
    return collapsed.ifEmpty { "unknown" }
}

/** Test seam: when non-null, replaces [Library.add] body after experience checks. */
@Volatile
var libraryAddOverride: (
    (
        lib: Library,
        taskId: String,
        harness: Tree,
        why: String,
        label: String,
        runId: String,
        experience: Map<String, String>?,
    ) -> Path?
)? = null

data class Library(
    val root: Path,
    val domain: String,
    val surface: SurfaceSpec,
) {
    val dir: Path get() = root.resolve(domainDir(domain))

    val index: Path get() = dir.resolve("INDEX.md")

    fun entryDir(taskId: String): Path = dir.resolve("harnesses").resolve(slug(taskId))

    fun exists(): Boolean = index.isRegularFile()

    fun contextDir(): Path? {
        if (!exists()) return null
        val anyExperience = dir.walk().any { it.name == "EXPERIENCE.md" }
        return if (anyExperience) dir else null
    }

    fun entries(): List<String> {
        val harnesses = dir.resolve("harnesses")
        if (!harnesses.isDirectory()) return emptyList()
        return Files.list(harnesses).use { stream ->
            stream
                .filter { Files.isDirectory(it) }
                .map { it.fileName.toString() }
                .sorted()
                .toList()
        }
    }

    fun treeOf(taskId: String): Tree = readTree(surface, entryDir(taskId).resolve("harness"))

    fun forget(taskIds: Collection<String>) {
        var removed = false
        for (tid in taskIds) {
            val d = entryDir(tid)
            if (d.isDirectory()) {
                deleteRecursive(d)
                removed = true
            }
        }
        if (removed) rebuildIndex()
    }

    fun retain(taskIds: Collection<String>) {
        val keep = taskIds.map { slug(it) }.toSet()
        forget(entries().filter { it !in keep })
    }

    fun add(
        taskId: String,
        harness: Tree,
        why: String = "",
        label: String = "",
        runId: String = "",
        experience: Map<String, String>? = null,
    ): Path? {
        if (!hasExperience(experience)) return null
        libraryAddOverride?.let { return it(this, taskId, harness, why, label, runId, experience) }
        assertTreeHasNoGraderVerdicts(harness)
        assertTreeHasNoGraderVerdicts(
            mapOf("EXPERIENCE.md" to (experience.toString() + why)),
        )
        val d = entryDir(taskId)
        val harnessDir = d.resolve("harness")
        deleteRecursive(harnessDir)
        harnessDir.createDirectories()
        writeTree(surface, harness, harnessDir, stubs = false)
        val exp = experience.orEmpty()
        val lines = buildList {
            add("# $taskId")
            add("")
            add("- adopted: `$label`${if (runId.isNotBlank()) "  (run `$runId`)" else ""}")
            add("- components: ${inventory(surface, harness)}")
            add("")
            if (why.isNotBlank()) {
                add("## Why this was chosen")
                add(why.trim())
                add("")
            }
            exp["edits"]?.let {
                add("## What each edit did")
                add(it.trim())
                add("")
            }
            if (exp.containsKey("lesson")) {
                add("## Transferable lesson")
                for (field in listOf("cue", "lesson", "evidence", "confidence")) {
                    exp[field]?.let { add("- **$field**: ${it.trim()}") }
                }
                add("")
            }
        }
        d.resolve("EXPERIENCE.md").writeText(lines.joinToString("\n"))
        rebuildIndex()
        return d
    }

    fun rebuildIndex(): Path {
        val rows = mutableListOf(
            "# Library — $domain",
            "",
            "Each entry is an earlier task in THIS domain whose harness was chosen, stored " +
                "with its FULL component tree and why it was picked. Browse this index, then " +
                "open the entries that look relevant to the matter in front of you.",
            "",
        )
        val names = entries()
        if (names.isEmpty()) {
            rows.add("_(empty — this is the first task in this domain)_")
        }
        for (name in names) {
            val ed = dir.resolve("harnesses").resolve(name)
            val cue = field(ed.resolve("EXPERIENCE.md"), "cue")
            val tree = readTree(surface, ed.resolve("harness"))
            rows += listOf(
                "## `harnesses/$name/`",
                "- harness: `harnesses/$name/harness/` — ${inventory(surface, tree)}",
                "- why:     `harnesses/$name/EXPERIENCE.md`",
            )
            if (cue.isNotBlank()) rows.add("- cue:     $cue")
            rows.add("")
        }
        dir.createDirectories()
        index.writeText(rows.joinToString("\n"))
        return index
    }
}

fun rootFor(
    base: Path,
    benchmark: String,
    k: Int,
    variant: String = "",
    tag: String = "",
): Path {
    if (tag.isNotBlank()) return base.resolve(benchmark).resolve(tag)
    val parts = buildList {
        add("k$k")
        if (variant.isNotBlank()) add(variant)
    }
    return base.resolve(benchmark).resolve(parts.joinToString("-"))
}

private fun inventory(surface: SurfaceSpec, tree: Tree): String {
    val counts = linkedMapOf(
        "skills" to 0,
        "sub_agents" to 0,
        "scripts" to 0,
    )
    val skillPrefix = "${surface.skillDir}/"
    val pluginPrefix = surface.pluginDir?.let { "$it/" }
    for (rel in tree.keys) {
        when {
            rel.startsWith(skillPrefix) && rel.endsWith("SKILL.md") -> counts["skills"] = counts.getValue("skills") + 1
            rel.startsWith("sub_agents/") -> counts["sub_agents"] = counts.getValue("sub_agents") + 1
            rel.startsWith("scripts/") -> counts["scripts"] = counts.getValue("scripts") + 1
            pluginPrefix != null && rel.startsWith(pluginPrefix) -> counts["plugins"] = counts.getOrDefault("plugins", 0) + 1
            surface.hooksFile != null && rel == surface.hooksFile -> counts["hooks"] = counts.getOrDefault("hooks", 0) + 1
        }
    }
    val on = alwaysOnText(surface, tree).length
    val bits = counts.filterValues { it > 0 }.map { (k, v) -> "$v $k" }.ifEmpty { listOf("always-on edits only") }
    return "${bits.joinToString(", ")}; ${"%,d".format(on)} always-on chars"
}

private fun field(path: Path, name: String): String {
    if (!path.isRegularFile()) return ""
    for (line in path.readText().lines()) {
        if (line.startsWith("- **$name**:")) {
            return line.substringAfter(":", "").trim()
        }
    }
    return ""
}

private fun deleteRecursive(path: Path) {
    if (!path.exists()) return
    path.toFile().walkBottomUp().forEach { Files.deleteIfExists(it.toPath()) }
}
