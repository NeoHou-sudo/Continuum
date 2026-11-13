@file:OptIn(kotlin.io.path.ExperimentalPathApi::class)

package continuum.core

import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.io.path.walk
import kotlin.io.path.writeText

val GRADER_VERDICT_MARKERS: List<String> = listOf(
    "deterministic_eval_summary",
    "deterministic_eval_result",
    "judge_scope_and_deterministic_status",
    "Judge findings on the rendered result",
    "\"passed_count\"",
    "\"pass_rate\"",
    "\"test_pass_rate\"",
)

private val MARKER_SCAN_SUFFIXES = setOf(
    ".md", ".txt", ".json", ".csv", ".tsv", ".yaml", ".yml", ".html", ".htm", ".log",
    ".py", ".js", ".sh", ".xml", ".ini", ".toml", ".patch", ".diff", "",
)

data class ContextTree(
    val root: Path,
    val taskId: String,
    val rollouts: List<String> = emptyList(),
    val deliverables: List<String> = emptyList(),
    val harnessFiles: Int = 0,
    val library: Boolean = false,
    val pool: List<String> = emptyList(),
    val failed: List<String> = emptyList(),
    val deliverablesMode: String = "contents",
    val sourceFiles: Int = 0,
    val decisions: Int = 0,
) {
    val layout: String
        get() {
            val lines = mutableListOf("context/task.md                  the task as the agent received it")
            if (sourceFiles > 0) lines += "context/source/                 task source materials"
            if (decisions > 0) lines += "context/decisions/              earlier edits and composition decisions"
            if (rollouts.isNotEmpty()) {
                val names = rollouts.take(6).joinToString(", ") { "$it.md" }
                val more = if (rollouts.size > 6) " (+${rollouts.size - 6} more)" else ""
                lines += "context/rollouts/               FULL trajectories: $names$more"
            }
            if (deliverables.isNotEmpty()) {
                lines += "context/deliverables/<label>/    rollout deliverables"
            }
            if (harnessFiles > 0) {
                lines += "context/harness/                the harness you are editing ($harnessFiles files)"
            }
            if (pool.isNotEmpty()) lines += "context/pool/                   ${pool.size} candidates"
            if (library) lines += "context/library/                earlier tasks in this domain"
            return lines.joinToString("\n")
        }
}

fun assertTreeHasNoGraderVerdicts(
    tree: Map<String, String>,
    markers: List<String> = GRADER_VERDICT_MARKERS,
) {
    for (rel in tree.keys.sorted()) {
        for (m in markers) {
            if (m in rel) throw IllegalArgumentException("harness file '$rel' has grader marker in NAME")
        }
        val suffix = rel.substringAfterLast('.', "").lowercase()
        val dotted = if (suffix.isEmpty()) "" else ".$suffix"
        if (dotted !in MARKER_SCAN_SUFFIXES && suffix !in MARKER_SCAN_SUFFIXES) continue
        val body = tree[rel].orEmpty()
        for (m in markers) {
            if (m in body) throw IllegalArgumentException("harness file '$rel' contains grader marker")
        }
    }
}

fun build(
    dest: Path,
    adapter: BenchmarkAdapter,
    taskId: String,
    rollouts: List<RunView> = emptyList(),
    harnessDir: Path? = null,
    libraryDir: Path? = null,
    pool: List<Triple<String, Path, RunView?>> = emptyList(),
    decisions: Map<String, String>? = null,
): ContextTree {
    deleteRecursive(dest)
    dest.createDirectories()
    dest.resolve("task.md").writeText(adapter.taskPrompt(taskId))
    val sourceFiles = copySource(adapter, taskId, dest)
    decisions?.forEach { (label, notes) ->
        val path = dest.resolve("decisions").resolve("$label.md")
        path.parent.createDirectories()
        path.writeText(notes.ifBlank { "No decision notes returned." })
    }
    val gotR = mutableListOf<String>()
    val gotD = mutableListOf<String>()
    val failedR = mutableListOf<String>()
    if (rollouts.isNotEmpty()) {
        dest.resolve("rollouts").createDirectories()
        dest.resolve("deliverables").createDirectories()
    }
    for (r in rollouts) {
        val failure = writeRollout(dest, r, adapter)
        if (failure != null) failedR += failure else gotR += r.label
        gotD += r.label
    }
    var nHarness = 0
    if (harnessDir != null && harnessDir.isDirectory()) {
            nHarness = copyTreeTo(harnessDir, dest.resolve("harness"))
    }
    var gotPool = emptyList<String>()
    if (pool.isNotEmpty()) {
        gotPool = pool.map { it.first }
        val reference = if (dest.resolve("harness").isDirectory()) {
            readTree(adapter.substrate.surface(), dest.resolve("harness"))
        } else {
            emptyMap()
        }
        for ((label, hdir, rv) in pool) {
            val pdest = dest.resolve("pool").resolve(label)
            pdest.createDirectories()
            if (hdir.isDirectory()) {
                copyTreeTo(hdir, pdest.resolve("harness"))
                val candidate = readTree(adapter.substrate.surface(), hdir)
                val names = (reference.keys + candidate.keys).sorted()
                val diff = buildString {
                    for (name in names) {
                        val a = reference[name].orEmpty().lines()
                        val b = candidate[name].orEmpty().lines()
                        if (a == b) continue
                        appendLine("--- current/$name")
                        appendLine("+++ $label/$name")
                        for (line in a) appendLine("-$line")
                        for (line in b) appendLine("+$line")
                    }
                }
                pdest.resolve("harness.diff").writeText(diff)
            }
            if (rv != null) {
                try {
                    pdest.resolve("rollout.md").writeText(adapter.trajectory(rv.runDir, adapter.spec.obsTrunc))
                    pdest.resolve("produced.md").writeText(
                        adapter.deliverableText(rv.runDir).ifBlank { "(nothing produced)" },
                    )
                } catch (ex: Exception) {
                    pdest.resolve("rollout.md").writeText("(unavailable: $ex)")
                }
            }
        }
    }
    var lib = false
    if (libraryDir != null && libraryDir.isDirectory() && Files.list(libraryDir).use { it.findAny().isPresent }) {
        copyTreeTo(libraryDir, dest.resolve("library"))
        lib = true
    }
    if (rollouts.isNotEmpty() && gotR.isEmpty()) {
        throw IllegalStateException("no trajectory could be rendered for ANY rollout: ${failedR.take(4)}")
    }
    return ContextTree(
        root = dest,
        taskId = taskId,
        rollouts = gotR,
        deliverables = gotD,
        harnessFiles = nHarness,
        library = lib,
        pool = gotPool,
        failed = failedR,
        sourceFiles = sourceFiles,
        decisions = decisions?.size ?: 0,
    )
}

fun mission(tree: ContextTree, job: String): String =
    buildString {
        appendLine(job)
        appendLine()
        appendLine("# YOUR EVIDENCE")
        appendLine()
        appendLine(tree.layout)
        appendLine()
        append("Read the evidence on disk before answering.")
    }

fun copySource(adapter: BenchmarkAdapter, taskId: String, dest: Path): Int {
    val src = adapter.taskFiles(taskId)
    if (!src.isDirectory()) return 0
    val out = dest.resolve("source")
    var n = 0
    src.walk().filter { it.isRegularFile() }.forEach { p ->
        val rel = p.relativeTo(src).toString().replace('\\', '/')
        for (glob in adapter.spec.leakGlobs) {
            if (rel.contains(glob)) return@forEach
        }
        val target = out.resolve(rel)
        target.parent.createDirectories()
        Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING)
        n++
    }
    return n
}

private fun writeRollout(dest: Path, r: RunView, adapter: BenchmarkAdapter): String? {
    return try {
    if (!r.ok) return "${r.label}: ${r.error}"
    dest.resolve("rollouts").resolve("${r.label}.md").writeText(adapter.trajectory(r.runDir, adapter.spec.obsTrunc))
    val ddir = dest.resolve("deliverables").resolve(r.label)
    ddir.createDirectories()
    for ((name, body) in adapter.deliverableFiles(r.runDir)) {
        ddir.resolve(name).writeText(body)
    }
    ddir.resolve("INDEX.md").writeText(adapter.deliverableFiles(r.runDir).keys.sorted().joinToString("\n") { "- $it" })
    null
    } catch (ex: Exception) {
        "${r.label}: ${ex.javaClass.simpleName}: ${ex.message}"
    }
}

fun copyTreeTo(src: Path, dest: Path): Int {
    dest.createDirectories()
    var n = 0
    src.walk().filter { it.isRegularFile() }.forEach { p ->
        val rel = p.relativeTo(src).toString().replace('\\', '/')
        val target = dest.resolve(rel)
        target.parent.createDirectories()
        Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING)
        n++
    }
    return n
}

private fun deleteRecursive(path: Path) {
    if (!path.exists()) return
    Files.walkFileTree(
        path,
        object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file)
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                Files.deleteIfExists(dir)
                return FileVisitResult.CONTINUE
            }
        },
    )
}
