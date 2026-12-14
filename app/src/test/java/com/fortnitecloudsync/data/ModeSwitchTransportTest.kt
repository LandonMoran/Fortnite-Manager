package com.fortnitecloudsync.data

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.zip.GZIPOutputStream

/**
 * The sign-in and launch path unzips a gzip reply, and its timeouts fit inside
 * the check that gives up on it.
 *
 * 1.0.59: the launch and sign-in requests ask for `gzip, deflate`, and this
 * transport read the compressed bytes raw, so the token fields were never found
 * and a sign-in Epic had answered was said as unconfirmed.
 */
class ModeSwitchTransportTest {

    private val body = """{"access_token":"TOKEN","expires_in":7200}"""

    private fun serve(handler: (com.sun.net.httpserver.HttpExchange) -> Unit): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/launch") { exchange -> handler(exchange) }
        server.start()
        return server
    }

    @Test
    fun a_compressed_reply_is_unzipped_before_the_field_is_read() {
        val server = serve { exchange ->
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val payload = out.toByteArray()
            exchange.responseHeaders.add("Content-Encoding", "gzip")
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        try {
            val url = "http://127.0.0.1:" + server.address.port + "/launch"
            val response = HttpUrlConnectionTransport().send(
                EpicRequest(
                    method = "POST",
                    url = url,
                    headers = listOf(
                        "Accept-Encoding" to "gzip, deflate",
                        "Content-Type" to "application/json"
                    ),
                    body = "{}"
                )
            )
            assertEquals(200, response.status)
            assertEquals(body, response.body)
            assertEquals("TOKEN", field(response.body, "access_token"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun an_uncompressed_reply_is_read_as_it_arrives() {
        val server = serve { exchange ->
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        try {
            val url = "http://127.0.0.1:" + server.address.port + "/launch"
            val response = HttpUrlConnectionTransport().send(
                EpicRequest(method = "GET", url = url, headers = emptyList(), body = null)
            )
            assertEquals(body, response.body)
        } finally {
            server.stop(0)
        }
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
