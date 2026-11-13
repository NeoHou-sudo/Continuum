package continuum.substrate

import continuum.core.isAllowed
import continuum.core.validate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class SurfaceTest {
    @Test
    fun opencodeAndCodexSurfacesDiffer() {
        assertEquals("opencode", OPENCODE_SURFACE.name)
        assertEquals("codex", CODEX_SURFACE.name)
        assertEquals("oc", OpencodeSubstrate().name)
        assertEquals("cx", CodexSubstrate().name)
        assertTrue(isAllowed(OPENCODE_SURFACE, "systemprompt.md"))
        assertTrue(isAllowed(CODEX_SURFACE, "AGENTS.md"))
        assertFalse(isAllowed(CODEX_SURFACE, "systemprompt.md"))
    }

    @Test
    fun codexRejectsEmptyAlwaysOn() {
        assertThrows<IllegalArgumentException> {
            validate(CODEX_SURFACE, mapOf("AGENTS.md" to "   "))
        }
    }
}
