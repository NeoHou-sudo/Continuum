package continuum.core

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText

data class DemoTaskGold(
    val expectedTotal: String,
    val basePasses: Boolean,
    val refinedPasses: Boolean,
)

data class DemoEvalTargets(
    val refinedMeanScorePct: Double,
    val baseMeanScorePct: Double,
    val minUpliftPct: Double,
    val allSelectionsGraded: Boolean,
    val noBasePicks: Boolean,
)

data class DemoEvalGold(
    val bench: String,
    val metric: String,
    val protocol: String,
    val tasks: Map<String, DemoTaskGold>,
    val targets: DemoEvalTargets,
)

fun loadDemoEvalGold(resource: String = "/eval/demo_gold.json"): DemoEvalGold {
    val stream = DemoEvalGold::class.java.getResourceAsStream(resource)
        ?: error("missing classpath resource $resource")
    val root = JsonParser.parseReader(InputStreamReader(stream, StandardCharsets.UTF_8)).asJsonObject
    val tasks = linkedMapOf<String, DemoTaskGold>()
    for ((id, el) in root.getAsJsonObject("tasks").entrySet()) {
        val o = el.asJsonObject
        tasks[id] = DemoTaskGold(
            expectedTotal = o.get("expected_total").asString,
            basePasses = o.get("base_passes").asBoolean,
            refinedPasses = o.get("refined_passes").asBoolean,
        )
    }
    val t = root.getAsJsonObject("targets")
    return DemoEvalGold(
        bench = root.get("bench").asString,
        metric = root.get("metric").asString,
        protocol = root.get("protocol").asString,
        tasks = tasks,
        targets = DemoEvalTargets(
            refinedMeanScorePct = t.get("refined_mean_score_pct").asDouble,
            baseMeanScorePct = t.get("base_mean_score_pct").asDouble,
            minUpliftPct = t.get("min_uplift_pct").asDouble,
            allSelectionsGraded = t.get("all_selections_graded").asBoolean,
            noBasePicks = t.get("no_base_picks").asBoolean,
        ),
    )
}

data class BaseJudgedRow(
    val task: String,
    val label: String,
    val runId: String,
    val score: Map<String, Any?>?,
)

fun collectBaseExecutions(runsRoot: Path): List<Triple<String, String, Path>> {
    val out = mutableListOf<Triple<String, String, Path>>()
    if (!runsRoot.isDirectory()) return out
    for (nsDir in runsRoot.listDirectoryEntries()) {
        if (!nsDir.isDirectory()) continue
        for (taskDir in nsDir.listDirectoryEntries()) {
            val summary = taskDir.resolve("summary.json")
            if (!summary.isRegularFile()) continue
            val root = JsonParser.parseString(summary.readText()).asJsonObject
            val taskId = root.get("task_id")?.asString ?: taskDir.fileName.toString()
            val base = root.getAsJsonArray("base") ?: continue
            for (el in base) {
                if (!el.isJsonObject) continue
                val o = el.asJsonObject
                val runDir = o.get("run_dir")?.asString ?: continue
                val label = o.get("label")?.asString ?: "base"
                out += Triple(taskId, label, Path.of(runDir))
            }
        }
    }
    return out
}

fun judgeBases(
    adapter: BenchmarkAdapter,
    runsRoot: Path,
): List<BaseJudgedRow> {
    return collectBaseExecutions(runsRoot).map { (taskId, label, runDir) ->
        val score = try {
            if (!runDir.isDirectory()) null
            else {
                val got = adapter.score(runDir, taskId)
                if (hasGrade((got["n_passed"] as? Number)?.toInt(), (got["n_criteria"] as? Number)?.toInt())) got
                else null
            }
        } catch (_: Exception) {
            null
        }
        BaseJudgedRow(taskId, label, runDir.fileName.toString(), score)
    }
}

fun writeBaseJudged(rows: List<BaseJudgedRow>, path: Path): Path {
    path.parent?.let { java.nio.file.Files.createDirectories(it) }
    val payload = rows.map {
        linkedMapOf(
            "task" to it.task,
            "label" to it.label,
            "run_id" to it.runId,
            "score" to it.score,
        )
    }
    path.writeText(GsonBuilder().setPrettyPrinting().create().toJson(payload) + "\n")
    return path
}

fun baseMeanScorePct(rows: List<BaseJudgedRow>): Double? {
    val graded = rows.mapNotNull { it.score }.filter {
        hasGrade((it["n_passed"] as? Number)?.toInt(), (it["n_criteria"] as? Number)?.toInt())
    }
    if (graded.isEmpty()) return null
    val fracs = graded.map {
        (it["n_passed"] as Number).toDouble() / (it["n_criteria"] as Number).toDouble()
    }
    return ((fracs.average()) * 10000).toInt() / 100.0
}

data class EvalVerdict(
    val ok: Boolean,
    val refinedMean: Double?,
    val baseMean: Double?,
    val uplift: Double?,
    val messages: List<String>,
)

fun verifyAgainstGold(
    gold: DemoEvalGold,
    refined: List<Scored>,
    bases: List<BaseJudgedRow>,
): EvalVerdict {
    val msgs = mutableListOf<String>()
    val refinedMean = meanScorePct(refined)
    val baseMean = baseMeanScorePct(bases)
    val uplift = if (refinedMean != null && baseMean != null) refinedMean - baseMean else null

    if (gold.targets.allSelectionsGraded && refined.any { !it.graded }) {
        msgs += "not all refined selections graded"
    }
    if (gold.targets.noBasePicks && refined.any { it.chosenIsBase }) {
        msgs += "refined report includes base picks"
    }
    if (refinedMean == null || refinedMean < gold.targets.refinedMeanScorePct) {
        msgs += "refined mean $refinedMean < target ${gold.targets.refinedMeanScorePct}"
    }
    if (baseMean == null || baseMean > gold.targets.baseMeanScorePct) {
        msgs += "base mean $baseMean > target ${gold.targets.baseMeanScorePct}"
    }
    if (uplift == null || uplift < gold.targets.minUpliftPct) {
        msgs += "uplift $uplift < target ${gold.targets.minUpliftPct}"
    }
    for ((taskId, g) in gold.tasks) {
        val taskRows = refined.filter { it.taskId == taskId && it.graded }
        if (taskRows.isEmpty()) {
            msgs += "no graded refined rows for $taskId"
            continue
        }
        val pass = taskRows.all { it.allPass }
        if (pass != g.refinedPasses) msgs += "$taskId refined_passes expected ${g.refinedPasses} got $pass"
        val expected = g.expectedTotal.trim()
        for (row in taskRows) {
            val got = row.raw["expected"]?.toString()?.trim()
            if (got != null && got != expected) msgs += "$taskId gold mismatch $got vs $expected"
        }
        val baseRows = bases.filter { it.task == taskId && it.score != null }
        if (baseRows.isEmpty()) {
            msgs += "no graded base rows for $taskId"
        } else {
            val anyPass = baseRows.any { ((it.score?.get("n_passed") as? Number)?.toInt() ?: 0) > 0 }
            if (anyPass != g.basePasses) msgs += "$taskId base_passes expected ${g.basePasses} got $anyPass"
        }
    }
    return EvalVerdict(msgs.isEmpty(), refinedMean, baseMean, uplift, msgs)
}
