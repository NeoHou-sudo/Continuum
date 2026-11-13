package continuum

import java.nio.file.Path
import java.util.Locale
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

private val SECRET_MARKERS = listOf(
    "API_KEY", "TOKEN", "SECRET", "PASSWORD", "CREDENTIAL", "PRIVATE_KEY",
    "AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY", "AWS_SESSION_TOKEN",
)

/** Drop credential-looking environment keys for child processes (demo / local runners). */
fun scrubEnv(
    base: Map<String, String> = System.getenv(),
    keep: Set<String> = emptySet(),
): Map<String, String> {
    return base.filterKeys { key ->
        if (key in keep) return@filterKeys true
        val upper = key.uppercase(Locale.ROOT)
        SECRET_MARKERS.none { marker -> marker in upper || upper == marker }
    }
}

/**
 * Load KEY=VALUE lines into a mutable map with setdefault semantics (existing wins).
 * Accepts blank lines, `#` comments, optional `export ` prefix, and quoted values.
 */
fun loadDotenv(path: Path, into: MutableMap<String, String> = mutableMapOf()): MutableMap<String, String> {
    if (!path.isRegularFile()) return into
    val text = try {
        path.readText()
    } catch (_: Exception) {
        return into
    }
    for (raw in text.lineSequence()) {
        var line = raw.trim()
        if (line.isEmpty() || line.startsWith("#") || "=" !in line) continue
        if (line.startsWith("export ")) line = line.removePrefix("export ").trimStart()
        val key = line.substringBefore("=").trim()
        if (key.isEmpty() || !key.all { it.isLetterOrDigit() || it == '_' }) continue
        var value = line.substringAfter("=").trim()
        if (value.length >= 2 && value.first() == value.last() && value.first() in setOf('\'', '"')) {
            value = value.substring(1, value.length - 1)
        } else if (" #" in value) {
            value = value.substringBefore(" #").trimEnd()
        }
        into.putIfAbsent(key, value)
    }
    return into
}

fun env(name: String, default: String? = null, source: Map<String, String> = System.getenv()): String? =
    source[name]?.takeIf { it.isNotBlank() } ?: default
