package continuum.core

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.writeText

data class Selection(
    val taskId: String,
    val mode: String,
    val k: Int,
    var chosenId: String = "",
    var chosenLabel: String = "",
    var chosenRunId: String = "",
    var chosenIsBase: Boolean = false,
    var why: String = "",
    val idMap: MutableMap<String, String> = linkedMapOf(),
    val dropped: MutableList<String> = mutableListOf(),
    var nCandidates: Int = 0,
    var ok: Boolean = false,
    var fallback: Boolean = false,
    var error: String = "",
    var usd: Double = 0.0,
    var experience: Map<String, String> = emptyMap(),
    var trivial: Boolean = false,
    var evidence: String = "deliverable",
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "task_id" to taskId,
        "mode" to mode,
        "k" to k,
        "chosen_id" to chosenId,
        "chosen_label" to chosenLabel,
        "chosen_run_id" to chosenRunId,
        "chosen_is_base" to chosenIsBase,
        "why" to why,
        "id_map" to idMap.toMap(),
        "dropped" to dropped.toList(),
        "n_candidates" to nCandidates,
        "ok" to ok,
        "fallback" to fallback,
        "error" to error,
        "usd" to usd,
        "experience" to experience,
        "trivial" to trivial,
        "evidence" to evidence,
    )
}

fun <T> orderGradedFirst(items: List<T>, graded: (T) -> Boolean): List<T> =
    items.sortedBy { if (graded(it)) 0 else 1 }

fun assignIds(labels: Collection<String>, taskId: String, k: Int, mode: String): Map<String, String> {
    val seed = PythonRandom.assignIdsSeed(taskId, k, mode)
    val ordered = labels.sorted().toMutableList()
    PythonRandom(seed).shuffle(ordered)
    return ordered.mapIndexed { index, label -> anonId(index) to label }.toMap()
}

fun anonId(index: Int): String {
    var out = ""
    var n = index + 1
    while (n != 0) {
        val rem = (n - 1) % 26
        n = (n - 1) / 26
        out = ('A' + rem) + out
    }
    return out
}

fun isBaseLabel(label: String): Boolean = label.startsWith("base")

fun selectionPool(
    mode: String,
  k: Int,
    rollouts: Map<String, RunView>,
    @Suppress("UNUSED_PARAMETER") base: Collection<RunView>,
): Map<String, RunView> {
    val labels =
        if (mode == "agg") {
            (1..k).map { "agg$it" }
        } else {
            (1..k).map { "c$it" }
        }
    return labels.mapNotNull { lbl -> rollouts[lbl]?.let { lbl to it } }.toMap()
}

fun trivialSelection(
    taskId: String,
    k: Int,
    mode: String,
    candidates: Map<String, RunView>,
    adapter: BenchmarkAdapter,
    workDir: Path,
): Selection = trivialSelection(taskId, k, mode, candidates, adapter::deliverableText, workDir)

fun trivialSelection(
    taskId: String,
    k: Int,
    mode: String,
    candidates: Map<String, RunView>,
    deliverableText: (Path) -> String,
    workDir: Path,
): Selection {
    if (candidates.size > 1) {
        throw IllegalArgumentException(
            "trivialSelection expects at most one candidate (the k=1 final), got ${candidates.keys.sorted()}",
        )
    }
    val sel = Selection(taskId = taskId, mode = mode, k = k, trivial = true)
    val pool = mutableMapOf<String, RunView>()
    for ((lbl, rv) in candidates) {
        if (!rv.ok || !rv.delivered) {
            sel.dropped.add(lbl)
            continue
        }
        val rendered = deliverableText(rv.runDir).trim()
        if (rendered.isEmpty()) {
            sel.dropped.add(lbl)
            continue
        }
        pool[lbl] = rv
    }
    sel.nCandidates = pool.size
    if (pool.isEmpty()) {
        sel.error = "no candidate produced an artifact (finals-only pool has no base fallback)"
        return sel
    }
    val label = pool.keys.first()
    sel.ok = true
    sel.chosenId = "A"
    sel.chosenLabel = label
    sel.idMap["A"] = label
    sel.chosenRunId = pool.getValue(label).runId
    sel.chosenIsBase = isBaseLabel(label)
    sel.why = "trivial pool: single final at k=1; delivered without a selector session"
    val root = workDir.resolve("selection").resolve("$mode$k")
    deleteRecursive(root)
    root.createDirectories()
    persistSelection(sel, root, pool.getValue(label).runDir)
    return sel
}

fun runSelection(
    taskId: String,
    k: Int,
    mode: String,
    candidates: Map<String, RunView>,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    workDir: Path,
    poolKind: String = "mixed",
): Selection {
    val sel = Selection(taskId = taskId, mode = mode, k = k)
    val pool = linkedMapOf<String, RunView>()
    val artifacts = linkedMapOf<String, String>()
    for ((lbl, rv) in candidates) {
        if (!rv.ok || !rv.delivered) {
            sel.dropped.add(lbl)
            continue
        }
        val rendered = adapter.deliverableText(rv.runDir).trim()
        if (rendered.isEmpty()) {
            sel.dropped.add(lbl)
            continue
        }
        pool[lbl] = rv
        artifacts[lbl] = rendered
    }
    sel.nCandidates = pool.size
    if (pool.isEmpty()) {
        sel.error = "no candidate produced an artifact"
        return sel
    }
    sel.idMap.putAll(assignIds(pool.keys, taskId, k, mode))
    val root = workDir.resolve("selection").resolve("$mode$k")
    deleteRecursive(root)
    root.createDirectories()
    root.resolve("task.md").writeText(adapter.taskPrompt(taskId))
    copySource(adapter, taskId, root)
    val candDir = root.resolve("candidates")
    candDir.createDirectories()
    for ((anon, lbl) in sel.idMap) {
        val text = artifacts.getValue(lbl)
        candDir.resolve("$anon.md").writeText(text)
    }
    val ids = sel.idMap.keys.sorted().joinToString(", ")
    val mission = select(resolvePrompts(adapter, taskId), pool.size, poolKind) +
        "\n\n# YOUR EVIDENCE\n\nChoose exactly one of: $ids.\n"
    try {
        val reply = prop.call(mission, root, "select.$mode$k")
        sel.usd += reply.costUsd
        val choice = Regex("""```choice\s*([A-Za-z0-9_-]+)\s*```""", RegexOption.DOT_MATCHES_ALL).find(reply.text)
            ?: throw IllegalArgumentException("no ```choice block in the reply")
        val anon = choice.groupValues[1].trim()
        if (anon !in sel.idMap) throw IllegalArgumentException("chose $anon, not in $ids")
        sel.chosenId = anon
        sel.chosenLabel = sel.idMap.getValue(anon)
        sel.why = Regex("""(?s)<why>(.*?)</why>""").find(reply.text)?.groupValues?.get(1)?.trim().orEmpty().take(2000)
        sel.ok = true
    } catch (ex: Exception) {
        val msg = ex.message.orEmpty()
        if (ex is ProposerError) sel.usd += ex.costUsd
        val base = pool.keys.filter { isBaseLabel(it) }.sorted()
        if (base.isNotEmpty()) {
            sel.chosenLabel = base.first()
            sel.chosenId = sel.idMap.entries.firstOrNull { it.value == sel.chosenLabel }?.key.orEmpty()
            sel.fallback = true
            sel.error = msg.take(400)
        } else if (poolKind == "finals") {
            sel.chosenLabel = pool.keys.sorted().first()
            sel.chosenId = sel.idMap.entries.firstOrNull { it.value == sel.chosenLabel }?.key.orEmpty()
            sel.fallback = true
            sel.error = msg.take(400)
        } else {
            sel.error = (msg.take(350) + "; no delivered base artifact was available for a neutral fallback").take(400)
            return sel
        }
    }
    val chosenRv = pool.getValue(sel.chosenLabel)
    sel.chosenRunId = chosenRv.runId
    sel.chosenIsBase = isBaseLabel(sel.chosenLabel)
    persistSelection(sel, root, chosenRv.runDir)
    return sel
}

fun reflectAdoption(
    taskId: String,
    sel: Selection,
    candidates: Map<String, RunView>,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    workDir: Path,
    decisions: Map<String, String>? = null,
): Map<String, String> {
    if (!sel.ok) return emptyMap()
    val chosen = candidates[sel.chosenLabel] ?: return emptyMap()
    val root = workDir.resolve("reflection").resolve("${sel.mode}${sel.k}")
    deleteRecursive(root)
    val harnesses = workDir.resolve("harnesses")
    val evidence = build(
        root,
        adapter,
        taskId,
        candidates.values.toList(),
        harnessDir = harnesses.resolve(sel.chosenLabel),
        pool = candidates
            .filterKeys { !it.startsWith("base") }
            .map { (label, rollout) -> Triple(label, harnesses.resolve(label), rollout) },
        decisions = decisions,
    )
    val baseSrc = harnesses.resolve("base").takeIf { it.isDirectory() } ?: adapter.baseHarness()
    if (baseSrc.isDirectory()) copyTreeTo(baseSrc, root.resolve("base_harness"))
    root.resolve("adoption.json").writeText(
        prettyJson(
            mapOf(
                "chosen_label" to sel.chosenLabel,
                "candidate_ids" to sel.idMap,
                "reason" to sel.why,
            ),
        ) + "\n",
    )
    val experience = distilExperience(taskId, sel, adapter, prop, root, evidence.layout)
    sel.experience = experience
    persistSelection(sel, workDir.resolve("selection").resolve("${sel.mode}${sel.k}"), chosen.runDir)
    return experience
}

private fun distilExperience(
    taskId: String,
    sel: Selection,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    root: Path,
    layout: String,
): Map<String, String> {
    val mission = buildString {
        appendLine(experience(resolvePrompts(adapter, taskId)))
        appendLine()
        appendLine("# WHAT HAPPENED")
        appendLine()
        appendLine("Harness ${sel.chosenLabel} was adopted. The selection reasoning was:")
        appendLine()
        appendLine(sel.why)
        appendLine()
        appendLine(layout)
    }
    val expRoot = root.resolveSibling("${root.fileName}.experience")
    deleteRecursive(expRoot)
    copyTreeTo(root, expRoot)
    return try {
        val reply = prop.call(mission, expRoot, "experience.${sel.mode}${sel.k}")
        sel.usd += reply.costUsd
        if (reply.text.trim() == "NO_ENTRY") return emptyMap()
        Regex("""(?s)<edits>(.*?)</edits>""").find(reply.text)?.groupValues?.get(1)?.trim()?.let {
            root.resolve("edits.md").writeText(it + "\n")
        }
        val body = Regex("""(?s)<experience>(.*?)</experience>""").find(reply.text)?.groupValues?.get(1)?.trim()
            ?: return emptyMap()
        val out = linkedMapOf<String, String>()
        body.lineSequence().forEach { line ->
            if (':' !in line) return@forEach
            val (key, value) = line.split(':', limit = 2)
            val k = key.trim().lowercase()
            if (k in setOf("cue", "lesson", "evidence", "confidence")) out[k] = value.trim()
        }
        if (out.keys.containsAll(setOf("cue", "lesson", "evidence"))) out else emptyMap()
    } catch (ex: ProposerError) {
        sel.usd += ex.costUsd
        emptyMap()
    } catch (_: Exception) {
        emptyMap()
    }
}

fun persistSelection(sel: Selection, root: Path, runDir: Path) {
    try {
        root.resolve("selection.json").writeText(selectionJson(sel, runDir))
    } catch (exc: Exception) {
        sel.ok = false
        sel.error = (sel.error + " | could not persist selection: $exc").take(400)
    }
}

private fun selectionJson(sel: Selection, runDir: Path): String {
    val map = LinkedHashMap<String, Any?>(sel.toMap())
    map["chosen_run_dir"] = runDir.toString()
    return prettyJson(map)
}

private fun prettyJson(value: Any?, indent: Int = 0): String = when (value) {
    null -> "null"
    is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
    is Number, is Boolean -> value.toString()
    is Map<*, *> -> {
        val pad = "  ".repeat(indent)
        val inner = value.entries.joinToString(",\n") { (k, v) ->
            "${pad}  \"${k}\": ${prettyJson(v, indent + 1)}"
        }
        if (inner.isEmpty()) "{}" else "{\n$inner\n$pad}"
    }
    is Collection<*> -> {
        val pad = "  ".repeat(indent)
        val inner = value.joinToString(",\n") { v -> "${pad}  ${prettyJson(v, indent + 1)}" }
        if (inner.isEmpty()) "[]" else "[\n$inner\n$pad]"
    }
    else -> "\"" + value.toString() + "\""
}

private fun deleteRecursive(path: Path) {
    if (path.exists()) {
        path.toFile().walkBottomUp().forEach { Files.deleteIfExists(it.toPath()) }
    }
}
