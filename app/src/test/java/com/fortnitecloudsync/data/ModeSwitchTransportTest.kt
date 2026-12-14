package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The sign-in and launch path unzips a gzip reply, and its timeouts fit inside
 * the check that gives up on it.
 *
 * 1.0.59: the launch and sign-in requests ask for `gzip, deflate`, and this
 * transport read the compressed bytes raw, so the token fields were never found
 * and a sign-in Epic had answered was said as unconfirmed.
 *
 * The transport itself opens a socket, and the app's unit tests run on the
 * Android stub jar, which has no `com.sun.net.httpserver` to answer with. The
 * unzip is read from the transport's own source, the way `LoginScreenNoLogTest`
 * reads a screen. The two timeouts are plain constants, so they are read as
 * values.
 */
class ModeSwitchTransportTest {

    private fun transportSource(): String {
        val candidates = listOf(
            File("src/main/java/com/fortnitecloudsync/data/ModeSwitch.kt"),
            File("app/src/main/java/com/fortnitecloudsync/data/ModeSwitch.kt")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("ModeSwitch.kt was not found", file != null)
        return file!!.readText()
    }

    @Test
    fun a_compressed_reply_is_unzipped_before_the_field_is_read() {
        val source = transportSource()

        assertTrue(
            "the reply's Content-Encoding is not read again, so a gzip body arrives raw",
            source.contains("connection.contentEncoding")
        )
        assertTrue(
            "the gzip branch must unzip the stream",
            source.contains("compressed -> GZIPInputStream(stream)")
        )
        assertTrue(
            "the unzip import is missing",
            source.contains("import java.util.zip.GZIPInputStream")
        )
        assertTrue(
            "the body is unzipped after it is read, not before",
            source.indexOf("GZIPInputStream(stream)") > source.indexOf("val compressed =")
        )
    }

    @Test
    fun both_timeouts_are_inside_the_fifteen_second_launch_check() {
        // Python uses (5, 10). The check that abandons the call gives up at 15 s.
        assertEquals(5_000, HttpUrlConnectionTransport.CONNECT_TIMEOUT_MS)
        assertEquals(10_000, HttpUrlConnectionTransport.READ_TIMEOUT_MS)
        assertTrue(
            "a timeout must not outlive the check that abandons the call",
            HttpUrlConnectionTransport.READ_TIMEOUT_MS < 15_000
        )
        assertTrue(
            "connect plus read must fit inside the check",
            HttpUrlConnectionTransport.CONNECT_TIMEOUT_MS + HttpUrlConnectionTransport.READ_TIMEOUT_MS <= 15_000
        )
    }
}
