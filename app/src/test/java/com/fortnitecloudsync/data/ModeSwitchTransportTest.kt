package com.fortnitecloudsync.data

import com.fortnitecloudsync.data.token.SessionKeeper
import com.fortnitecloudsync.data.token.SessionRequests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream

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
            "the body is not decoded with its advertised encoding",
            source.contains("decodeBody(bytes, connection.contentEncoding)")
        )
        assertTrue(
            "the gzip branch must unzip the body",
            source.contains("GZIPInputStream(ByteArrayInputStream(out))")
        )
        assertTrue(
            "the deflate branch must inflate the body",
            source.contains("InflaterInputStream(ByteArrayInputStream(raw))")
        )
        assertTrue(
            "raw deflate without the zlib wrapper is not handled",
            source.contains("Inflater(true)")
        )
        assertTrue(
            "the unzip import is missing",
            source.contains("import java.util.zip.GZIPInputStream")
        )
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    private fun deflate(bytes: ByteArray, raw: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, raw)
        try {
            DeflaterOutputStream(out, deflater).use { it.write(bytes) }
        } finally {
            deflater.end()
        }
        return out.toByteArray()
    }

    @Test
    fun the_verify_call_uses_shorter_timeouts_than_the_python_transport_default() {
        // The request bytes stay the same; only the verify wait is shorter, so one
        // verify call finishes well inside the 15 second launch proof limit.
        val verify = SessionRequests.verify("eg1~saved")
        assertEquals(SessionRequests.VERIFY_CONNECT_TIMEOUT_MS, verify.connectTimeoutMs)
        assertEquals(SessionRequests.VERIFY_READ_TIMEOUT_MS, verify.readTimeoutMs)
        assertEquals(3_000, SessionRequests.VERIFY_CONNECT_TIMEOUT_MS)
        assertEquals(5_000, SessionRequests.VERIFY_READ_TIMEOUT_MS)
        assertTrue(
            "one verify call must finish well inside the launch proof limit",
            verify.connectTimeoutMs!! + verify.readTimeoutMs!! < SessionKeeper.PROVE_LIMIT_MS
        )
    }

    @Test
    fun gzip_and_both_deflate_shapes_decode_to_the_same_text() {
        val text = "{\"status\":\"notified\"}"
        val bytes = text.toByteArray(Charsets.UTF_8)

        assertEquals(text, String(decodeBody(gzip(bytes), "gzip"), Charsets.UTF_8))
        assertEquals(text, String(decodeBody(deflate(bytes, raw = false), "deflate"), Charsets.UTF_8))
        assertEquals(text, String(decodeBody(deflate(bytes, raw = true), "deflate"), Charsets.UTF_8))
        assertEquals(text, String(decodeBody(bytes, null), Charsets.UTF_8))
    }

    @Test
    fun chained_encodings_decode_in_reverse_order() {
        val text = "{\"status\":\"notified\"}"
        val bytes = text.toByteArray(Charsets.UTF_8)
        // Content-Encoding: gzip, deflate means gzip was applied first, then deflate.
        val body = deflate(gzip(bytes), raw = false)
        assertEquals(text, String(decodeBody(body, "gzip, deflate"), Charsets.UTF_8))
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
