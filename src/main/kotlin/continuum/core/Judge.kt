package continuum.core

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.io.path.createDirectories
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.writeText

fun hasGrade(nPassed: Int?, nCriteria: Int?): Boolean =
    nPassed != null && nCriteria != null && nCriteria > 0

data class Scored(
    val taskId: String,
    val mode: String,
    val k: Int,
    val label: String,
    val runId: String,
    val chosenIsBase: Boolean,
    val selectedAt: String = "",
    var nPassed: Int? = null,
    var nCriteria: Int? = null,
    var allPass: Boolean = false,
    var raw: Map<String, Any?> = emptyMap(),
    var error: String = "",
) {
    val graded: Boolean
        get() = hasGrade(nPassed, nCriteria)

    val frac: Double?
        get() = if (graded) nPassed!!.toDouble() / nCriteria!!.toDouble() else null
}

fun modeOf(sel: Map<String, Any?>): String =
    (sel["mode"] ?: sel["arm"] ?: "").toString()

fun judgeOne(
    adapter: BenchmarkAdapter,
    taskId: String,
    mode: String,
    k: Int,
    label: String,
    runId: String,
    runDir: Path,
    chosenIsBase: Boolean = false,
    selectedAt: String = "",
): Scored {
    val scored = Scored(taskId, mode, k, label, runId, chosenIsBase, selectedAt)
    val got = try {
        adapter.score(runDir, taskId)
    } catch (ex: Exception) {
        scored.error = "${ex.javaClass.simpleName}: ${ex.message}"
        return scored
    }
    if (got.isEmpty()) {
        scored.error = "judge returned nothing"
        return scored
    }
    scored.raw = got
    scored.nPassed = (got["n_passed"] as? Number)?.toInt()
    scored.nCriteria = (got["n_criteria"] as? Number)?.toInt()
    scored.allPass = (got["all_pass"] as? Boolean)
        ?: (scored.graded && scored.nPassed == scored.nCriteria)
    return scored
}

fun judgeSelections(
    adapter: BenchmarkAdapter,
    selections: List<Map<String, Any?>>,
    parallel: Int = 8,
): List<Scored> {
    if (selections.isEmpty()) return emptyList()
    val immediate = mutableListOf<Scored>()
    val work = mutableListOf<Callable<Scored>>()
    for (sel in selections) {
        val rd = sel["chosen_run_dir"]?.toString().orEmpty()
        val ok = sel["ok"] == true
        val label = sel["chosen_label"]?.toString().orEmpty()
        if (!ok || label.isBlank() || rd.isBlank()) {
            immediate += Scored(
                taskId = sel["task_id"]?.toString().orEmpty(),
                mode = modeOf(sel),
                k = (sel["k"] as? Number)?.toInt() ?: 0,
                label = label,
                runId = sel["chosen_run_id"]?.toString().orEmpty(),
                chosenIsBase = sel["chosen_is_base"] == true,
                selectedAt = sel["selected_at"]?.toString().orEmpty(),
                error = when {
                    !ok -> "selection not ok"
                    label.isBlank() -> "no chosen_label"
                    else -> "no chosen_run_dir"
                },
            )
            continue
        }
        work += Callable {
            judgeOne(
                adapter,
                sel["task_id"]?.toString().orEmpty(),
                modeOf(sel),
                (sel["k"] as? Number)?.toInt() ?: 0,
                label,
                sel["chosen_run_id"]?.toString().orEmpty(),
                Path.of(rd),
                chosenIsBase = sel["chosen_is_base"] == true,
                selectedAt = sel["selected_at"]?.toString().orEmpty(),
            )
        }
    }
    if (work.isEmpty()) return immediate
    val pool = Executors.newFixedThreadPool(maxOf(1, minOf(parallel, work.size)))
    return try {
        immediate + pool.invokeAll(work).map { it.get() }
    } finally {
        pool.shutdownNow()
    }
}

fun scoredToMap(row: Scored): Map<String, Any?> = linkedMapOf(
    "task_id" to row.taskId,
    "mode" to row.mode,
    "k" to row.k,
    "label" to row.label,
    "run_id" to row.runId,
    "chosen_is_base" to row.chosenIsBase,
    "selected_at" to row.selectedAt,
    "n_passed" to row.nPassed,
    "n_criteria" to row.nCriteria,
    "all_pass" to row.allPass,
    "raw" to row.raw,
    "error" to row.error,
    "frac" to row.frac,
    "graded" to row.graded,
)

fun writeScored(rows: List<Scored>, path: Path): Path {
    path.parent?.createDirectories()
    val gson = GsonBuilder().setPrettyPrinting().create()
    path.writeText(gson.toJson(rows.map { scoredToMap(it) }) + "\n")
    return path
}

fun loadScored(path: Path): List<Scored> {
    if (!path.isRegularFile()) return emptyList()
    val type = object : TypeToken<List<Map<String, Any?>>>() {}.type
    val raw: List<Map<String, Any?>> = GsonBuilder().create().fromJson(path.readText(), type) ?: return emptyList()
    return raw.map { m ->
        Scored(
            taskId = m["task_id"]?.toString().orEmpty(),
            mode = (m["mode"] ?: m["arm"])?.toString().orEmpty(),
            k = (m["k"] as? Number)?.toInt() ?: 0,
            label = m["label"]?.toString().orEmpty(),
            runId = m["run_id"]?.toString().orEmpty(),
            chosenIsBase = m["chosen_is_base"] == true,
            selectedAt = m["selected_at"]?.toString().orEmpty(),
            nPassed = (m["n_passed"] as? Number)?.toInt(),
            nCriteria = (m["n_criteria"] as? Number)?.toInt(),
            allPass = m["all_pass"] == true,
            raw = (m["raw"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap(),
            error = m["error"]?.toString().orEmpty(),
        )
    }
}

/** Keep a graded row when a re-judge of the same selection fails (upstream merge rule). */
fun mergeJudged(old: List<Scored>, new: List<Scored>): List<Scored> {
    val byKey = linkedMapOf<Triple<String, String, Int>, Scored>()
    for (r in old) byKey[Triple(r.taskId, r.mode, r.k)] = r
    for (r in new) {
        val key = Triple(r.taskId, r.mode, r.k)
        val prev = byKey[key]
        if (
            prev != null &&
            prev.runId == r.runId &&
            prev.selectedAt == r.selectedAt &&
            prev.graded &&
            !r.graded &&
            !r.error.startsWith("selection")
        ) {
            continue
        }
        byKey[key] = r
    }
    return byKey.values.sortedWith(compareBy({ it.taskId }, { it.mode }, { it.k }))
}

fun meanScorePct(rows: List<Scored>): Double? {
    val good = rows.filter { it.graded }
    if (good.isEmpty()) return null
    return ((good.mapNotNull { it.frac }.average()) * 10000).toInt() / 100.0
}
