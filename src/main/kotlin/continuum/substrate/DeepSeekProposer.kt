package continuum.substrate

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import continuum.core.Proposer
import continuum.core.ProposerError
import continuum.core.Reply
import continuum.loadDotenv
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * OpenAI-compatible chat proposer aimed at DeepSeek (`https://api.deepseek.com`).
 * Edits write into `context/harness/`; select/experience return fenced replies.
 */
class DeepSeekProposer(
    apiKey: String? = null,
    baseUrl: String? = null,
    model: String? = null,
    private val timeout: Duration = Duration.ofSeconds(120),
    private val maxRetries: Int = 4,
) : Proposer {
    private val gson = Gson()
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build()
    private val key: String
    private val endpoint: String
    private val modelId: String

    init {
        val env = linkedMapOf<String, String>()
        System.getenv().forEach { (k, v) -> env[k] = v }
        listOf(
            Path.of(".env"),
            Path.of(System.getProperty("user.dir"), ".env"),
            Path.of("c:\\代码\\开源项目\\Continuum\\.env"),
        ).forEach { loadDotenv(it, env) }
        key = (apiKey ?: env["DEEPSEEK_API_KEY"] ?: env["OPENAI_API_KEY"]).orEmpty()
        if (key.isBlank()) {
            throw IllegalStateException("DEEPSEEK_API_KEY missing — set it in .env or the environment")
        }
        val base = (baseUrl ?: env["DEEPSEEK_BASE_URL"] ?: "https://api.deepseek.com").trimEnd('/')
        endpoint = "$base/v1/chat/completions"
        modelId = model ?: env["DEEPSEEK_MODEL"] ?: "deepseek-chat"
    }

    override fun call(
        mission: String,
        contextDir: Path?,
        label: String,
        harvest: String?,
        maxAttempts: Int?,
    ): Reply {
        val context = contextDir ?: throw ProposerError("missing context")
        val attempts = maxOf(1, maxAttempts ?: maxRetries)
        return when {
            label.startsWith("select.") -> chatOnly(label, mission, context, attempts, selectSystem())
            label.startsWith("experience.") -> chatOnly(label, mission, context, attempts, experienceSystem())
            else -> editHarness(label, mission, context, attempts)
        }
    }

    private fun editHarness(label: String, mission: String, context: Path, attempts: Int): Reply {
        val workspace = context.resolve("harness")
        if (!workspace.isDirectory()) throw ProposerError("missing context/harness", attempts = 0)
        val script = workspace.resolve("scripts/summarize.py")
        val current = if (script.isRegularFile()) script.readText() else ""
        val system = """
You are Continuum's harness editor. Edit the Python harness so signed ledger amounts sum correctly.
Return ONLY the full contents of scripts/summarize.py inside a single fenced block:
```python
...code...
```
Optionally wrap a short note in <notes>...</notes>.
Do not omit credits (negative amounts). Prefer summing every signed amount from the CSV.
        """.trimIndent()
        val user = buildString {
            appendLine(mission.take(12_000))
            appendLine()
            appendLine("# CURRENT scripts/summarize.py")
            appendLine("```python")
            appendLine(current)
            appendLine("```")
        }
        val (text, tries) = chat(system, user, attempts)
        val code = extractFence(text, "python") ?: extractFence(text, "") 
            ?: throw ProposerError("DeepSeek returned no python fence for $label", attempts = tries)
        script.parent.createDirectories()
        script.writeText(code.trimEnd() + "\n")
        // touch always-on stubs so readTree keeps surface happy
        return Reply(
            label = label,
            text = text,
            ok = true,
            attempts = tries,
            channel = "deepseek",
            workspace = workspace,
        )
    }

    private fun chatOnly(
        label: String,
        mission: String,
        context: Path,
        attempts: Int,
        system: String,
    ): Reply {
        val extra = summarizeContext(context)
        val (text, tries) = chat(system, mission.take(10_000) + "\n\n" + extra, attempts)
        return Reply(label = label, text = text, ok = true, attempts = tries, channel = "deepseek")
    }

    private fun selectSystem(): String = """
You are Continuum's blind selector. Pick the candidate whose deliverable matches the signed ledger total.
Reply with a short <why>...</why> and a fenced choice:
```choice
<label>
```
Use the exact candidate label (filename stem).
    """.trimIndent()

    private fun experienceSystem(): String = """
You are Continuum's reflection writer. If the adopted harness differs from base and helped, emit:
<edits>
component: scripts/summarize.py
</edits>

<experience>
cue: ...
lesson: ...
evidence: ...
confidence: high
</experience>
If nothing useful was learned, reply exactly: NO_ENTRY
    """.trimIndent()

    private fun summarizeContext(context: Path): String {
        val bits = mutableListOf<String>()
        val source = context.resolve("source/ledger.csv")
        if (source.isRegularFile()) bits += "ledger.csv:\n" + source.readText().take(2000)
        val candidates = context.resolve("candidates")
        if (candidates.isDirectory()) {
            Files.list(candidates).use { stream ->
                stream.filter { it.fileName.toString().endsWith(".md") }.sorted().forEach { p ->
                    bits += "candidate ${p.fileName}:\n" + p.readText().take(500)
                }
            }
        }
        return bits.joinToString("\n\n").take(8_000)
    }

    private fun chat(system: String, user: String, attempts: Int): Pair<String, Int> {
        var lastErr = "unknown"
        var tried = 0
        repeat(attempts) { i ->
            tried = i + 1
            try {
                val body = JsonObject().apply {
                    addProperty("model", modelId)
                    add(
                        "messages",
                        gson.toJsonTree(
                            listOf(
                                mapOf("role" to "system", "content" to system),
                                mapOf("role" to "user", "content" to user),
                            ),
                        ),
                    )
                    addProperty("temperature", 0.2)
                }
                val req = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(timeout)
                    .header("Authorization", "Bearer $key")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(body), StandardCharsets.UTF_8))
                    .build()
                val resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                if (resp.statusCode() == 429 || resp.statusCode() >= 500) {
                    lastErr = "HTTP ${resp.statusCode()}: ${resp.body().take(200)}"
                    Thread.sleep((500L * (1 shl i)).coerceAtMost(8_000))
                    return@repeat
                }
                if (resp.statusCode() !in 200..299) {
                    throw ProposerError(
                        "DeepSeek HTTP ${resp.statusCode()}: ${resp.body().take(400)}",
                        attempts = tried,
                    )
                }
                val root = JsonParser.parseString(resp.body()).asJsonObject
                val content = root.getAsJsonArray("choices")
                    ?.get(0)?.asJsonObject
                    ?.getAsJsonObject("message")
                    ?.get("content")?.asString
                    ?: throw ProposerError("empty DeepSeek content", attempts = tried)
                return content to tried
            } catch (ex: ProposerError) {
                throw ex
            } catch (ex: Exception) {
                lastErr = "${ex.javaClass.simpleName}: ${ex.message}"
                Thread.sleep((400L * (1 shl i)).coerceAtMost(6_000))
            }
        }
        throw ProposerError("DeepSeek failed after $tried attempts: $lastErr", attempts = tried)
    }

    private fun extractFence(text: String, lang: String): String? {
        val re = if (lang.isBlank()) {
            Regex("""(?s)```\s*\n(.*?)```""")
        } else {
            Regex("""(?s)```$lang\s*\n(.*?)```""", RegexOption.IGNORE_CASE)
        }
        return re.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
    }
}

fun deepSeekConfigured(envFile: Path = Path.of(".env")): Boolean {
    val env = linkedMapOf<String, String>()
    System.getenv().forEach { (k, v) -> env[k] = v }
    loadDotenv(envFile, env)
    loadDotenv(Path.of("c:\\代码\\开源项目\\Continuum\\.env"), env)
    return !env["DEEPSEEK_API_KEY"].isNullOrBlank()
}
