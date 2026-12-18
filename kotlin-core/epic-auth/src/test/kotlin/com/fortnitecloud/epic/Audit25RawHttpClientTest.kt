package com.fortnitecloud.epic

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Audit 25 item 6: the status line, header lines and chunk-size line are capped. */
class Audit25RawHttpClientTest {

    private fun requestAgainst(raw: ByteArray): EpicNetworkError {
        val stub = RawStubServer(listOf(raw))
        try {
            return assertThrows<EpicNetworkError> {
                RawHttpClient.request(
                    "GET",
                    "http://127.0.0.1:${stub.port}/limited",
                    linkedMapOf(),
                    null,
                )
            }
        } finally {
            stub.stop()
        }
    }

    private fun tooLong(prefix: String, suffix: String): ByteArray {
        val text = prefix + "A".repeat(RawHttpClient.MAX_LINE_BYTES + 16) + suffix
        return text.toByteArray(Charsets.ISO_8859_1)
    }

    @Test
    fun an_endless_status_line_is_refused() {
        val error = requestAgainst(tooLong("HTTP/1.1 200 ", ""))
        assertTrue(error.message.orEmpty().contains("status line is too long"), error.message)
    }

    @Test
    fun an_endless_header_line_is_refused() {
        val error = requestAgainst(
            tooLong("HTTP/1.1 200 OK\r\nX-Test: ", "\r\n\r\n")
        )
        assertTrue(error.message.orEmpty().contains("header line is too long"), error.message)
    }

    @Test
    fun too_many_response_headers_are_refused() {
        val head = "HTTP/1.1 200 OK\r\n" +
            "X-Test: y\r\n".repeat(RawHttpClient.MAX_HEADER_COUNT + 1) +
            "\r\n"
        val error = requestAgainst(head.toByteArray(Charsets.ISO_8859_1))
        assertTrue(error.message.orEmpty().contains("too many response headers"), error.message)
    }

    @Test
    fun an_endless_chunk_size_line_is_refused() {
        val head = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n"
        val error = requestAgainst(tooLong(head, "\r\n"))
        assertTrue(error.message.orEmpty().contains("chunk size line is too long"), error.message)
    }
}
