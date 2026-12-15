package com.fortnitecloudsync.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * No caught failure on the Passes screen disappears without a trace.
 *
 * A catch keeps the screen open and says one line, so a plain test cannot see it.
 * This reads the screen's own source, the way the other source tests do: every
 * `catch (e: Exception)` block in it must record the reason for the copy log.
 */
class PassesSilentCatchTest {

    private fun source(): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/ui/PassesViewModel.kt"),
            File("app/src/main/java/com/fortnitecloudsync/ui/PassesViewModel.kt")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("PassesViewModel.kt was not found", file != null)
        return file!!.readText()
    }

    /** The body of each `catch (e: Exception)` block, brace by brace. */
    private fun catchBodies(text: String): List<String> {
        val mark = "catch (e: Exception) {"
        val bodies = mutableListOf<String>()
        var from = text.indexOf(mark)
        while (from >= 0) {
            var depth = 0
            var i = text.indexOf('{', from)
            val start = i
            while (i < text.length) {
                when (text[i]) {
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) break
                    }
                }
                i++
            }
            bodies += text.substring(start, minOf(i + 1, text.length))
            from = text.indexOf(mark, i)
        }
        return bodies
    }

    @Test
    fun every_caught_failure_is_written_to_the_log() {
        val bodies = catchBodies(source())
        assertTrue("no catch block was found, so the check proves nothing", bodies.isNotEmpty())
        bodies.forEach { body ->
            assertTrue(
                "a caught failure says a line but keeps no reason: $body",
                body.contains("logFailure(")
            )
        }
    }
}
