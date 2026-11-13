package continuum.core

import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Instant
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.writeText

val MODES = listOf("agg", "seq")

fun modeToken(name: String): String = when (name.lowercase()) {
    "agg", "parallel" -> "agg"
    "seq", "sequential" -> "seq"
    else -> throw IllegalArgumentException("unknown mode $name")
}

data class Namespace(
    val benchmark: String,
    val substrate: String,
    val mode: String,
    val k: Int,
    val seed: Int? = null,
    val tag: String = "",
) {
    override fun toString(): String = ns(benchmark, substrate, mode, k, seed, tag)

    fun runId(taskId: String, label: String): String = "$this/$taskId/$label"

    fun taskDir(root: Path, taskId: String): Path = root.resolve(toString()).resolve(taskId.replace("/", "__"))
}

fun ns(
    benchmark: String,
    substrate: String,
    mode: String,
    k: Int,
    seed: Int? = null,
    tag: String = "",
): String {
    require(mode in MODES) { "unknown mode $mode" }
    require(substrate.isNotBlank()) { "namespace needs a substrate name" }
    var out = "$benchmark-$substrate-$mode$k"
    if (seed != null) out += "-s$seed"
    if (tag.isNotBlank()) out += "-$tag"
    return out
}

fun streamOrder(
    tasksByDomain: Map<String, List<String>>,
    seed: Int?,
    referenceDomainOrder: List<String>,
): List<Pair<String, String>> {
    val domains = tasksByDomain.keys.sorted()
    val orderedDomains = if (seed == null) {
        val refSet = referenceDomainOrder.toSet()
        val missing = domains.filter { it !in refSet }
        if (missing.isNotEmpty()) {
            throw IllegalArgumentException(
                "reference_domain_order does not cover domain(s) $missing",
            )
        }
        referenceDomainOrder.filter { it in tasksByDomain }
    } else {
        domains.toMutableList().also { PythonRandom("$seed:__domains__").shuffle(it) }
    }
    val out = mutableListOf<Pair<String, String>>()
    for (d in orderedDomains) {
        var tasks = tasksByDomain.getValue(d).sorted()
        if (seed != null) {
            tasks = tasks.toMutableList().also { PythonRandom("$seed:$d").shuffle(it) }
        }
        tasks.forEach { out += d to it }
    }
    return out
}

data class TaskResult(
    val taskId: String,
    val domain: String,
    val k: Int,
    val seed: Int? = null,
    var status: String = "running",
    var inputs: String? = null,
    val modes: MutableMap<String, Any?> = linkedMapOf(),
    val selections: MutableMap<String, Any?> = linkedMapOf(),
    val base: MutableList<Any?> = mutableListOf(),
    val errors: MutableList<String> = mutableListOf(),
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "task_id" to taskId,
        "domain" to domain,
        "k" to k,
        "seed" to seed,
        "status" to status,
        "inputs" to inputs,
        "base" to base.toList(),
        "modes" to modes.toMap(),
        "selections" to selections.toMap(),
        "errors" to errors.toList(),
    )
}

fun runDomain(
    domain: String,
    taskIds: List<String>,
    k: Int,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    runsRoot: Path,
    libraryRoot: Path,
    modes: List<String> = MODES,
    seed: Int? = null,
    tag: String = "",
    poolPolicy: String = "finals",
    selectorProp: Proposer? = null,
): Map<String, Any?> {
    val surface = adapter.substrate.surface()
    val libs = modes.associateWith { mode ->
        Library(libraryRoot.resolve(mode), domain, surface)
    }
    val out = linkedMapOf<String, Any?>(
        "domain" to domain,
        "n_tasks" to taskIds.size,
        "seed" to seed,
        "done" to 0,
        "failed" to 0,
        "tasks" to mutableListOf<Map<String, Any?>>(),
    )
    val taskRows = out["tasks"] as MutableList<Map<String, Any?>>
    taskIds.forEachIndexed { i, tid ->
        libs.values.forEach { it.retain(taskIds.take(i)) }
        val before = libs.mapValues { it.value.entries().size }
        try {
            val result = runTask(
                tid,
                k,
                adapter,
                prop,
                runsRoot,
                modes,
                seed,
                tag,
                libs,
                poolPolicy,
                selectorProp,
            )
            if (result.status in setOf("ok", "skipped")) {
                out["done"] = (out["done"] as Int) + 1
                taskRows.add(
                    mapOf("task" to tid, "status" to result.status, "library_entries_before" to before),
                )
            } else {
                out["failed"] = (out["failed"] as Int) + 1
                taskRows.add(
                    mapOf(
                        "task" to tid,
                        "status" to result.status,
                        "error" to (result.errors.joinToString("; ").ifBlank { result.status }),
                        "library_entries_before" to before,
                    ),
                )
            }
        } catch (ex: Exception) {
            out["failed"] = (out["failed"] as Int) + 1
            taskRows.add(mapOf("task" to tid, "status" to "exception", "error" to ex.message))
        }
    }
    return out
}

/** Test seam: when non-null, replaces [runMode] inside [runTask]. */
@Volatile
var runModeOverride: (
    (
        mode: String,
        taskId: String,
        k: Int,
        base: List<RunView>,
        adapter: BenchmarkAdapter,
        prop: Proposer,
        workDir: Path,
        runIdOf: (String) -> String,
        baseTree: Tree,
        libraryDir: Path?,
    ) -> ModeResult
)? = null

fun runTask(
    taskId: String,
    k: Int,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    runsRoot: Path,
    modes: List<String> = MODES,
    seed: Int? = null,
    tag: String = "",
    libraries: Map<String, Library>,
    poolPolicy: String = "finals",
    selectorProp: Proposer? = null,
): TaskResult {
    require(k >= 1)
    val bench = adapter.spec.name
    val sub = adapter.substrate.name
    val domain = adapter.domainOf(taskId)
    val res = TaskResult(taskId, domain, k, seed)
    val baseNs = Namespace(bench, sub, "agg", k, seed, tag)
    val work = baseNs.taskDir(runsRoot, taskId)
    work.createDirectories()
    val summaryPath = work.resolve("summary.json")
    res.inputs = taskInputs(adapter, taskId)
    if (summaryPath.isRegularFile() && resumeTaskSummary(summaryPath, taskId, k, adapter, runsRoot, modes, seed, tag, res)) {
        return res
    }
    val surface = adapter.substrate.surface()
    val baseTree = readTree(surface, adapter.baseHarness())
    val labels = (1..k).map { "base$it" }
    val pending = labels.map { it to baseNs.runId(taskId, it) }
    val rolled = rollBases(taskId, adapter, pending, work.resolve("missing"))
    val base = labels.map { rolled.getValue(it) }
    res.base.addAll(base.map { mapOf("label" to it.label, "run_id" to it.runId, "run_dir" to it.runDir.toString()) })
    if (base.none { it.ok }) {
        val err = "no base rollout produced anything"
        res.status = "base-failed"
        res.errors += err
        modes.forEach { mode ->
            res.modes[mode] = mapOf("ok" to false, "error" to err)
            res.selections[mode] = Selection(taskId, mode, k, error = err).toMap()
        }
        writeTaskSummary(summaryPath, res)
        return res
    }
    for (mode in modes) {
        val n = Namespace(bench, sub, mode, k, seed, tag)
        try {
            runOneMode(
                mode,
                taskId,
                k,
                base,
                adapter,
                prop,
                n,
                runsRoot,
                libraries[mode],
                baseTree,
                poolPolicy,
                res,
                selectorProp ?: prop,
            )
        } catch (ex: Exception) {
            val err = "${ex.javaClass.simpleName}: ${ex.message}"
            @Suppress("UNCHECKED_CAST")
            val priorUsd = ((res.selections[mode] as? Map<*, *>)?.get("usd") as? Number)?.toDouble() ?: 0.0
            res.modes[mode] = mapOf("ok" to false, "error" to err)
            res.selections[mode] = Selection(taskId, mode, k, error = err, usd = priorUsd).toMap()
            res.errors += "$mode: $err"
        }
        res.status = "partial"
        writeTaskSummary(summaryPath, res)
    }
    res.status = mergedStatus(res.toMap())
    writeTaskSummary(summaryPath, res)
    return res
}

private fun runOneMode(
    mode: String,
    taskId: String,
    k: Int,
    base: List<RunView>,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    n: Namespace,
    runsRoot: Path,
    modeLib: Library?,
    baseTree: Tree,
    poolPolicy: String,
    res: TaskResult,
    selector: Proposer,
) {
    val workDir = n.taskDir(runsRoot, taskId)
    val libDir = modeLib?.contextDir()
    val runIdOf = { lbl: String -> n.runId(taskId, lbl) }
    val hook = runModeOverride
    val r = if (hook != null) {
        hook(mode, taskId, k, base, adapter, prop, workDir, runIdOf, baseTree, libDir)
    } else {
        runMode(mode, taskId, k, base, adapter, prop, workDir, runIdOf, baseTree, libDir)
    }
    res.modes[mode] = r.toMap()
    res.errors += r.stages.filter { it.executionFailed }.map {
        "$mode: ${it.label}: proposer execution failed: ${it.error}"
    }
    val candidates = selectionPool(mode, k, r.rollouts, base)
    val sel = if (poolPolicy == "finals" && k == 1) {
        trivialSelection(taskId, k, mode, candidates, adapter, workDir)
    } else {
        runSelection(taskId, k, mode, candidates, adapter, selector, workDir, poolKind = "finals")
    }
    if (modeLib != null && sel.ok) {
        reflectAdoption(
            taskId,
            sel,
            r.rollouts,
            adapter,
            selector,
            workDir,
            decisions = r.stages.associate { it.label to (it.notes.ifBlank { it.error }) },
        )
    }
    val d = LinkedHashMap(sel.toMap())
    d["selected_at"] = Instant.now().toString()
    d["chosen_run_dir"] = candidates[sel.chosenLabel]?.runDir?.toString().orEmpty()
    val chosenTree = r.trees[sel.chosenLabel] ?: baseTree
    d["chosen_tree_is_base"] = treeIsBase(adapter.substrate.surface(), baseTree, chosenTree)
    if (sel.chosenLabel.isNotBlank()) {
        d["harness_fingerprint"] = fingerprint(workDir.resolve("harnesses").resolve(sel.chosenLabel))
    }
    res.selections[mode] = d
    if (!sel.ok) res.errors += "$mode: selection failed: ${sel.error}"
    val chosen = candidates[sel.chosenLabel]
    if (sel.ok && chosen != null && !chosen.delivered) {
        res.errors += "$mode: selected run ${chosen.runId} produced no deliverable"
    }
    val exp = sel.experience
    if (modeLib != null && sel.ok && hasExperience(exp)) {
        try {
            modeLib.add(taskId, chosenTree, why = sel.why, label = sel.chosenLabel, runId = sel.chosenRunId, experience = exp)
        } catch (ex: Exception) {
            sel.ok = false
            sel.error = "${ex.javaClass.simpleName}: ${ex.message}"
            val failed = LinkedHashMap(sel.toMap())
            failed["selected_at"] = d["selected_at"]
            failed["chosen_run_dir"] = ""
            failed["chosen_label"] = ""
            failed["chosen_id"] = ""
            failed["ok"] = false
            res.selections[mode] = failed
            throw ex
        }
    }
}

private fun treeIsBase(surface: SurfaceSpec, baseTree: Tree, tree: Tree): Boolean {
    val chg = diffSummary(surface, baseTree, tree)
    return (chg["added"] as List<*>).isEmpty() &&
        (chg["removed"] as List<*>).isEmpty() &&
        (chg["modified"] as List<*>).isEmpty()
}

private fun rollBases(
    taskId: String,
    adapter: BenchmarkAdapter,
    pending: List<Pair<String, String>>,
    deadDir: Path,
): Map<String, RunView> {
    val rolled = linkedMapOf<String, RunView>()
    for ((label, rid) in pending) {
        try {
            val rd = adapter.execute(taskId, null, rid)
            rolled[label] = RunView(label, rid, rd, ok = true, delivered = adapter.delivered(rd))
        } catch (ex: Exception) {
            deadDir.createDirectories()
            rolled[label] = RunView(
                label,
                rid,
                deadDir,
                ok = false,
                delivered = false,
                error = "${ex.javaClass.simpleName}: ${ex.message}",
            )
        }
    }
    return rolled
}

private fun taskInputs(adapter: BenchmarkAdapter, taskId: String): String? = try {
    inputsFingerprint(adapter.taskPrompt(taskId), adapter.taskFiles(taskId))
} catch (_: Exception) {
    null
}

private fun mergedStatus(merged: Map<String, Any?>): String {
    val modes = merged["modes"] as? Map<*, *> ?: emptyMap<String, Any>()
    val selections = merged["selections"] as? Map<*, *> ?: emptyMap<String, Any>()
    val ok = modes.isNotEmpty() &&
        (merged["errors"] as? List<*>)?.isEmpty() != false &&
        modes.all { (mode, value) ->
            (value as? Map<*, *>)?.get("ok") == true &&
                (selections[mode] as? Map<*, *>)?.get("ok") == true &&
                !(selections[mode] as? Map<*, *>)?.get("chosen_label").toString().isNullOrBlank()
        }
    return if (ok) "ok" else "partial"
}

internal fun resumeTaskSummary(
    summaryPath: Path,
    taskId: String,
    k: Int,
    adapter: BenchmarkAdapter,
    runsRoot: Path,
    modes: List<String>,
    seed: Int?,
    tag: String,
    res: TaskResult,
): Boolean {
    val got = try {
        gsonToMap(JsonParser.parseString(summaryPath.readText()).asJsonObject)
    } catch (_: Exception) {
        return false
    }
    if (got["status"] !in setOf("ok", "partial")) return false
    if (got["inputs"] != null && res.inputs != null && got["inputs"] != res.inputs) return false
    @Suppress("UNCHECKED_CAST")
    val cachedModes = got["modes"] as? Map<String, Map<String, Any?>> ?: return false
    @Suppress("UNCHECKED_CAST")
    val cachedSels = got["selections"] as? Map<String, Map<String, Any?>> ?: return false
  val missing = modes.filter { mode ->
        val m = cachedModes[mode]
        val s = cachedSels[mode]
        m?.get("ok") != true || s?.get("ok") != true || s["chosen_label"].toString().isBlank()
    }
    if (missing.isNotEmpty()) return false
    for (mode in modes) {
        val sel = cachedSels.getValue(mode)
        val n = Namespace(adapter.spec.name, adapter.substrate.name, mode, k, seed, tag)
        val harnessDir = n.taskDir(runsRoot, taskId).resolve("harnesses").resolve(sel["chosen_label"].toString())
        val runDir = Path.of(sel["chosen_run_dir"].toString())
        try {
            if (!runDir.isDirectory()) throw IllegalArgumentException("adopted run directory is missing")
            val artifact = adapter.deliverableText(runDir)
            if (artifact.isBlank()) throw IllegalArgumentException("adopted output is missing")
            if (!isTree(adapter.substrate.surface(), harnessDir)) throw IllegalArgumentException("adopted harness is missing")
            val fp = sel["harness_fingerprint"]?.toString()
            if (!fp.isNullOrBlank() && fingerprint(harnessDir) != fp) {
                throw IllegalArgumentException("adopted harness has changed")
            }
        } catch (_: Exception) {
            return false
        }
    }
    res.status = "skipped"
    res.base.addAll((got["base"] as? List<*>) ?: emptyList())
    res.modes.putAll(cachedModes)
    res.selections.putAll(cachedSels)
    res.errors.addAll((got["errors"] as? List<String>) ?: emptyList())
    return true
}

internal fun taskInputsOf(adapter: BenchmarkAdapter, taskId: String): String? = taskInputs(adapter, taskId)

internal fun writeTaskSummary(summaryPath: Path, res: TaskResult) {
    var merged = res.toMap()
    if (summaryPath.isRegularFile()) {
        val old = try {
            gsonToMap(JsonParser.parseString(summaryPath.readText()).asJsonObject)
        } catch (_: Exception) {
            emptyMap()
        }
        val inputsChanged = res.inputs != null && old["inputs"] != null && old["inputs"] != res.inputs
        if (!inputsChanged) {
            for (key in listOf("modes", "selections")) {
                @Suppress("UNCHECKED_CAST")
                val prev = (old[key] as? Map<String, Any?>)?.toMutableMap() ?: linkedMapOf()
                @Suppress("UNCHECKED_CAST")
                val cur = (merged[key] as? Map<String, Any?>) ?: emptyMap()
                prev.putAll(cur)
                merged = merged.toMutableMap().also { it[key] = prev }
            }
            val errors = (merged["errors"] as? MutableList<String>) ?: mutableListOf()
            val seen = errors.map { prettyJson(it) }.toMutableSet()
            for (e in (old["errors"] as? List<*>) ?: emptyList<Any>()) {
                val err = e.toString()
                if (err == "no base rollout produced anything" && res.status in setOf("ok", "partial")) continue
                val mode = err.substringBefore(':')
                @Suppress("UNCHECKED_CAST")
                val modeOk = (res.modes[mode] as? Map<*, *>)?.get("ok") == true
                @Suppress("UNCHECKED_CAST")
                val sel = res.selections[mode] as? Map<*, *>
                if (modeOk && sel?.get("ok") == true && !sel["chosen_label"].toString().isBlank()) continue
                if (prettyJson(err) !in seen) {
                    errors.add(err)
                    seen.add(prettyJson(err))
                }
            }
            merged = merged.toMutableMap().also { it["errors"] = errors }
            if (merged["status"] in setOf("ok", "partial")) {
                merged = merged.toMutableMap().also { it["status"] = mergedStatus(merged) }
            }
        }
    }
    val tmp = summaryPath.resolveSibling("${summaryPath.fileName}.tmp")
    tmp.writeText(summaryJson(merged))
    Files.move(tmp, summaryPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

private fun summaryJson(map: Map<String, Any?>): String = prettyJson(map)

private fun prettyJson(value: Any?, indent: Int = 0): String = when (value) {
    null -> "null"
    is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
    is Number, is Boolean -> value.toString()
    is Map<*, *> -> {
        val pad = "  ".repeat(indent)
        val inner = value.entries.joinToString(",\n") { (k, v) -> "${pad}  \"${k}\": ${prettyJson(v, indent + 1)}" }
        if (inner.isEmpty()) "{}" else "{\n$inner\n$pad}"
    }
    is Collection<*> -> {
        val pad = "  ".repeat(indent)
        val inner = value.joinToString(",\n") { v -> "${pad}  ${prettyJson(v, indent + 1)}" }
        if (inner.isEmpty()) "[]" else "[\n$inner\n$pad]"
    }
    else -> "\"" + value.toString() + "\""
}

fun taskStream(
    adapter: BenchmarkAdapter,
    split: String = "all",
    seed: Int? = null,
    onlyDomains: List<String> = emptyList(),
    onlyTasks: List<String> = emptyList(),
    maxTasks: Int? = null,
): Map<String, List<String>> {
    val byDomain = linkedMapOf<String, MutableList<String>>()
    for (t in adapter.tasks(split)) {
        byDomain.getOrPut(adapter.domainOf(t)) { mutableListOf() }.add(t)
    }
    var filtered = byDomain.toMap()
    if (onlyDomains.isNotEmpty()) {
        val keep = onlyDomains.toSet()
        val missing = keep - filtered.keys
        require(missing.isEmpty()) { "only_domains names unknown domain(s) ${missing.sorted()}" }
        filtered = filtered.filterKeys { it in keep }
    }
    if (onlyTasks.isNotEmpty()) {
        val wanted = onlyTasks.toSet()
        val present = filtered.values.flatten().toSet()
        val missing = wanted - present
        require(missing.isEmpty()) { "only_tasks names unknown task id(s) ${missing.sorted()}" }
    }
    if (maxTasks != null) require(maxTasks >= 1) { "max_tasks must be positive, got $maxTasks" }
    val reference = filtered.keys.sortedWith(
        compareByDescending<String> { filtered.getValue(it).size }.thenBy { it },
    )
    val stream = streamOrder(filtered, seed, reference)
    val ordered = linkedMapOf<String, MutableList<String>>()
    for ((d, t) in stream) {
        if (onlyTasks.isNotEmpty() && t !in onlyTasks.toSet()) continue
        val bucket = ordered.getOrPut(d) { mutableListOf() }
        if (maxTasks != null && bucket.size >= maxTasks) continue
        bucket += t
    }
    return ordered.mapValues { it.value.toList() }
}

fun runSweep(
    k: Int,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    runsRoot: Path,
    libraryRoot: Path,
    split: String = "all",
    modes: List<String> = MODES,
    seed: Int? = null,
    tag: String = "",
    onlyDomains: List<String> = emptyList(),
    onlyTasks: List<String> = emptyList(),
    maxTasks: Int? = null,
    selectorProp: Proposer? = null,
    poolPolicy: String = "finals",
): Map<String, Any?> {
    val orderedTasks = taskStream(adapter, split, seed, onlyDomains, onlyTasks, maxTasks)
    val order = orderedTasks.keys.toList()
    val started = Instant.now().toString()
    val rows = order.map { d ->
        runDomain(
            d,
            orderedTasks.getValue(d),
            k,
            adapter,
            prop,
            runsRoot,
            libraryRoot,
            modes,
            seed,
            tag,
            poolPolicy,
            selectorProp,
        )
    }
    return mapOf(
        "benchmark" to adapter.spec.name,
        "substrate" to adapter.substrate.name,
        "k" to k,
        "modes" to modes,
        "seed" to seed,
        "tag" to tag,
        "domain_order" to order,
        "max_tasks" to maxTasks,
        "only_tasks" to onlyTasks,
        "started_at" to started,
        "finished_at" to Instant.now().toString(),
        "n_domains" to order.size,
        "domains" to rows,
    )
}

private fun gsonToMap(obj: com.google.gson.JsonObject): Map<String, Any?> {
    val out = linkedMapOf<String, Any?>()
    for ((key, value) in obj.entrySet()) {
        out[key] = gsonValue(value)
    }
    return out
}

private fun gsonValue(el: com.google.gson.JsonElement): Any? = when {
    el.isJsonNull -> null
    el.isJsonPrimitive -> {
        val p = el.asJsonPrimitive
        when {
            p.isBoolean -> p.asBoolean
            p.isNumber -> p.asNumber
            else -> p.asString
        }
    }
    el.isJsonObject -> gsonToMap(el.asJsonObject)
    el.isJsonArray -> el.asJsonArray.map { gsonValue(it) }
    else -> null
}
