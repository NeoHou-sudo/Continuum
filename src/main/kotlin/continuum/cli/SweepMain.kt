package continuum.cli

import com.google.gson.GsonBuilder
import continuum.DemoAdapter
import continuum.DemoProposer
import continuum.core.judgeBases
import continuum.core.judgeSelections
import continuum.core.loadDemoEvalGold
import continuum.core.runDomain
import continuum.core.verifyAgainstGold
import continuum.core.writeBaseJudged
import continuum.core.writeScored
import continuum.loadDotenv
import continuum.substrate.DeepSeekProposer
import continuum.substrate.deepSeekConfigured
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.system.exitProcess

/**
 * Force N rounds of self-evolution eval (refine → judge → gold).
 * Uses DeepSeek when DEEPSEEK_API_KEY is set; otherwise DemoProposer.
 * Failures do not stop the sweep (`--force`).
 */
fun main(args: Array<String>) {
    exitProcess(runSweep(args))
}

fun runSweep(args: Array<String>): Int {
    var rounds = 100
    var output = Path.of("build/sweep100")
    var k = 1
    var force = true
    var proposerKind = "auto" // auto | deepseek | demo
    var i = 0
    while (i < args.size) {
        when (val a = args[i]) {
            "--rounds" -> rounds = args[++i].toInt()
            "--output" -> output = Path.of(args[++i])
            "--k" -> k = args[++i].toInt()
            "--force" -> force = true
            "--no-force" -> force = false
            "--proposer" -> proposerKind = args[++i]
            "-h", "--help" -> {
                println(
                    "Usage: continuum-sweep [--rounds N] [--output DIR] [--k N] " +
                        "[--proposer auto|deepseek|demo] [--force]",
                )
                return 0
            }
            else -> error("unknown arg: $a")
        }
        i++
    }
    require(rounds >= 1) { "--rounds must be positive" }

    val env = linkedMapOf<String, String>()
    System.getenv().forEach { (k, v) -> env[k] = v }
    loadDotenv(Path.of(".env"), env)
    loadDotenv(output.resolveSibling(".env"), env)
    loadDotenv(Path.of("c:\\代码\\开源项目\\Continuum\\.env"), env)

    val useDeepSeek = when (proposerKind) {
        "deepseek" -> true
        "demo" -> false
        else -> deepSeekConfigured() || !env["DEEPSEEK_API_KEY"].isNullOrBlank()
    }
    if (proposerKind == "deepseek" && env["DEEPSEEK_API_KEY"].isNullOrBlank() && !deepSeekConfigured()) {
        System.err.println("DEEPSEEK_API_KEY required for --proposer deepseek")
        return 2
    }

    output.createDirectories()
    val progressPath = output.resolve("progress.json")
    val ledgerPath = output.resolve("rounds.jsonl")
    val gson = GsonBuilder().setPrettyPrinting().create()

    fun writeProgress(
        done: Int,
        ok: Int,
        failed: Int,
        lastUplift: Double?,
        status: String,
        message: String = "",
    ) {
        val avgUplift = if (ledgerPath.exists()) {
            ledgerPath.readText().lineSequence().filter { it.isNotBlank() }.mapNotNull {
                runCatching {
                    com.google.gson.JsonParser.parseString(it).asJsonObject.get("uplift_pct")?.asDouble
                }.getOrNull()
            }.toList().let { if (it.isEmpty()) null else it.average() }
        } else null
        progressPath.writeText(
            gson.toJson(
                linkedMapOf(
                    "status" to status,
                    "rounds_target" to rounds,
                    "done" to done,
                    "ok" to ok,
                    "failed" to failed,
                    "proposer" to if (useDeepSeek) "deepseek" else "demo",
                    "k" to k,
                    "last_uplift_pct" to lastUplift,
                    "avg_uplift_pct" to avgUplift,
                    "message" to message,
                    "updated_at" to Instant.now().toString(),
                    "output" to output.toAbsolutePath().toString(),
                ),
            ) + "\n",
        )
        println("SWEEP_PROGRESS done=$done/$rounds ok=$ok failed=$failed uplift=$lastUplift status=$status")
    }

    writeProgress(0, 0, 0, null, "running", "starting")
    var ok = 0
    var failed = 0
    val gold = loadDemoEvalGold()

    for (round in 1..rounds) {
        val roundDir = output.resolve("round-%03d".format(round))
        roundDir.createDirectories()
        var uplift: Double? = null
        var roundOk = false
        var err = ""
        try {
            val adapter = DemoAdapter(roundDir)
            val prop = if (useDeepSeek) {
                DeepSeekProposer(apiKey = env["DEEPSEEK_API_KEY"])
            } else {
                DemoProposer()
            }
            val result = runDomain(
                domain = "accounting",
                taskIds = adapter.tasks(),
                k = k,
                adapter = adapter,
                prop = prop,
                runsRoot = adapter.spec.runsRoot,
                libraryRoot = roundDir.resolve("library"),
                selectorProp = prop,
            )
            val selections = collectSelections(adapter.spec.runsRoot)
            val refined = judgeSelections(adapter, selections)
            writeScored(refined, adapter.spec.runsRoot.resolve("judged.json"))
            val bases = judgeBases(adapter, adapter.spec.runsRoot)
            writeBaseJudged(bases, adapter.spec.runsRoot.resolve("base_judged.json"))
            val verdict = verifyAgainstGold(gold, refined, bases)
            uplift = verdict.uplift
            roundOk = verdict.ok && (result["failed"] as? Int ?: 1) == 0
            if (!roundOk) {
                err = verdict.messages.joinToString("; ").ifBlank {
                    "domain failed=${result["failed"]}"
                }
            }
            val line = gson.toJson(
                linkedMapOf(
                    "round" to round,
                    "ok" to roundOk,
                    "refined_mean_score_pct" to verdict.refinedMean,
                    "base_mean_score_pct" to verdict.baseMean,
                    "uplift_pct" to verdict.uplift,
                    "error" to err,
                    "proposer" to if (useDeepSeek) "deepseek" else "demo",
                ),
            )
            java.nio.file.Files.writeString(
                ledgerPath,
                line + "\n",
                java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND,
            )
        } catch (ex: Exception) {
            err = "${ex.javaClass.simpleName}: ${ex.message}"
            roundOk = false
            java.nio.file.Files.writeString(
                ledgerPath,
                gson.toJson(
                    linkedMapOf(
                        "round" to round,
                        "ok" to false,
                        "error" to err,
                        "proposer" to if (useDeepSeek) "deepseek" else "demo",
                    ),
                ) + "\n",
                java.nio.file.StandardOpenOption.CREATE,
                java.nio.file.StandardOpenOption.APPEND,
            )
            if (!force) {
                writeProgress(round, ok, failed + 1, uplift, "aborted", err)
                return 1
            }
        }
        if (roundOk) ok++ else failed++
        writeProgress(round, ok, failed, uplift, "running", err)
    }

    writeProgress(rounds, ok, failed, null, "completed", "finished $ok ok / $failed failed")
    println("SWEEP_DONE ok=$ok failed=$failed rounds=$rounds proposer=${if (useDeepSeek) "deepseek" else "demo"}")
    return if (failed == 0) 0 else 1
}
