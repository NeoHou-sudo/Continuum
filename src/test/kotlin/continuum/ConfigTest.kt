package continuum

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

class ConfigTest {
    @TempDir
    lateinit var root: Path

    @Test
    fun scrubEnvDropsSecretKeys() {
        val scrubbed = scrubEnv(
            mapOf(
                "PATH" to "/bin",
                "OPENAI_API_KEY" to "secret",
                "MY_TOKEN" to "x",
                "JAVA_HOME" to "/jdk",
            ),
        )
        assertTrue("PATH" in scrubbed)
        assertTrue("JAVA_HOME" in scrubbed)
        assertFalse("OPENAI_API_KEY" in scrubbed)
        assertFalse("MY_TOKEN" in scrubbed)
    }

    @Test
    fun scrubEnvKeepOverridesDrop() {
        val scrubbed = scrubEnv(
            mapOf("OPENAI_API_KEY" to "secret", "PATH" to "/bin"),
            keep = setOf("OPENAI_API_KEY"),
        )
        assertTrue("OPENAI_API_KEY" in scrubbed)
        assertTrue("PATH" in scrubbed)
    }

    @Test
    fun loadDotenvSetdefaultAndQuotes() {
        val envFile = root.resolve(".env")
        envFile.writeText(
            """
            # comment
            export FOO=bar
            QUOTED="hello world"
            SHELL_WINS=from-file
            EMPTY=
            BAD-KEY=no
            KEEP=1 # trailing comment
            """.trimIndent(),
        )
        val into = mutableMapOf("SHELL_WINS" to "from-shell")
        loadDotenv(envFile, into)
        assertEquals("bar", into["FOO"])
        assertEquals("hello world", into["QUOTED"])
        assertEquals("from-shell", into["SHELL_WINS"])
        assertEquals("1", into["KEEP"])
        assertEquals("", into["EMPTY"])
        assertFalse("BAD-KEY" in into)
    }

    @Test
    fun envTreatsBlankAsUnset() {
        assertEquals("fallback", env("MISSING", "fallback", emptyMap()))
        assertEquals("fallback", env("BLANK", "fallback", mapOf("BLANK" to "")))
        assertEquals("set", env("X", "fallback", mapOf("X" to "set")))
    }
}
