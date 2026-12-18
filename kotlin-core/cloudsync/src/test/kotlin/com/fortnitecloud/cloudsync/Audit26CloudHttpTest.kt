package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Audit 26 item 2: header and chunk trailer counts are capped. */
class Audit26CloudHttpTest {

    private fun requestAgainst(response: String): CloudConnectionError {
        val bytes = response.toByteArray(Charsets.ISO_8859_1)
        StubServer(listOf(ScriptStep.Respond(bytes))).use { server ->
            return assertThrows<CloudConnectionError> {
                CloudHttpClient().get(
                    "http://127.0.0.1:${server.port}/fortnite/api/cloudstorage/user/test",
                    emptyMap(),
                )
            }
        }
    }

    @Test
    fun too_many_response_headers_are_refused() {
        val response = "HTTP/1.1 200 OK\r\n" +
            "X-Test: y\r\n".repeat(MAX_HEADER_COUNT + 1) +
            "\r\n"
        val error = requestAgainst(response)
        assertTrue(error.message.orEmpty().contains("too many response headers"), error.message)
        assertFalse(error.transient)
    }

    @Test
    fun too_many_chunk_trailers_are_refused() {
        val response = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n" +
            "0\r\n" +
            "X-Trailer: y\r\n".repeat(MAX_TRAILER_COUNT + 1) +
            "\r\n"
        val error = requestAgainst(response)
        assertTrue(error.message.orEmpty().contains("too many chunk trailers"), error.message)
        assertFalse(error.transient)
    }
}
