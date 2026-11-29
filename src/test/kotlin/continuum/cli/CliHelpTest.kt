package continuum.cli

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.PrintStream

class CliHelpTest {
    @Test
    fun demoHelpExitsZero() {
        val out = captureStdout { assertEquals(0, runDemo(arrayOf("--help"))) }
        assertTrue("Usage: continuum-demo" in out)
    }

    @Test
    fun reportHelpExitsZero() {
        val out = captureStdout { assertEquals(0, runReport(arrayOf("--help"))) }
        assertTrue("Usage: continuum-report" in out)
        assertTrue("--bases" in out)
        assertTrue("--verify-gold" in out)
    }

    private fun captureStdout(block: () -> Unit): String {
        val buf = ByteArrayOutputStream()
        val prev = System.out
        System.setOut(PrintStream(buf))
        return try {
            block()
            buf.toString()
        } finally {
            System.setOut(prev)
        }
    }
}
