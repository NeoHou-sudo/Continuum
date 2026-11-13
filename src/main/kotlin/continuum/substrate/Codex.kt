package continuum.substrate

import continuum.core.SubstrateLike
import continuum.core.SurfaceSpec

val CODEX_SURFACE = SurfaceSpec(
    name = "codex",
    alwaysOn = listOf("AGENTS.md"),
    alwaysOnMax = 8_000,
    alwaysOnCapReason = (
        "AGENTS.md is injected whole into EVERY turn, and codex additionally " +
            "truncates it silently at 32,768 bytes"
        ),
    skillDir = ".agents/skills",
    skillNameRule = "overrides_dir",
    triggerHint = (
        "Fix it by adding a trigger line naming `{name}` to AGENTS.md, e.g. \"When " +
            "<the situation this skill handles>, read .agents/skills/{name}/SKILL.md " +
            "and follow it.\""
        ),
    autotriggerFile = "AGENTS.md",
    triggerLine = "- When {desc}, read .agents/skills/{name}/SKILL.md and follow it.\n",
    subagentRequiresMode = false,
    pluginDir = null,
    hooksFile = ".codex/hooks.json",
    hookEvents = setOf(
        "PreToolUse",
        "PostToolUse",
        "PermissionRequest",
        "PreCompact",
        "PostCompact",
        "SessionStart",
        "SubagentStart",
        "SubagentStop",
        "UserPromptSubmit",
        "Stop",
    ),
    compileSkillScripts = true,
    rejectEmptyAlwaysOn = true,
    stubs = listOf(
        "scripts/README.md" to (
            "<!-- c7: deterministic helpers, run as `python3 scripts/<name>.py`. " +
                "Add one by emitting scripts/<name>.py. -->\n"
            ),
        "sub_agents/README.md" to (
            "<!-- c5: delegated codex agent roles. Add one as sub_agents/<name>/AGENT.md " +
                "with frontmatter `description:`. -->\n"
            ),
        ".codex/README.md" to (
            "<!-- c8: codex lifecycle hooks. Add ONE file, .codex/hooks.json. -->\n"
            ),
        ".agents/skills/README.md" to (
            "<!-- c6: reusable workflows. Add one as .agents/skills/<name>/SKILL.md. -->\n"
            ),
    ),
)

class CodexSubstrate : SubstrateLike {
    override val name: String = "cx"
    override fun surface(): SurfaceSpec = CODEX_SURFACE
}
