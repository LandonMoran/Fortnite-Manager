package com.fortnitecloudsync.eosparties

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.zip.GZIPOutputStream

/**
 * The one transport unzips a gzip reply for every call, and asks for gzip only
 * for a call that opts in, so the big reads arrive compressed without changing
 * the request bytes of any other call. Without the decode a gzip reply is read
 * as bytes and breaks the parse.
 */
class UrlConnectionTransportGzipTest {

    private val body =
        """{"data":{"quests":{"quest:quest_s44_bp_br_c1_04":{"name":"Search chests"}}}}"""

    private fun gzip(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    private fun serve(handler: (com.sun.net.httpserver.HttpExchange) -> Unit): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/quests") { exchange -> handler(exchange) }
        server.start()
        return server
    }

    private fun url(server: HttpServer): String =
        "http://127.0.0.1:" + server.address.port + "/v1/quests?lang=en"

    @Test
    fun a_call_that_opts_in_is_asked_for_compressed_and_is_unzipped_here() {
        var asked = ""
        val server = serve { exchange ->
            asked = exchange.requestHeaders.getFirst("Accept-Encoding").orEmpty()
            val payload = gzip(body)
            exchange.responseHeaders.add("Content-Encoding", "gzip")
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        try {
            val response = UrlConnectionTransport().send(
                PartyRequest(
                    method = "GET",
                    url = url(server),
                    headers = mapOf("Accept" to "application/json"),
                    body = null,
                    gzip = true
                )
            )
            assertEquals(200, response.status)
            assertTrue("gzip was not asked for: '$asked'", asked.contains("gzip", ignoreCase = true))
            assertEquals(body, response.body)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun a_caller_that_sets_its_own_encoding_keeps_it() {
        var asked = ""
        val server = serve { exchange ->
            asked = exchange.requestHeaders.getFirst("Accept-Encoding").orEmpty()
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        try {
            val response = UrlConnectionTransport().send(
                PartyRequest(
                    method = "GET",
                    url = url(server),
                    headers = mapOf("Accept-Encoding" to "identity"),
                    body = null
                )
            )
            assertEquals("identity", asked)
            assertEquals(body, response.body)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun a_reply_that_is_not_compressed_is_read_as_it_arrives() {
        val server = serve { exchange ->
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        try {
            val response = UrlConnectionTransport().send(
                PartyRequest(method = "GET", url = url(server), headers = emptyMap(), body = null)
            )
            assertEquals(body, response.body)
            assertFalse(response.body.contains("\u0000"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun an_error_reply_that_is_compressed_is_unzipped_too() {
        val error = """{"errorCode":"errors.com.epicgames.not_found"}"""
        val server = serve { exchange ->
            val payload = gzip(error)
            exchange.responseHeaders.add("Content-Encoding", "gzip")
            exchange.sendResponseHeaders(404, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        try {
            val response = UrlConnectionTransport().send(
                PartyRequest(method = "GET", url = url(server), headers = emptyMap(), body = null)
            )
            assertEquals(404, response.status)
            assertEquals(error, response.body)
        } finally {
            server.stop(0)
        }
    }
}
