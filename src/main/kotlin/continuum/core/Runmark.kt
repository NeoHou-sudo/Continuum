@file:OptIn(kotlin.io.path.ExperimentalPathApi::class)

package continuum.core

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readBytes
import kotlin.io.path.relativeTo
import kotlin.io.path.walk

const val MARK = ".adapt_complete"
const val MARK_VERSION = 1

private fun ignored(p: Path): Boolean =
    "__pycache__" in p.toString() || p.name == ".DS_Store" || p.toString().endsWith(".pyc")

fun fingerprint(harnessDir: Path?): String {
    if (harnessDir == null) return "base"
    if (!harnessDir.isDirectory()) return "absent"
    val digest = MessageDigest.getInstance("SHA-1")
    harnessDir.walk()
        .filter { it.isRegularFile() && it.name != MARK && !ignored(it) }
        .sortedBy { it.relativeTo(harnessDir).toString().replace('\\', '/') }
        .forEach { p ->
            val rel = p.relativeTo(harnessDir).toString().replace('\\', '/')
            digest.update(rel.toByteArray())
            digest.update(0)
            try {
                digest.update(p.readBytes())
            } catch (_: Exception) {
                digest.update("<unreadable>".toByteArray())
            }
            digest.update(0)
        }
    return digest.digest().joinToString("") { "%02x".format(it) }.take(16)
}

fun inputsFingerprint(taskPrompt: String, filesDir: Path?): String {
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update("prompt\u0000".toByteArray())
    digest.update(taskPrompt.toByteArray())
    digest.update(0)
    val root = filesDir
    if (root != null && root.isDirectory()) {
        root.walk()
            .filter { it.isRegularFile() && !ignored(it) }
            .sortedBy { it.relativeTo(root).toString().replace('\\', '/') }
            .forEach { p ->
                val rel = p.relativeTo(root).toString().replace('\\', '/')
                digest.update(rel.toByteArray())
                digest.update(0)
                try {
                    digest.update(p.readBytes())
                } catch (_: Exception) {
                    digest.update("<unreadable>".toByteArray())
                }
                digest.update(0)
            }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }.take(16)
}

fun callFingerprint(label: String, mission: String, system: String, contextDir: Path?): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (value in listOf(label, mission, system)) {
        digest.update(value.toByteArray(Charsets.UTF_8))
        digest.update(0)
    }
    if (contextDir != null) {
        val root = contextDir.toAbsolutePath().normalize()
        digest.update(root.toString().toByteArray(Charsets.UTF_8))
        digest.update(0)
        if (root.isDirectory()) {
            root.walk()
                .filter { it.isRegularFile() && "__pycache__" !in it.toString() }
                .sortedBy { it.relativeTo(root).toString().replace('\\', '/') }
                .forEach { p ->
                    val rel = p.relativeTo(root).toString().replace('\\', '/')
                    digest.update(rel.toByteArray(Charsets.UTF_8))
                    digest.update(0)
                    try {
                        p.readBytes().forEach { chunk -> digest.update(chunk) }
                    } catch (exc: Exception) {
                        digest.update("<unreadable:${exc.javaClass.simpleName}:$exc>".toByteArray())
                    }
                    digest.update(0)
                }
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }.take(16)
}

fun markComplete(
    where: Path,
    runId: String,
    harnessDir: Path? = null,
    inputs: String? = null,
    extra: Map<String, Any?>? = null,
): Path {
    Files.createDirectories(where)
    val payload = linkedMapOf<String, Any?>(
        "version" to MARK_VERSION,
        "run_id" to runId,
        "at" to (System.currentTimeMillis() / 1000.0),
        "harness" to fingerprint(harnessDir),
    )
    extra?.let { payload.putAll(it) }
    if (inputs != null) {
        payload["inputs"] = inputs
    }
    val body = prettyMarkJson(payload)
    val tmp = where.resolve("$MARK.${ProcessHandle.current().pid()}.tmp")
    val final = where.resolve(MARK)
    Files.writeString(tmp, body)
    try {
        Files.move(tmp, final, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    } catch (_: Exception) {
        Files.move(tmp, final, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }
    return final
}

fun readMark(where: Path): Map<String, Any?>? = try {
    val text = where.resolve(MARK).readTextForRunmark()
    parseMarkJson(text)
} catch (_: Exception) {
    null
}

fun isComplete(
    where: Path,
    harnessDir: Path? = null,
    matchHarness: Boolean = true,
    inputs: String? = null,
): Boolean {
    val m = readMark(where) ?: return false
    if ((m["version"] as? Number)?.toInt() != MARK_VERSION) return false
    if (inputs != null && !inputsMatch(m, inputs)) return false
    if (!matchHarness) return true
    return m["harness"] == fingerprint(harnessDir)
}

fun whyNot(where: Path, harnessDir: Path? = null, inputs: String? = null): String {
    val m = readMark(where)
    if (m == null) return "no $MARK -- never finished, or finished before completion was recorded"
    if ((m["version"] as? Number)?.toInt() != MARK_VERSION) {
        return "marker version ${m["version"]} != $MARK_VERSION"
    }
    if (!inputsMatch(m, inputs)) {
        return (
            "task inputs ${m["inputs"]} != $inputs -- the task prompt or its source " +
                "files changed since this rollout finished"
            )
    }
    val want = fingerprint(harnessDir)
    val got = m["harness"]
    if (want != got) {
        return "harness fingerprint $got != $want -- produced by a different configuration"
    }
    return "reusable"
}

private fun inputsMatch(m: Map<String, Any?>, inputs: String?): Boolean {
    val recorded = m["inputs"]
    return recorded == null || inputs == null || recorded == inputs
}

private fun Path.readTextForRunmark(): String =
    java.nio.file.Files.readString(this)

private fun prettyMarkJson(map: Map<String, Any?>): String {
    val keys = map.keys.sorted()
    val lines = keys.joinToString(",\n") { key ->
        "  \"$key\": ${jsonPrimitive(map[key])}"
    }
    return "{\n$lines\n}\n"
}

private fun jsonPrimitive(value: Any?): String = when (value) {
    null -> "null"
    is String -> "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""
    is Number, is Boolean -> value.toString()
    else -> "\"$value\""
}

private fun parseMarkJson(text: String): Map<String, Any?> {
    // Minimal parser for mark files written by this module (flat JSON object, string/number values).
    val out = linkedMapOf<String, Any?>()
    val pattern = Regex(""""([^"]+)"\s*:\s*("([^"]*)"|(-?\d+(?:\.\d+)?))""")
    pattern.findAll(text).forEach { match ->
        val key = match.groupValues[1]
        val str = match.groupValues[3]
        val num = match.groupValues[4]
        out[key] = when {
            str.isNotEmpty() -> str
            num.contains('.') -> num.toDouble()
            num.isNotEmpty() -> num.toInt()
            else -> null
        }
    }
    return out
}
