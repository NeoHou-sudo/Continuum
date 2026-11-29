package continuum.cli

import com.google.gson.JsonParser
import continuum.DemoAdapter
import continuum.core.baseMeanScorePct
import continuum.core.judgeBases
import continuum.core.judgeSelections
import continuum.core.loadDemoEvalGold
import continuum.core.loadScored
import continuum.core.meanScorePct
import continuum.core.mergeJudged
import continuum.core.render
import continuum.core.summarise
import continuum.core.verifyAgainstGold
import continuum.core.writeBaseJudged
import continuum.core.writeScored
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    exitProcess(runReport(args))
}

fun runReport(args: Array<String>): Int {
    var runsRoot = Path.of("runs/demo/runs")
    var title = "Continuum report"
    var bases = false
    var verifyGold = false
    var i = 0
    while (i < args.size) {
        when (val a = args[i]) {
            "--runs" -> runsRoot = Path.of(args[++i])
            "--title" -> title = args[++i]
            "--bases" -> bases = true
            "--verify-gold" -> verifyGold = true
            "-h", "--help" -> {
                println(
                    "Usage: continuum-report [--runs DIR] [--title TEXT] [--bases] [--verify-gold]",
                )
                return 0
            }
            else -> error("unknown arg: $a")
        }
        i++
    }
    if (!runsRoot.isDirectory()) {
        System.err.println("runs root not found: $runsRoot")
        return 2
    }
    val adapter = DemoAdapter(runsRoot.parent)
    val selections = collectSelections(runsRoot)
    if (selections.isEmpty()) {
        System.err.println("no selections found under $runsRoot")
        return 1
    }
    val scored = judgeSelections(adapter, selections)
    for (nsDir in runsRoot.listDirectoryEntries().filter { it.isDirectory() }) {
        val nsSels = collectNamespaceSelections(nsDir)
        if (nsSels.isEmpty()) continue
        val keys = nsSels.map { Triple(it["task_id"], it["mode"], it["k"]) }.toSet()
        val nsRows = scored.filter { Triple(it.taskId, it.mode, it.k) in keys }
        if (nsRows.isEmpty()) continue
        val out = nsDir.resolve("judged.json")
        val merged = mergeJudged(loadScored(out), nsRows)
        writeScored(merged, out)
        println("wrote $out (${merged.size} row(s), ${merged.count { it.graded }} graded)")
    }

    var baseRows = emptyList<continuum.core.BaseJudgedRow>()
    if (bases) {
        baseRows = judgeBases(adapter, runsRoot)
        if (baseRows.isEmpty()) {
            System.err.println("no reference executions recorded under $runsRoot")
            return 2
        }
        // Write one base_judged.json beside the runs root for the whole sweep
        val out = runsRoot.resolve("base_judged.json")
        writeBaseJudged(baseRows, out)
        val graded = baseRows.count { it.score != null }
        println("wrote $out: ${baseRows.size} row(s), $graded graded")
        // Also mirror under each namespace that contributed tasks
        for (nsDir in runsRoot.listDirectoryEntries().filter { it.isDirectory() }) {
            val taskIds = nsDir.listDirectoryEntries()
                .filter { it.resolve("summary.json").isRegularFile() }
                .map { it.fileName.toString() }
                .toSet()
            val subset = baseRows.filter { it.task in taskIds }
            if (subset.isNotEmpty()) writeBaseJudged(subset, nsDir.resolve("base_judged.json"))
        }
    }

    val text = render(summarise(scored), title = title)
    println(text)

    val refinedMean = meanScorePct(scored)
    if (bases) {
        val baseMean = baseMeanScorePct(baseRows)
        val uplift = if (refinedMean != null && baseMean != null) refinedMean - baseMean else null
        println("")
        println("  BASELINE  mean score ${baseMean?.let { "%.2f".format(it) } ?: "n/a"}%")
        println("  REFINED   mean score ${refinedMean?.let { "%.2f".format(it) } ?: "n/a"}%")
        println("  UPLIFT    ${uplift?.let { "%+.2f".format(it) } ?: "n/a"} pt (self-evolution delta)")
    }

    if (verifyGold) {
        if (!bases) baseRows = judgeBases(adapter, runsRoot)
        val gold = loadDemoEvalGold()
        val verdict = verifyAgainstGold(gold, scored, baseRows)
        val scorecard = runsRoot.resolve("eval_scorecard.json")
        scorecard.writeText(
            com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(
                linkedMapOf(
                    "ok" to verdict.ok,
                    "protocol" to gold.protocol,
                    "metric" to gold.metric,
                    "refined_mean_score_pct" to verdict.refinedMean,
                    "base_mean_score_pct" to verdict.baseMean,
                    "uplift_pct" to verdict.uplift,
                    "targets" to gold.targets,
                    "messages" to verdict.messages,
                ),
            ) + "\n",
        )
        println("")
        println("  GOLD VERIFY  ${if (verdict.ok) "PASS" else "FAIL"}  ($scorecard)")
        verdict.messages.forEach { println("    - $it") }
        return if (verdict.ok) 0 else 2
    }

    return if (scored.isNotEmpty() && scored.all { it.graded }) 0 else 2
}

internal fun collectSelections(runsRoot: Path): List<Map<String, Any?>> {
    if (!runsRoot.exists()) return emptyList()
    return runsRoot.listDirectoryEntries()
        .filter { it.isDirectory() }
        .flatMap { collectNamespaceSelections(it) }
}

internal fun collectNamespaceSelections(nsDir: Path): List<Map<String, Any?>> {
    val out = mutableListOf<Map<String, Any?>>()
    if (!nsDir.isDirectory()) return out
    for (taskDir in nsDir.listDirectoryEntries()) {
        val summary = taskDir.resolve("summary.json")
        if (!summary.isRegularFile()) continue
        val root = JsonParser.parseString(summary.readText()).asJsonObject
        val sels = root.getAsJsonObject("selections") ?: continue
        for ((mode, el) in sels.entrySet()) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            out += linkedMapOf(
                "task_id" to (obj.get("task_id")?.asString ?: taskDir.fileName.toString()),
                "mode" to mode,
                "k" to (obj.get("k")?.asInt ?: 0),
                "ok" to (obj.get("ok")?.asBoolean ?: false),
                "chosen_label" to (obj.get("chosen_label")?.asString ?: ""),
                "chosen_run_id" to (obj.get("chosen_run_id")?.asString ?: ""),
                "chosen_run_dir" to (obj.get("chosen_run_dir")?.asString ?: ""),
                "chosen_is_base" to (obj.get("chosen_is_base")?.asBoolean ?: false),
                "selected_at" to (obj.get("selected_at")?.asString ?: ""),
                "usd" to (obj.get("usd")?.asDouble ?: 0.0),
            )
        }
    }
    return out
}
