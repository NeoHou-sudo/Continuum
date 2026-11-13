@file:OptIn(kotlin.io.path.ExperimentalPathApi::class)

package continuum.core

import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.relativeTo
import kotlin.io.path.walk

typealias Tree = Map<String, String>

data class SurfaceSpec(
    val name: String,
    val alwaysOn: List<String>,
    val alwaysOnMax: Int,
    val alwaysOnCapReason: String,
    val skillDir: String,
    val skillNameRule: String,
    val triggerHint: String,
    val autotriggerFile: String,
    val triggerLine: String,
    val subagentRequiresMode: Boolean,
    val pluginDir: String?,
    val hooksFile: String?,
    val hookEvents: Set<String> = emptySet(),
    val compileSkillScripts: Boolean = false,
    val rejectEmptyAlwaysOn: Boolean = false,
    val stubs: List<Pair<String, String>> = emptyList(),
)

fun normalizeRel(rel: String): String {
    var r = rel.trim().replace('\\', '/')
    if (r.startsWith("/") || ".." in r.split("/")) {
        throw IllegalArgumentException("path escapes the harness: $rel")
    }
    while (r.startsWith("./")) {
        r = r.drop(2)
    }
    return r.trim('/')
}

fun isAllowed(surface: SurfaceSpec, rel: String): Boolean {
    return try {
        val normalized = normalizeRel(rel)
        if (normalized in surface.alwaysOn) return true
        if (surface.hooksFile != null && normalized == surface.hooksFile) return true
        val sd = Regex.escape(surface.skillDir)
        val skill = Regex("""$sd/([a-z0-9][a-z0-9_\-]*)/SKILL\.md""")
        val skillScript = Regex("""$sd/[a-z0-9][a-z0-9_\-]*/scripts/[A-Za-z0-9_.\-]+""")
        val subagent = Regex("""sub_agents/([a-z0-9][a-z0-9_\-]*)/AGENT\.md""")
        val script = Regex("""scripts/[a-z0-9_][a-z0-9_]*\.py""")
        when {
            skill.matches(normalized) -> true
            skillScript.matches(normalized) -> true
            subagent.matches(normalized) -> true
            script.matches(normalized) -> true
            surface.pluginDir != null -> {
                val plugin = Regex("""${Regex.escape(surface.pluginDir)}/([a-z0-9][a-z0-9_\-]*)\.ts""")
                plugin.matches(normalized)
            }
            else -> false
        }
    } catch (_: IllegalArgumentException) {
        false
    }
}

private fun stubPaths(surface: SurfaceSpec): Set<String> =
    surface.stubs.map { it.first }.toSet()

fun readTree(surface: SurfaceSpec, dir: Path, rejected: MutableList<String>? = null): Tree {
    if (!dir.isDirectory()) return emptyMap()
    val stubs = stubPaths(surface)
    val out = linkedMapOf<String, String>()
    dir.walk().filter { it.isRegularFile() }.forEach { p ->
        if ("__pycache__" in p.toString()) return@forEach
        val rel = p.relativeTo(dir).toString().replace('\\', '/')
        if (rel in stubs) return@forEach
        if (!isAllowed(surface, rel)) {
            rejected?.add(rel)
            return@forEach
        }
        out[rel] = p.readText()
    }
  return out.toSortedMap()
}

fun writeTree(surface: SurfaceSpec, tree: Tree, dest: Path, stubs: Boolean = true): Path {
    Files.createDirectories(dest)
    val stubSet = stubPaths(surface)
    dest.walk().filter { it.isRegularFile() }.toList().asReversed().forEach { p ->
        val rel = p.relativeTo(dest).toString().replace('\\', '/')
        if (isAllowed(surface, rel) || rel in stubSet) {
            Files.deleteIfExists(p)
        }
    }
    for (a in surface.alwaysOn) {
        val path = dest.resolve(a)
        Files.createDirectories(path.parent)
        if (a !in tree && !Files.isRegularFile(path)) {
            Files.writeString(path, "")
        }
    }
    for ((rel, content) in tree) {
        val path = dest.resolve(normalizeRel(rel))
        Files.createDirectories(path.parent)
        Files.writeString(path, content)
    }
    if (stubs) {
        for ((rel, body) in surface.stubs) {
            val path = dest.resolve(rel)
            Files.createDirectories(path.parent)
            if (!Files.isRegularFile(path)) {
                Files.writeString(path, body)
            }
        }
    }
    return dest
}

fun alwaysOnText(surface: SurfaceSpec, tree: Tree): String =
    surface.alwaysOn.joinToString("\n\n") { tree[it].orEmpty() }

val RESERVED_SCRIPTS: Set<String> = setOf("read_doc.py", "pack.py", "unpack.py")

private const val NAME = "[a-z0-9][a-z0-9_\\-]*"

private fun rx(surface: SurfaceSpec): Map<String, Regex> {
    val sd = Regex.escape(surface.skillDir)
    val out = mutableMapOf(
        "skill" to Regex("""$sd/($NAME)/SKILL\.md"""),
        "skill_script" to Regex("""$sd/$NAME/scripts/[A-Za-z0-9_.\-]+"""),
        "subagent" to Regex("""sub_agents/($NAME)/AGENT\.md"""),
        "script" to Regex("""scripts/[a-z0-9_][a-z0-9_]*\.py"""),
        "script_ref" to Regex("""(?:python3?\s+)((?:$sd/[\w\-]+/)?scripts/[\w.\-]+\.py)"""),
    )
    surface.pluginDir?.let { out["plugin"] = Regex("""${Regex.escape(it)}/($NAME)\.ts""") }
    return out
}

fun skillNames(surface: SurfaceSpec, tree: Tree): List<String> {
    val skill = rx(surface)["skill"]!!
    return tree.keys.mapNotNull { rel -> skill.matchEntire(rel)?.groupValues?.get(1) }.distinct().sorted()
}

fun subagentNames(surface: SurfaceSpec, tree: Tree): List<String> {
    val sub = rx(surface)["subagent"]!!
    return tree.keys.mapNotNull { rel -> sub.matchEntire(rel)?.groupValues?.get(1) }.distinct().sorted()
}

fun isTree(surface: SurfaceSpec, dir: Path): Boolean =
    dir.isDirectory() && surface.alwaysOn.any { dir.resolve(it).isRegularFile() }

fun autotrigger(surface: SurfaceSpec, tree: MutableMap<String, String>, alwaysOnMax: Int? = null): List<String> {
    val cap = alwaysOnMax ?: surface.alwaysOnMax
    val fixed = mutableListOf<String>()
  var body = alwaysOnText(surface, tree)
    for (name in skillNames(surface, tree)) {
        if (name in body) continue
        val fm = tree["${surface.skillDir}/$name/SKILL.md"].orEmpty().take(600)
        val desc = Regex("""(?m)^description:\s*(.+)$""").find(fm)?.groupValues?.get(1)?.trim()?.trimEnd('.')
            ?: "the $name workflow applies"
        val line = surface.triggerLine.replace("{name}", name).replace("{desc}", desc)
        val cur = tree[surface.autotriggerFile].orEmpty()
        if (alwaysOnText(surface, tree).length + line.length + 2 > cap) continue
        tree[surface.autotriggerFile] = if (cur.isNotBlank()) cur.trimEnd() + "\n" + line else line
        body = alwaysOnText(surface, tree)
        fixed.add(name)
    }
    return fixed
}

fun validate(
    surface: SurfaceSpec,
    tree: Tree,
    allowSubagents: Boolean = true,
    alwaysOnMax: Int? = null,
    reservedScripts: Set<String> = RESERVED_SCRIPTS,
): Map<String, Any> {
    val errs = mutableListOf<String>()
    val r = rx(surface)
    val cap = alwaysOnMax ?: surface.alwaysOnMax
    val body = alwaysOnText(surface, tree)
    if (body.length > cap) {
        errs.add("always-on content is ${body.length} chars, over the $cap cap; ${surface.alwaysOnCapReason}")
    }
    if (surface.rejectEmptyAlwaysOn && body.isBlank()) {
        errs.add("${surface.alwaysOn.firstOrNull()} is empty")
    }
    val skills = checkSkills(surface, tree, body, errs)
    val subs = checkSubagents(surface, tree, allowSubagents, errs)
    for ((rel, src) in tree) {
        if (r["script"]!!.matches(rel) || (surface.compileSkillScripts && r["skill_script"]!!.matches(rel) && rel.endsWith(".py"))) {
            pyCompiles(rel, src, errs)
        }
    }
    checkScriptRefs(surface, tree, r, reservedScripts, errs)
    val hf = surface.hooksFile
    if (hf != null && hf in tree) {
        checkHooks(surface, tree[hf].orEmpty(), errs)
    }
    if (errs.isNotEmpty()) throw IllegalArgumentException(errs.joinToString(" | "))
    val out = linkedMapOf<String, Any>(
        "always_on_chars" to body.length,
        "n_files" to tree.size,
        "skills" to skills.size,
        "sub_agents" to subs.size,
        "scripts" to tree.keys.count { r["script"]!!.matches(it) },
    )
    surface.pluginDir?.let { out["plugins"] = tree.keys.count { r["plugin"]?.matches(it) == true } }
    if (surface.hooksFile != null) out["hooks"] = if (surface.hooksFile in tree) 1 else 0
    return out
}

fun diffSummary(surface: SurfaceSpec, before: Tree, after: Tree): Map<String, Any> {
    val added = (after.keys - before.keys).sorted()
    val removed = (before.keys - after.keys).sorted()
    val modified = (before.keys.intersect(after.keys)).filter { before[it] != after[it] }.sorted()
    return mapOf(
        "added" to added,
        "removed" to removed,
        "modified" to modified,
        "always_on_char_delta" to (alwaysOnText(surface, after).length - alwaysOnText(surface, before).length),
    )
}

fun diversity(trees: Map<String, Tree>): Map<String, Any> {
    val names = trees.keys.sorted()
    if (names.size < 2) return mapOf("n" to names.size, "n_distinct" to names.size, "mean_line_jaccard" to 1.0)
    fun lines(t: Tree): Set<String> = t.flatMap { (rel, c) ->
        c.lineSequence().filter { it.isNotBlank() }.map { ln -> "$rel:$ln" }
    }.toSet()
    val sets = names.associateWith { lines(trees.getValue(it)) }
    val sims = mutableListOf<Double>()
    for (i in names.indices) {
        for (j in i + 1 until names.size) {
            val a = names[i]
            val b = names[j]
            val u = sets[a]!! union sets[b]!!
            sims.add(if (u.isEmpty()) 1.0 else (sets[a]!! intersect sets[b]!!).size.toDouble() / u.size)
        }
    }
    val distinct = trees.values.map { it.entries.sortedBy { e -> e.key } }.toSet().size
    return mapOf(
        "n" to names.size,
        "n_distinct" to distinct,
        "mean_line_jaccard" to kotlin.math.round(sims.average() * 10000) / 10000,
    )
}

private fun checkSkills(surface: SurfaceSpec, tree: Tree, body: String, errs: MutableList<String>): List<String> {
    val skills = skillNames(surface, tree)
    for (name in skills) {
        val fm = tree["${surface.skillDir}/$name/SKILL.md"].orEmpty().take(600)
        if (!Regex("""(?m)^description:\s*\S""").containsMatchIn(fm)) {
            errs.add("${surface.skillDir}/$name/SKILL.md needs a description")
        }
        val mName = Regex("""(?m)^name:\s*(\S+)\s*$""").find(fm)
        if (surface.skillNameRule == "must_match") {
            if (mName == null || mName.groupValues[1] != name) {
                errs.add("${surface.skillDir}/$name/SKILL.md needs name: $name")
            }
        } else if (mName != null && mName.groupValues[1] != name) {
            errs.add("${surface.skillDir}/$name/SKILL.md name mismatch")
        }
        if (name !in body) {
            errs.add("skill '$name' is never named in the always-on text")
        }
    }
    return skills
}

private fun checkSubagents(surface: SurfaceSpec, tree: Tree, allowSubagents: Boolean, errs: MutableList<String>): List<String> {
    val subs = subagentNames(surface, tree)
    if (subs.isNotEmpty() && !allowSubagents) errs.add("sub_agents are not available on this deployment: $subs")
    for (name in subs) {
        val fm = tree["sub_agents/$name/AGENT.md"].orEmpty().take(600)
        if (surface.subagentRequiresMode && !Regex("""(?m)^mode:\s*subagent\s*$""").containsMatchIn(fm)) {
            errs.add("sub_agents/$name/AGENT.md needs mode: subagent")
        }
        if (!Regex("""(?m)^description:\s*\S""").containsMatchIn(fm)) {
            errs.add("sub_agents/$name/AGENT.md needs description")
        }
    }
    return subs
}

internal fun checkHooks(surface: SurfaceSpec, src: String, errs: MutableList<String>) {
    val hf = surface.hooksFile ?: return
    val doc = try {
        JsonParser.parseString(src)
    } catch (ex: Exception) {
        errs.add("$hf is not valid JSON: $ex")
        return
    }
    if (!doc.isJsonObject) {
        errs.add("""$hf needs a top-level {"hooks": {"<Event>": [...]}} object""")
        return
    }
    val hooks = doc.asJsonObject.get("hooks")
    if (hooks == null || !hooks.isJsonObject || hooks.asJsonObject.size() == 0) {
        errs.add("""$hf needs a top-level {"hooks": {"<Event>": [...]}} object""")
        return
    }
    for ((event, entriesEl) in hooks.asJsonObject.entrySet()) {
        if (event !in surface.hookEvents) {
            errs.add(
                "$hf: unknown event '$event'; the framework dispatches " +
                    surface.hookEvents.sorted().joinToString(", ") + " (PascalCase)",
            )
            continue
        }
        if (!entriesEl.isJsonArray) {
            errs.add("$hf: $event must map to a LIST of matcher entries")
            continue
        }
        entriesEl.asJsonArray.forEachIndexed { i, entryEl ->
            if (!entryEl.isJsonObject) {
                errs.add("$hf: $event[$i] needs a `hooks` list")
                return@forEachIndexed
            }
            val hookList = entryEl.asJsonObject.get("hooks")
            if (hookList == null || !hookList.isJsonArray) {
                errs.add("$hf: $event[$i] needs a `hooks` list")
                return@forEachIndexed
            }
            hookList.asJsonArray.forEach { hEl ->
                if (!hEl.isJsonObject) {
                    errs.add("""$hf: $event[$i] hook type must be "command"""")
                    return@forEach
                }
                val h = hEl.asJsonObject
                if (h.get("type")?.asString != "command") {
                    errs.add(
                        """$hf: $event[$i] hook type must be "command" — """ +
                            "async/prompt/agent hooks are skipped as 'not supported yet'",
                    )
                } else if (h.get("command")?.asString?.trim().isNullOrEmpty()) {
                    errs.add("$hf: $event[$i] has an empty `command`")
                }
            }
        }
    }
}

private fun checkScriptRefs(
    surface: SurfaceSpec,
    tree: Tree,
    r: Map<String, Regex>,
    reservedScripts: Set<String>,
    errs: MutableList<String>,
) {
    val have = tree.keys.filter { r["script"]!!.matches(it) || r["skill_script"]!!.matches(it) }.toSet()
    for ((rel, src) in tree) {
        if (!(r["skill"]!!.matches(rel) || rel in surface.alwaysOn)) continue
        for (ref in r["script_ref"]!!.findAll(src)) {
            val path = ref.groupValues[1]
            if (path.substringAfterLast('/') in reservedScripts) continue
            if (path !in have) errs.add("$rel invokes `$path` but that file is not in the harness")
        }
    }
}

private fun pyCompiles(rel: String, src: String, errs: MutableList<String>) {
    val py = if (System.getProperty("os.name").lowercase().contains("win")) "py" else "python3"
    try {
        val tmp = Files.createTempFile("continuum-compile-", ".py")
        Files.writeString(tmp, src)
        val p = ProcessBuilder(py, "-m", "py_compile", tmp.toString())
            .redirectErrorStream(true)
            .start()
        if (p.waitFor() != 0) errs.add("$rel does not compile")
        Files.deleteIfExists(tmp)
    } catch (_: Exception) {
        // If Python is absent, skip compile gate (demo workflow still runs execute separately).
    }
}

private fun jsonString(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
