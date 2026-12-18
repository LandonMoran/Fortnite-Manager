package com.fortnitecloud.epic

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Audit 26 item 2: chunk trailer count is capped. */
class Audit26RawHttpClientTest {

    @Test
    fun too_many_chunk_trailers_are_refused() {
        val raw = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n" +
            "0\r\n" +
            "X-Trailer: y\r\n".repeat(RawHttpClient.MAX_TRAILER_COUNT + 1) +
            "\r\n"
        val stub = RawStubServer(listOf(raw.toByteArray(Charsets.ISO_8859_1)))
        try {
            val error = assertThrows<EpicNetworkError> {
                RawHttpClient.request(
                    "GET",
                    "http://127.0.0.1:${stub.port}/limited",
                    linkedMapOf(),
                    null,
                )
            }
            assertTrue(error.message.orEmpty().contains("too many chunk trailers"), error.message)
        } finally {
            stub.stop()
        }
    }
}
