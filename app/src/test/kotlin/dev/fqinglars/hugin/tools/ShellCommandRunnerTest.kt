package dev.fqinglars.hugin.tools

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ShellCommandRunnerTest {
    private val shell = "/bin/sh"

    @Test
    fun `captures stdout stderr and exit code`() {
        val ok = ShellCommandRunner.run("printf 'hello\\n'", 5, shellPath = shell)
        assertFalse(ok.timedOut)
        assertEquals(0, ok.exitCode)
        assertEquals("hello", ok.output)

        val failed = ShellCommandRunner.run("echo oops >&2; exit 7", 5, shellPath = shell)
        assertFalse(failed.timedOut)
        assertEquals(7, failed.exitCode)
        assertEquals("oops", failed.output)
    }

    @Test
    fun `stops long running command by timeout`() {
        val result = ShellCommandRunner.run("sleep 5", 1, shellPath = shell)
        assertTrue(result.timedOut)
        assertEquals(-1, result.exitCode)
    }

    @Test
    fun `truncates large output`() {
        val result = ShellCommandRunner.run(
            "printf 'abcdefghijklmnopqrstuvwxyz'",
            5,
            shellPath = shell,
            maxOutputChars = 10,
        )
        assertFalse(result.timedOut)
        assertEquals(0, result.exitCode)
        assertTrue(result.output.startsWith("abcdefghij"))
        assertTrue(result.output.contains("обрезан"))
    }
}
