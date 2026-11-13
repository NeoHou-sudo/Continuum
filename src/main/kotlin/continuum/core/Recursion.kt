package continuum.core

import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.io.path.createDirectories
import kotlin.io.path.exists

const val STAGE_ATTEMPTS = 2
const val PHASE_WIDTH = 2
const val TRANSPORT_ATTEMPTS = 2

data class Stage(
    val label: String,
    val dim: String,
    val tree: Tree,
    val keptBase: Boolean = false,
    val fellBack: Boolean = false,
    val error: String = "",
    val usd: Double = 0.0,
    val attempts: Int = 0,
    val cached: Boolean = false,
    val notes: String = "",
    val executionFailed: Boolean = false,
)

data class ModeResult(
    val mode: String,
    val taskId: String,
    val k: Int,
    val stages: MutableList<Stage> = mutableListOf(),
    val trees: MutableMap<String, Tree> = linkedMapOf(),
    val rollouts: MutableMap<String, RunView> = linkedMapOf(),
    val finals: MutableList<String> = mutableListOf(),
    val ledger: Ledger? = null,
    var similarity: Map<String, Any>? = null,
    val errors: MutableList<String> = mutableListOf(),
) {
    val ok: Boolean
        get() = finals.isNotEmpty() && errors.isEmpty() && stages.none { it.executionFailed }

    fun toMap(): Map<String, Any?> = mapOf(
        "mode" to mode,
        "task_id" to taskId,
        "k" to k,
        "finals" to finals.toList(),
        "ok" to ok,
        "fell_back" to stages.filter { it.fellBack }.map { it.label },
        "kept_base" to stages.filter { it.keptBase }.map { it.label },
        "stages" to stages.map { s ->
            mapOf(
                "label" to s.label,
                "dim" to s.dim,
                "fell_back" to s.fellBack,
                "kept_base" to s.keptBase,
                "execution_failed" to s.executionFailed,
                "attempts" to s.attempts,
                "usd" to s.usd,
                "cached" to s.cached,
                "notes" to s.notes,
                "error" to s.error.take(400),
            )
        },
        "similarity" to similarity,
        "ledger" to ledger?.toMap(),
        "errors" to errors.toList(),
    )
}

private fun acceptTree(
    surface: SurfaceSpec,
    adapter: BenchmarkAdapter,
    new: MutableMap<String, String>,
    fallback: Tree,
    label: String,
): Pair<Boolean, String> {
    autotrigger(surface, new)
    val changed = diffSummary(surface, fallback, new)
    val kept = !(changed["added"] as List<*>).isNotEmpty() &&
        !(changed["removed"] as List<*>).isNotEmpty() &&
        !(changed["modified"] as List<*>).isNotEmpty()
    return try {
        validate(
            surface,
            new,
            allowSubagents = adapter.spec.allowSubagents,
            reservedScripts = RESERVED_SCRIPTS + adapter.spec.reservedScripts,
        )
        adapter.validateTree(new)
        assertTreeHasNoGraderVerdicts(new)
        kept to ""
    } catch (ex: IllegalArgumentException) {
        kept to ex.message.orEmpty()
    }
}

fun runStage(
    label: String,
    dim: String,
    job: String,
    fallback: Tree,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    ctxDir: Path,
    taskId: String,
    rollouts: List<RunView>,
    harnessDir: Path?,
    libraryDir: Path?,
    pool: List<Triple<String, Path, RunView?>> = emptyList(),
    decisions: Map<String, String>? = null,
): Stage {
    val surface = adapter.substrate.surface()
    val treeCtx = try {
        build(ctxDir.resolve(label), adapter, taskId, rollouts, harnessDir, libraryDir, pool, decisions)
    } catch (ex: Exception) {
        return Stage(
            label = label,
            dim = dim,
            tree = fallback,
            fellBack = true,
            error = "could not build evidence: ${ex.javaClass.simpleName}: ${ex.message}".take(400),
            attempts = 0,
        )
    }
    val mission = mission(treeCtx, job)
    var err = ""
    var spentUsd = 0.0
    var spentCalls = 0
    var allCached = true
    var executionFailed = false
    for (attempt in 1..STAGE_ATTEMPTS) {
        try {
            val reply = prop.call(
                mission + if (err.isNotBlank()) {
                    "\n\n# YOUR PREVIOUS ATTEMPT WAS REJECTED\n\n$err\n\nFix it in `context/harness/` and reply again."
                } else {
                    ""
                },
                treeCtx.root,
                "$label.a$attempt",
                harvest = "context/harness",
                maxAttempts = TRANSPORT_ATTEMPTS,
            )
            spentUsd += reply.costUsd
            spentCalls += if (reply.cached) 0 else maxOf(1, reply.attempts)
            allCached = allCached && reply.cached
            val ws = reply.workspace
            if (ws == null) {
                err = "the harness directory did not come back from the session"
                continue
            }
            val rejected = mutableListOf<String>()
            val new = readTree(surface, ws, rejected).toMutableMap()
            if (new.isEmpty()) {
                err = "`context/harness/` came back empty"
                continue
            }
            if (rejected.isNotEmpty()) {
                err = "off-surface files: ${rejected.sorted().take(6).joinToString(", ")}"
                writeTree(surface, new, treeCtx.root.resolve("harness"))
                continue
            }
            val (kept, acceptErr) = acceptTree(surface, adapter, new, fallback, label)
            if (acceptErr.isNotEmpty()) {
                err = acceptErr
                writeTree(surface, new, treeCtx.root.resolve("harness"))
                continue
            }
            val notes = Regex("""(?s)<notes>(.*?)</notes>""").find(reply.text)?.groupValues?.get(1)?.trim()
                ?: reply.text.trim()
            return Stage(
                label = label,
                dim = dim,
                tree = new,
                keptBase = kept,
                usd = spentUsd,
                attempts = spentCalls,
                cached = allCached,
                notes = notes,
            )
        } catch (ex: ProposerError) {
            err = ex.message.orEmpty()
            executionFailed = true
            spentCalls += ex.attempts.takeIf { it > 0 } ?: TRANSPORT_ATTEMPTS
            spentUsd += ex.costUsd
            allCached = false
            break
        }
    }
    return Stage(
        label = label,
        dim = dim,
        tree = fallback,
        fellBack = true,
        error = err.take(400),
        usd = spentUsd,
        attempts = spentCalls,
        cached = allCached,
        executionFailed = executionFailed,
    )
}

private fun recordSessions(ledger: Ledger, stages: List<Stage>) {
    for (stage in stages) {
        ledger.session(stage.label, stage.usd, cached = stage.cached, attempts = stage.attempts)
    }
}

private fun roll(
    adapter: BenchmarkAdapter,
    ledger: Ledger,
    taskId: String,
    label: String,
    tree: Tree?,
    runIdOf: (String) -> String,
    workDir: Path,
    record: Boolean = true,
): RunView {
    val hdir = tree?.let { writeTree(adapter.substrate.surface(), it, workDir.resolve("harnesses").resolve(label)) }
    val runId = runIdOf(label)
    val rv = try {
        val rd = adapter.execute(taskId, hdir, runId)
        val exists = rd.exists()
        RunView(
            label = label,
            runId = runId,
            runDir = rd,
            ok = exists,
            delivered = exists && adapter.delivered(rd),
            error = if (exists) "" else "adapter returned a missing run directory",
        )
    } catch (ex: Exception) {
        RunView(
            label = label,
            runId = runId,
            runDir = workDir.resolve("missing"),
            ok = false,
            delivered = false,
            error = "${ex.javaClass.simpleName}: ${ex.message}",
        )
    }
    if (record) ledger.rollout(label)
    return rv
}

private fun rollMany(
    adapter: BenchmarkAdapter,
    ledger: Ledger,
    taskId: String,
    items: List<Pair<String, Tree>>,
    runIdOf: (String) -> String,
    workDir: Path,
    width: Int = PHASE_WIDTH,
): Map<String, RunView> {
    if (items.isEmpty()) return emptyMap()
    val workers = maxOf(1, minOf(items.size, width))
    val rolled: List<RunView> = if (workers == 1) {
        items.map { (label, tree) ->
            roll(adapter, ledger, taskId, label, tree, runIdOf, workDir, record = true)
        }
    } else {
        val pool = Executors.newFixedThreadPool(workers)
        try {
            val got = pool.invokeAll(
                items.map { (label, tree) ->
                    Callable {
                        roll(adapter, ledger, taskId, label, tree, runIdOf, workDir, record = false)
                    }
                },
            ).map { it.get() }
            for ((label, _) in items) {
                ledger.rollout(label)
            }
            got
        } finally {
            pool.shutdownNow()
        }
    }
    return linkedMapOf<String, RunView>().also { out ->
        items.zip(rolled).forEach { (pair, rv) -> out[pair.first] = rv }
    }
}

private inline fun <T, R> mapInParallel(
    items: List<T>,
    workers: Int,
    crossinline block: (T) -> R,
): List<R> {
    if (items.isEmpty()) return emptyList()
    val n = maxOf(1, minOf(items.size, workers))
    if (n == 1) return items.map(block)
    val pool = Executors.newFixedThreadPool(n)
    return try {
        pool.invokeAll(items.map { item -> Callable { block(item) } }).map { it.get() }
    } finally {
        pool.shutdownNow()
    }
}

fun runParallel(
    taskId: String,
    k: Int,
    base: List<RunView>,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    workDir: Path,
    runIdOf: (String) -> String,
    baseTree: Tree,
    libraryDir: Path? = null,
): ModeResult {
    val surface = adapter.substrate.surface()
    val ledger = Ledger("agg", taskId, k)
    for (r in base) ledger.rollout(r.label)
    val result = ModeResult("agg", taskId, k, ledger = ledger)
    result.rollouts.putAll(base.associateBy { it.label })
    val ctxDir = workDir.resolve("context")
    ctxDir.createDirectories()
    val prompts = resolvePrompts(adapter, taskId)
    val baseDir = writeTree(surface, baseTree, workDir.resolve("harnesses").resolve("base"))
    val specs = (1..k).flatMap { i -> listOf(Triple("${"INV".lowercase()}$i", "INV", i), Triple("${"DOM".lowercase()}$i", "DOM", i)) }
    val stages = mapInParallel(specs, PHASE_WIDTH) { (lbl, d, i) ->
        runStage(
            label = lbl,
            dim = d,
            job = propose(prompts, d, surface, k, i),
            fallback = baseTree,
            adapter = adapter,
            prop = prop,
            ctxDir = ctxDir,
            taskId = taskId,
            rollouts = base,
            harnessDir = baseDir,
            libraryDir = libraryDir,
        )
    }
    recordSessions(ledger, stages)
    stages.forEach { stage ->
        result.stages += stage
        result.trees[stage.label] = stage.tree
    }
    result.rollouts.putAll(rollMany(adapter, ledger, taskId, stages.map { it.label to it.tree }, runIdOf, workDir))
    val poolEv = stages.map { stage ->
        Triple(stage.label, workDir.resolve("harnesses").resolve(stage.label), result.rollouts[stage.label])
    }
    val aggLabels = (1..k).map { "agg$it" }
    val aggs = mapInParallel(aggLabels, PHASE_WIDTH) { lbl ->
        val i = lbl.removePrefix("agg").toInt()
        runStage(
            label = lbl,
            dim = "AGG",
            job = aggregate(prompts, surface, k, i),
            fallback = baseTree,
            adapter = adapter,
            prop = prop,
            ctxDir = ctxDir,
            taskId = taskId,
            rollouts = base,
            harnessDir = baseDir,
            libraryDir = libraryDir,
            pool = poolEv,
            decisions = stages.associate { it.label to (it.notes.ifBlank { it.error }) },
        )
    }
    recordSessions(ledger, aggs)
    aggs.forEach { stage ->
        result.stages += stage
        result.trees[stage.label] = stage.tree
        result.finals += stage.label
    }
    result.rollouts.putAll(rollMany(adapter, ledger, taskId, aggs.map { it.label to it.tree }, runIdOf, workDir))
    result.similarity = diversity(aggs.associate { it.label to it.tree })
    ledger.assertIdentity()
    return result
}

fun runSequential(
    taskId: String,
    k: Int,
    base: List<RunView>,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    workDir: Path,
    runIdOf: (String) -> String,
    baseTree: Tree,
    libraryDir: Path? = null,
): ModeResult {
    val surface = adapter.substrate.surface()
    val ledger = Ledger("seq", taskId, k)
    for (r in base) ledger.rollout(r.label)
    val result = ModeResult("seq", taskId, k, ledger = ledger)
    result.rollouts.putAll(base.associateBy { it.label })
    val ctxDir = workDir.resolve("context")
    ctxDir.createDirectories()
    val prompts = resolvePrompts(adapter, taskId)
    var currentHarness = baseTree.toMutableMap()
    var history = listOf<Triple<String, Path, RunView?>>()
    for (t in 1..k) {
        val currentLabel = if (t > 1) "c${t - 1}" else "base"
        val currentDir = writeTree(surface, currentHarness, workDir.resolve("harnesses").resolve(currentLabel))
        val invDom = listOf(Triple("inv$t", "INV", t), Triple("dom$t", "DOM", t))
        val stages = mapInParallel(invDom, PHASE_WIDTH) { (lbl, dim, round) ->
            runStage(
                label = lbl,
                dim = dim,
                job = propose(prompts, dim, surface, k, round, if (k > 1) round else null),
                fallback = currentHarness,
                adapter = adapter,
                prop = prop,
                ctxDir = ctxDir,
                taskId = taskId,
                rollouts = base,
                harnessDir = currentDir,
                libraryDir = libraryDir,
                pool = history,
                decisions = result.stages.associate { it.label to (it.notes.ifBlank { it.error }) },
            )
        }
        recordSessions(ledger, stages)
        stages.forEach { stage ->
            result.stages += stage
            result.trees[stage.label] = stage.tree
        }
        result.rollouts.putAll(rollMany(adapter, ledger, taskId, stages.map { it.label to it.tree }, runIdOf, workDir))
        val roundPool = history + stages.map { stage ->
            Triple(stage.label, workDir.resolve("harnesses").resolve(stage.label), result.rollouts[stage.label])
        }
        val ck = "c$t"
        val compJob = if (k == 1) aggregate(prompts, surface, 1, 1) else composeRound(prompts, surface, t, k)
        val comp = runStage(
            label = ck,
            dim = "COMPOSE",
            job = compJob,
            fallback = currentHarness,
            adapter = adapter,
            prop = prop,
            ctxDir = ctxDir,
            taskId = taskId,
            rollouts = base,
            harnessDir = currentDir,
            libraryDir = libraryDir,
            pool = roundPool,
            decisions = result.stages.associate { it.label to (it.notes.ifBlank { it.error }) },
        )
        recordSessions(ledger, listOf(comp))
        result.stages += comp
        result.trees[ck] = comp.tree
        result.rollouts[ck] = roll(adapter, ledger, taskId, ck, comp.tree, runIdOf, workDir)
        history = roundPool + Triple(ck, workDir.resolve("harnesses").resolve(ck), result.rollouts[ck])
        currentHarness = comp.tree.toMutableMap()
    }
    result.finals.clear()
    result.finals.addAll((1..k).map { "c$it" })
    ledger.assertIdentity()
    return result
}

fun runMode(
    mode: String,
    taskId: String,
    k: Int,
    base: List<RunView>,
    adapter: BenchmarkAdapter,
    prop: Proposer,
    workDir: Path,
    runIdOf: (String) -> String,
    baseTree: Tree,
    libraryDir: Path? = null,
): ModeResult = when (mode) {
    "agg" -> runParallel(taskId, k, base, adapter, prop, workDir, runIdOf, baseTree, libraryDir)
    "seq" -> runSequential(taskId, k, base, adapter, prop, workDir, runIdOf, baseTree, libraryDir)
    else -> throw IllegalArgumentException("unknown mode $mode")
}
