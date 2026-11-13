package continuum.core

import java.nio.file.Path

typealias ModelId = String

val CHANNELS = setOf("claude_cli", "opencode")
val INSTALL_MODES = setOf("workspace_agents_md", "home_dir_jinja", "workspace_config", "codex_root")

data class ChannelSpec(
    val kind: String,
    val model: ModelId,
    val effort: String = "high",
    val steps: Int = 120,
    val timeout: Int = 3600,
) {
    init {
        require(kind in CHANNELS) { "unknown channel '$kind'; expected one of $CHANNELS" }
    }
}

data class BenchPrompts(
    val work: String,
    val domainWord: String = "domain",
    val invLevers: String = "",
    val domLevers: String = "",
    val yardstick: String = "",
    val deliverableWord: String = "deliverable",
    val domainGuidance: String = "",
    val selectionChecks: String = "",
    val selectionLead: String = "",
    val selectionConformance: String = "full",
    val promptPack: String = "adapt",
) {
    init {
        require(promptPack in setOf("adapt", "tts")) {
            "BenchPrompts.promptPack must be 'adapt' or 'tts', got '$promptPack'"
        }
        val visible = mapOf(
            "work" to work,
            "invLevers" to invLevers,
            "domLevers" to domLevers,
            "yardstick" to yardstick,
            "domainGuidance" to domainGuidance,
            "selectionChecks" to selectionChecks,
        )
        for ((fieldName, value) in visible) {
            val low = value.lowercase()
            for (bad in listOf("benchmark", "evaluation", "grader", "rubric", "score")) {
                require(bad !in low) {
                    "BenchPrompts.$fieldName must describe the WORK, not its measurement (found '$bad')."
                }
            }
        }
    }
}

data class BenchSpec(
    val name: String,
    val runsRoot: Path,
    val installMode: String,
    val prompts: BenchPrompts,
    val channels: Map<String, ChannelSpec>,
    val domainWord: String = "domain",
    val leakGlobs: List<String> = emptyList(),
    val allowSubagents: Boolean = false,
    val reservedScripts: Set<String> = emptySet(),
    val proposerDeliverables: String = "contents",
    val stateDeliverable: Boolean = false,
    val obsTrunc: Int = 50_000,
) {
    init {
        require(installMode in INSTALL_MODES) {
            "unknown installMode '$installMode'; expected one of $INSTALL_MODES"
        }
    }
}

data class RunView(
    val label: String,
    val runId: String,
    val runDir: Path,
    val ok: Boolean,
    val delivered: Boolean,
    val costUsd: Double = 0.0,
    val wallS: Double = 0.0,
    val error: String = "",
)

interface SubstrateLike {
    val name: String
    fun surface(): SurfaceSpec
}

interface BenchmarkAdapter {
    val substrate: SubstrateLike
    val spec: BenchSpec

    fun tasks(split: String = "all"): List<String>
    fun domainOf(taskId: String): String
    fun taskPrompt(taskId: String): String
    fun taskFiles(taskId: String): Path
    fun baseHarness(): Path
    fun validateTree(harness: Tree)
    fun execute(taskId: String, harnessDir: Path?, runId: String, timeout: Int? = null): Path
    fun delivered(runDir: Path): Boolean
    fun trajectory(runDir: Path, obsTrunc: Int): String
    fun deliverableText(runDir: Path): String
    fun deliverableFiles(runDir: Path): Map<String, String>
    fun score(runDir: Path, taskId: String): Map<String, Any?> = emptyMap()
}

fun resolveChannelModel(
    kind: String?,
    model: String?,
    effort: String = "high",
    steps: Int = 120,
    timeout: Int = 3600,
    defaultKind: String = "opencode",
    defaultModels: Map<String, String> = mapOf("opencode" to "", "claude_cli" to ""),
): ChannelSpec {
    val useDefault = kind == null && model == null
    require((kind == null) == (model == null)) {
        "channel and model must be overridden TOGETHER; got kind=$kind, model=$model"
    }
    val resolvedKind = kind ?: defaultKind
    require(resolvedKind in CHANNELS) { "unknown channel '$resolvedKind'; expected one of $CHANNELS" }
    val resolvedModel = model ?: defaultModels[resolvedKind].orEmpty()
    if (resolvedModel.isBlank()) {
        if (useDefault) {
            return ChannelSpec(resolvedKind, "", effort, steps, timeout)
        }
        throw IllegalArgumentException("model override must not be empty")
    }
    if (resolvedKind == "opencode" && "/" !in resolvedModel) {
        throw IllegalArgumentException(
            "opencode channel needs a provider-prefixed model id, got '$resolvedModel'",
        )
    }
    if (resolvedKind == "claude_cli" && "/" in resolvedModel) {
        throw IllegalArgumentException(
            "claude_cli channel takes a bare Anthropic id, got '$resolvedModel'",
        )
    }
    return ChannelSpec(resolvedKind, resolvedModel, effort, steps, timeout)
}

fun resolvePrompts(adapter: BenchmarkAdapter, taskId: String): BenchPrompts = adapter.spec.prompts
