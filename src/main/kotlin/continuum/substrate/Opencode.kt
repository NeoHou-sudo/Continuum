package continuum.substrate

import continuum.core.SubstrateLike
import continuum.core.SurfaceSpec

val OPENCODE_SURFACE = SurfaceSpec(
    name = "opencode",
    alwaysOn = listOf(
        "systemprompt.md",
        "guardrails.md",
        "LongTermMEMORY.md",
        "tool_descriptions/tool_guidance.md",
    ),
    alwaysOnMax = 24_000,
    alwaysOnCapReason = "every token here competes with the agent's own output budget",
    skillDir = "skills",
    skillNameRule = "must_match",
    triggerHint = (
        "Fix it by adding a trigger line naming `{name}` to systemprompt.md or " +
            "guardrails.md, e.g. \"When <the situation this skill handles>, load the " +
            "`{name}` skill.\""
        ),
    autotriggerFile = "guardrails.md",
    triggerLine = "- When {desc}, load the `{name}` skill.\n",
    subagentRequiresMode = true,
    pluginDir = "plugin",
    hooksFile = null,
    stubs = listOf(
        "scripts/README.md" to (
            "<!-- c7: deterministic helpers, run as `python3 scripts/<name>.py`. " +
                "Add one by emitting scripts/<name>.py. -->\n"
            ),
        "sub_agents/README.md" to (
            "<!-- c5: delegated subagents, invoked with the `task` tool in their OWN context. " +
                "Add one as sub_agents/<name>/AGENT.md with frontmatter `mode: subagent` and " +
                "`description:`. -->\n"
            ),
        "plugin/README.md" to (
            "<!-- c8: OpenCode plugins. Acts INSIDE the tool loop -- the only lever that can " +
                "enforce something the model cannot skip. Add one as plugin/<name>.ts. -->\n"
            ),
        "skills/README.md" to (
            "<!-- c6: reusable workflows loaded on demand via the `skill` tool. Add one as " +
                "skills/<name>/SKILL.md with frontmatter `name:` matching the directory and a " +
                "`description:`. -->\n"
            ),
    ),
)

class OpencodeSubstrate : SubstrateLike {
    override val name: String = "oc"
    override fun surface(): SurfaceSpec = OPENCODE_SURFACE
}
