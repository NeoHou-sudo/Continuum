package continuum.core

val MODE_NAMES = mapOf("agg" to "parallel", "seq" to "sequential")

data class Summary(
    val mode: String,
    val k: Int,
    var n: Int = 0,
    var nUngraded: Int = 0,
    var score: Double? = null,
    var allPass: Double? = null,
    var keptBase: Int = 0,
    var choseFinal: Int = 0,
    var choseCandidate: Int = 0,
    var fellBack: Int = 0,
    var usd: Double = 0.0,
    var metrics: List<String> = emptyList(),
) {
    val name: String
        get() = "${MODE_NAMES[mode] ?: mode} k=$k"

    fun line(bench: String = ""): String {
        if (n == 0) return "  $name: no graded task"
        val figures = if (bench == "lab") {
            "partial ${"%.2f".format(score)}% | pass ${"%.1f".format(allPass)}%"
        } else {
            "score ${"%.2f".format(score)}%"
        }
        val pick = " | picked output: final $choseFinal / candidate $choseCandidate / base $keptBase"
        val fb = if (fellBack > 0) " | fell back $fellBack" else ""
        val ug = if (nUngraded > 0) " | ungraded $nUngraded" else ""
        return "  $name: n=${n.toString().padStart(3)} | $figures$pick$fb$ug"
    }
}

fun pickKind(row: Scored): String {
    val lbl = row.label
    if (lbl.startsWith("base")) return "base"
    return when (row.mode) {
        "agg" -> if (lbl.startsWith("agg")) "final" else "candidate"
        "seq" -> if (lbl in (1..row.k).map { "c$it" }) "final" else "candidate"
        else -> "candidate"
    }
}

fun summarise(
    rows: List<Scored>,
    fellBack: Map<Pair<String, Int>, Int> = emptyMap(),
    usd: Map<Pair<String, Int>, Double> = emptyMap(),
): List<Summary> {
    val keys = rows.map { it.mode to it.k }.toSet().sortedWith(compareBy({ it.second }, { it.first }))
    return keys.map { (mode, k) ->
        val group = rows.filter { it.mode == mode && it.k == k }
        val good = group.filter { it.graded }
        val units = good.mapNotNull { it.raw["metric"]?.toString()?.takeIf { m -> m.isNotBlank() } }
            .toSet().sorted()
        val s = Summary(
            mode = mode,
            k = k,
            n = good.size,
            nUngraded = group.size - good.size,
            keptBase = good.count { it.chosenIsBase },
            choseFinal = good.count { pickKind(it) == "final" },
            choseCandidate = good.count { pickKind(it) == "candidate" },
            fellBack = fellBack[mode to k] ?: 0,
            usd = ((usd[mode to k] ?: 0.0) * 100).toInt() / 100.0,
            metrics = units,
        )
        if (good.isNotEmpty()) {
            s.score = ((good.mapNotNull { it.frac }.average()) * 10000).toInt() / 100.0
            s.allPass = ((good.count { it.allPass }.toDouble() / good.size) * 10000).toInt() / 100.0
        }
        s
    }
}

fun render(summaries: List<Summary>, title: String = "", bench: String = ""): String {
    val lines = mutableListOf<String>()
    if (title.isNotBlank()) {
        lines += title
        lines += "=".repeat(maxOf(40, title.length))
    }
    for (s in summaries.sortedWith(compareBy({ it.k }, { it.mode }))) {
        lines += s.line(bench)
    }
    val at1 = summaries.filter { it.k == 1 && it.score != null }.associateBy { it.mode }
    if (at1.size == 2) {
        val gap = kotlin.math.abs(at1.getValue("agg").score!! - at1.getValue("seq").score!!)
        lines += ""
        lines += "  NOTE  at k=1 the parallel and sequential modes are the same procedure " +
            "(one INVARIANT draw, one DOMAIN draw, one composition)."
        lines += "        The ${"%.2f".format(gap)} pt between them is therefore a NOISE FLOOR, not a " +
            "result -- an effect at k>=2 has to clear it."
    }
    for (s in summaries) {
        if (s.n > 0 && s.choseFinal <= 0.25 * s.n) {
            lines += ""
            lines += "  WARNING  ${s.name}: the mode's own final was chosen on only " +
                "${s.choseFinal}/${s.n} tasks. These records include outputs outside " +
                "the published pool of ${s.k} composed finals."
        }
    }
    for (s in summaries.filter { it.n > 0 && it.keptBase >= 0.8 * it.n }) {
        lines += ""
        lines += "  WARNING  ${s.name}: selection chose a reference output on " +
            "${s.keptBase}/${s.n} tasks, outside the published pool of composed outputs."
    }
    for (s in summaries.filter { it.fellBack > 0 }) {
        lines += ""
        lines += "  WARNING  ${s.name}: ${s.fellBack} stage(s) fell back to the " +
            "inherited harness. Inspect the stage errors when interpreting these results."
    }
    for (s in summaries.filter { it.metrics.size > 1 }) {
        lines += ""
        lines += "  WARNING  ${s.name}: graded rows carry MIXED scoring units " +
            "(${s.metrics.joinToString(", ")}). The score averages weighted points with " +
            "unweighted criteria counts (about 20 pt apart on JobBench); re-judge " +
            "the fallback rows before comparing this line with any published " +
            "number."
    }
    return lines.joinToString("\n")
}
