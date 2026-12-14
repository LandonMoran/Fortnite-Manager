package com.fortnitecloudsync.eosparties

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.zip.GZIPOutputStream

/**
 * Compression is opt-in per call. A call that does not ask sends the same bytes
 * it sent before, so no request of the Python reference changes; a call that
 * asks sends `Accept-Encoding: gzip` and reads the packed reply.
 */
class GzipOptInTest {

    private lateinit var server: HttpServer
    private val encodings = mutableListOf<String?>()
    private val body = "{\"ok\":true}"

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/plain") { exchange -> answer(exchange, packed = false) }
        server.createContext("/packed") { exchange -> answer(exchange, packed = true) }
        server.start()
    }

    @After
    fun stop() {
        server.stop(0)
    }

    private fun answer(exchange: HttpExchange, packed: Boolean) {
        encodings.add(exchange.requestHeaders.getFirst("Accept-Encoding"))
        val bytes = body.toByteArray(Charsets.UTF_8)
        if (packed) {
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(bytes) }
            val zipped = out.toByteArray()
            exchange.responseHeaders.add("Content-Encoding", "gzip")
            exchange.sendResponseHeaders(200, zipped.size.toLong())
            exchange.responseBody.use { it.write(zipped) }
        } else {
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    private fun url(path: String) = "http://127.0.0.1:" + server.address.port + path

    @Test
    fun a_call_that_does_not_ask_for_gzip_sends_no_accept_encoding_header() {
        val response = UrlConnectionTransport().send(
            PartyRequest(method = "GET", url = url("/plain"), headers = emptyMap(), body = null)
        )

        assertEquals(body, response.body)
        assertNull("a call that did not opt in changed its request bytes", encodings.single())
    }

    @Test
    fun a_call_that_asks_for_gzip_sends_the_header_and_reads_the_packed_body() {
        val response = UrlConnectionTransport().send(
            PartyRequest(
                method = "GET",
                url = url("/packed"),
                headers = emptyMap(),
                body = null,
                gzip = true
            )
        )

        assertEquals("gzip", encodings.single())
        assertEquals(body, response.body)
    }

    @Test
    fun a_gzip_call_that_sets_its_own_header_keeps_it() {
        val response = UrlConnectionTransport().send(
            PartyRequest(
                method = "GET",
                url = url("/plain"),
                headers = mapOf("Accept-Encoding" to "identity"),
                body = null,
                gzip = true
            )
        )

        assertEquals("identity", encodings.single())
        assertEquals(body, response.body)
    }
}
