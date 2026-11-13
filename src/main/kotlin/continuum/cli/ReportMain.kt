package continuum.cli

import com.google.gson.JsonParser
import continuum.core.judgeSelections
import continuum.core.render
import continuum.core.summarise
import continuum.DemoAdapter
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    exitProcess(runReport(args))
}

fun runReport(args: Array<String>): Int {
    var runsRoot = Path.of("runs/demo/runs")
    var title = "Continuum report"
    var i = 0
    while (i < args.size) {
        when (val a = args[i]) {
            "--runs" -> runsRoot = Path.of(args[++i])
            "--title" -> title = args[++i]
            "-h", "--help" -> {
                println("Usage: continuum-report [--runs DIR] [--title TEXT]")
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
    val text = render(summarise(scored), title = title)
    println(text)
    return 0
}

internal fun collectSelections(runsRoot: Path): List<Map<String, Any?>> {
    val out = mutableListOf<Map<String, Any?>>()
    if (!runsRoot.exists()) return out
    for (nsDir in runsRoot.listDirectoryEntries()) {
        if (!nsDir.isDirectory()) continue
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
    }
    return out
}
