package continuum.cli

import com.google.gson.GsonBuilder
import continuum.DemoAdapter
import continuum.DemoProposer
import continuum.core.modeToken
import continuum.core.runDomain
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    exitProcess(runDemo(args))
}

fun runDemo(args: Array<String>): Int {
    var output = Path.of("runs/demo")
    var k = 2
    var mode = "both"
    var i = 0
    while (i < args.size) {
        when (val a = args[i]) {
            "--output" -> output = Path.of(args[++i])
            "--k" -> k = args[++i].toInt()
            "--mode" -> mode = args[++i]
            "-h", "--help" -> {
                println("Usage: continuum-demo [--output DIR] [--k N] [--mode parallel|sequential|both]")
                return 0
            }
            else -> error("unknown arg: $a")
        }
        i++
    }
    require(k >= 1) { "--k must be positive" }
    val root = output.toAbsolutePath().normalize()
    root.createDirectories()
    val adapter = DemoAdapter(root)
    val proposer = DemoProposer()
    val modes = if (mode == "both") listOf("agg", "seq") else listOf(modeToken(mode))
    val result = runDomain(
        domain = "accounting",
        taskIds = adapter.tasks(),
        k = k,
        adapter = adapter,
        prop = proposer,
        runsRoot = adapter.spec.runsRoot,
        libraryRoot = root.resolve("library").resolve("k$k"),
        modes = modes,
        selectorProp = proposer,
    ).toMutableMap()
    result["execution_count"] = adapter.executionCount
    result["editor_calls"] = proposer.calls.size
    val report = root.resolve("demo.json")
    report.writeText(GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n")
    println(
        "Local demo: ${result["done"]} tasks completed; ${result["failed"]} failed. $report",
    )
    return if ((result["failed"] as Int) > 0) 1 else 0
}
