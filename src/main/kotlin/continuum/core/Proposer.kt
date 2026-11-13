package continuum.core

import java.nio.file.Path

class ProposerError(
    message: String,
    val attempts: Int = 0,
    val costUsd: Double = 0.0,
) : RuntimeException(message)

data class Reply(
    val label: String,
    val text: String,
    val ok: Boolean,
    val costUsd: Double = 0.0,
    val wallS: Double = 0.0,
    val attempts: Int = 0,
    val cached: Boolean = false,
    val channel: String = "",
    val error: String = "",
    val audit: Path? = null,
    val workspace: Path? = null,
) {
    val succeeded: Boolean get() = ok
}

interface Proposer {
    fun call(
        mission: String,
        contextDir: Path?,
        label: String,
        harvest: String? = null,
        maxAttempts: Int? = null,
    ): Reply
}

