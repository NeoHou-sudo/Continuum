package continuum.core

import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.Executors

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
