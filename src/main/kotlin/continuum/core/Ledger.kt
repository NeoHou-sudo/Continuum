package continuum.core

fun expectedRollouts(k: Int): Int = 4 * k

fun expectedSessions(k: Int): Int = 3 * k

class BudgetError(message: String) : AssertionError(message)

data class Entry(
    val kind: String,
    val label: String,
    val usd: Double = 0.0,
    val cached: Boolean = false,
    val attempts: Int = 1,
)

data class Ledger(
    val mode: String,
    val taskId: String,
    val k: Int,
    val entries: MutableList<Entry> = mutableListOf(),
) {
    fun rollout(label: String, usd: Double = 0.0, cached: Boolean = false) {
        entries.add(Entry("rollout", label, usd, cached))
    }

    fun session(label: String, usd: Double = 0.0, cached: Boolean = false, attempts: Int = 1) {
        entries.add(Entry("session", label, usd, cached, attempts))
    }

    val r: Int get() = entries.count { it.kind == "rollout" }

    val p: Int get() = entries.count { it.kind == "session" }

    val usd: Double get() = entries.sumOf { it.usd }.let { kotlin.math.round(it * 1_000_000) / 1_000_000 }

    val rolloutUsd: Double
        get() = entries.filter { it.kind == "rollout" }.sumOf { it.usd }
            .let { kotlin.math.round(it * 1_000_000) / 1_000_000 }

    val sessionUsd: Double
        get() = entries.filter { it.kind == "session" }.sumOf { it.usd }
            .let { kotlin.math.round(it * 1_000_000) / 1_000_000 }

    fun labels(kind: String): List<String> = entries.filter { it.kind == kind }.map { it.label }

    fun assertIdentity() {
        val wantR = expectedRollouts(k)
        val wantP = expectedSessions(k)
        val rollouts = labels("rollout")
        val sessions = labels("session")
        val dupes = (
            rollouts.filter { lbl -> rollouts.count { it == lbl } > 1 } +
                sessions.filter { lbl -> sessions.count { it == lbl } > 1 }
            ).distinct().sorted()
        if (dupes.isEmpty() && r == wantR && p == wantP) return
        val detail = buildList {
            add("${mode}-${k} $taskId: R=$r (want $wantR), P=$p (want $wantP)")
            add("  rollouts: ${rollouts.joinToString(", ").ifEmpty { "(none)" }}")
            add("  sessions: ${sessions.joinToString(", ").ifEmpty { "(none)" }}")
            if (dupes.isNotEmpty()) {
                add("  DUPLICATE labels: $dupes")
            }
        }
        throw BudgetError(detail.joinToString("\n"))
    }

    fun toMap(): Map<String, Any?> = mapOf(
        "mode" to mode,
        "task_id" to taskId,
        "k" to k,
        "R" to r,
        "expected_R" to expectedRollouts(k),
        "P" to p,
        "session_attempts" to entries.filter { it.kind == "session" }.sumOf { it.attempts },
        "expected_P" to expectedSessions(k),
        "usd" to usd,
        "rollout_usd" to rolloutUsd,
        "session_usd" to sessionUsd,
        "rollouts" to labels("rollout"),
        "sessions" to labels("session"),
    )
}
