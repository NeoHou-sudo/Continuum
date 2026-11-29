package continuum

import continuum.core.BenchPrompts
import continuum.core.BenchSpec
import continuum.core.BenchmarkAdapter
import continuum.core.ChannelSpec
import continuum.core.Proposer
import continuum.core.ProposerError
import continuum.core.Reply
import continuum.core.Tree
import continuum.core.readTree
import continuum.core.writeTree
import continuum.substrate.OpencodeSubstrate
import java.io.BufferedReader
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.writeText

const val BASE_SCRIPT = """import csv
import sys
from decimal import Decimal

with open(sys.argv[1]) as source:
    amounts = [Decimal(row['amount']) for row in csv.DictReader(source)]
total = sum((amount for amount in amounts if amount > 0), Decimal(0))
print(f'Total: {total:.2f}')
"""

open class DemoAdapter(private val root: Path) : BenchmarkAdapter {
    override val substrate = OpencodeSubstrate()
    override val spec = BenchSpec(
        name = "demo",
        runsRoot = root.resolve("runs"),
        installMode = "workspace_config",
        prompts = BenchPrompts(work = "reconcile signed amounts in a transaction ledger"),
        channels = mapOf(
            "proposer" to ChannelSpec("opencode", "local/deterministic"),
            "selector" to ChannelSpec("opencode", "local/deterministic"),
        ),
        leakGlobs = listOf("reference_answer.txt"),
    )
    private val executionCounter = AtomicInteger(0)
    val executionCount: Int
        get() = executionCounter.get()

    init {
        val surface = substrate.surface()
        val base = surface.alwaysOn.associateWith { "" }.toMutableMap()
        base["systemprompt.md"] = "Reconcile the ledger using python scripts/summarize.py.\n"
        base["scripts/summarize.py"] = BASE_SCRIPT
        writeTree(surface, base, baseHarness(), stubs = false)
        mapOf(
            "ledger-1" to "100.25\n-20.10\n5.00\n",
            "ledger-2" to "35.50\n-10.25\n-5.00\n",
        ).forEach { (taskId, amounts) ->
            val source = taskFiles(taskId)
            source.createDirectories()
            source.resolve("ledger.csv").writeText("amount\n$amounts")
        }
    }

    override fun tasks(split: String): List<String> = listOf("ledger-1", "ledger-2")

    override fun domainOf(taskId: String): String = "accounting"

    override fun taskPrompt(taskId: String): String =
        "Sum every signed amount in ledger.csv. Return Total: with two decimal places."

    override fun taskFiles(taskId: String): Path = root.resolve("sources").resolve(taskId)

    override fun baseHarness(): Path = root.resolve("base")

    override fun validateTree(harness: Tree) {
        if ("scripts/summarize.py" !in harness) {
            throw IllegalArgumentException("The local executor requires scripts/summarize.py")
        }
    }

    var executeHook: ((String, Path?, String, Int?) -> Path)? = null

    override fun execute(taskId: String, harnessDir: Path?, runId: String, timeout: Int?): Path {
        executeHook?.let { return it(taskId, harnessDir, runId, timeout) }
        return executeLocal(taskId, harnessDir, runId, timeout)
    }

    protected fun executeLocal(taskId: String, harnessDir: Path?, runId: String, timeout: Int?): Path {
        executionCounter.incrementAndGet()
        val runDir = root.resolve("executions").resolve(runId)
        runDir.createDirectories()
        val script = (harnessDir ?: baseHarness()).resolve("scripts/summarize.py")
        val csv = taskFiles(taskId).resolve("ledger.csv")
        val python = resolvePython()
        val builder = ProcessBuilder(python, script.toString(), csv.toString())
            .directory(runDir.toFile())
            .redirectErrorStream(true)
        builder.environment().apply {
            clear()
            putAll(scrubEnv())
        }
        val proc = builder.start()
        val out = proc.inputStream.bufferedReader().use(BufferedReader::readText)
        if (!proc.waitFor().let { it == 0 }) {
            throw IllegalStateException("summarize.py failed: $out")
        }
        runDir.resolve("answer.txt").writeText(out)
        runDir.resolve("trajectory.md").writeText(
            "[ACTION] Run scripts/summarize.py on ledger.csv\n[OBSERVATION]\n$out",
        )
        return runDir
    }

    override fun delivered(runDir: Path): Boolean = runDir.resolve("answer.txt").isRegularFile()

    override fun trajectory(runDir: Path, obsTrunc: Int): String = runDir.resolve("trajectory.md").readText()

    override fun deliverableText(runDir: Path): String = runDir.resolve("answer.txt").readText()

    override fun deliverableFiles(runDir: Path): Map<String, String> =
        mapOf("answer.txt" to deliverableText(runDir))

    var scoreFn: ((Path, String) -> Map<String, Any?>)? = null

    /**
     * Portable demo judge: one criterion — deliverable matches the signed-sum gold.
     * Base script (positive-only filter) fails; a correctly adapted script passes.
     */
    override fun score(runDir: Path, taskId: String): Map<String, Any?> {
        scoreFn?.let { return it(runDir, taskId) }
        if (!delivered(runDir)) {
            return mapOf(
                "n_passed" to 0,
                "n_criteria" to 1,
                "all_pass" to false,
                "metric" to "demo_signed_total",
            )
        }
        val got = deliverableText(runDir).replace("\r\n", "\n").trim()
        val want = expectedTotalLine(taskId).trim()
        val pass = got == want
        return mapOf(
            "n_passed" to if (pass) 1 else 0,
            "n_criteria" to 1,
            "all_pass" to pass,
            "metric" to "demo_signed_total",
            "expected" to want,
            "got" to got,
        )
    }

    fun expectedTotalLine(taskId: String): String =
        "Total: %.2f".format(signedLedgerSum(taskFiles(taskId).resolve("ledger.csv")).toDouble())

    private fun resolvePython(): String {
        for (candidate in listOf("py", "python3", "python")) {
            try {
                val p = ProcessBuilder(candidate, "--version").start()
                if (p.waitFor() == 0) return candidate
            } catch (_: Exception) {
            }
        }
        return "python"
    }
}

open class DemoProposer : Proposer {
    val calls = mutableListOf<Reply>()

    override fun call(
        mission: String,
        contextDir: Path?,
        label: String,
        harvest: String?,
        maxAttempts: Int?,
    ): Reply {
        val context = contextDir ?: throw ProposerError("missing context")
        var workspace: Path? = null
        val text = when {
            label.startsWith("select.") -> {
                val expected = sumLedger(context.resolve("source/ledger.csv"))
                val candidates = Files.list(context.resolve("candidates")).use { stream ->
                    stream.filter { it.fileName.toString().endsWith(".md") }
                        .sorted(compareBy { it.fileName.toString() })
                        .toList()
                }
                val want = "Total: %.2f".format(expected.toDouble())
                val chosen = candidates.first { path -> want in path.readText() }
                    .fileName.toString().removeSuffix(".md")
                "<why>The signed total matches the source ledger.</why>\n```choice\n$chosen\n```"
            }
            label.startsWith("experience.") -> {
                val changed = context.resolve("harness/scripts/summarize.py").readText() !=
                    context.resolve("base_harness/scripts/summarize.py").readText()
                if (!changed) {
                    "NO_ENTRY"
                } else {
                    "<edits>\ncomponent: scripts/summarize.py\n</edits>\n\n" +
                        "<experience>\ncue: When a ledger includes credits and debits\n" +
                        "lesson: Include both signs when summing in scripts/summarize.py.\n" +
                        "evidence: Removing the positive-only filter changed the probe total.\n" +
                        "confidence: high\n</experience>"
                }
            }
            else -> {
                workspace = context.resolve("harness")
                val script = workspace.resolve("scripts/summarize.py")
                script.writeText(script.readText().replace(" if amount > 0", ""))
                "<notes>Keep signed amounts: the base total omitted credits in the source ledger.</notes>"
            }
        }
        val reply = Reply(label = label, text = text, ok = true, attempts = 1, workspace = workspace)
        calls += reply
        return reply
    }

    private fun sumLedger(csv: Path): BigDecimal = signedLedgerSum(csv)
}

fun signedLedgerSum(csv: Path): BigDecimal =
    csv.readText().lineSequence().drop(1).filter { it.isNotBlank() }
        .fold(BigDecimal.ZERO) { acc, line -> acc + BigDecimal(line.trim()) }
