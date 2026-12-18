package com.fortnitecloud.epic

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Audit 24 findings 1, 2 and 22: redirects and reply size limits in RawHttpClient. */
class Audit24RawHttpClientTest {

    private fun response(status: Int, location: String? = null, body: String = ""): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status X\r\n" +
            (location?.let { "Location: $it\r\n" } ?: "") +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + bytes
    }

    @Test
    fun a_307_redirect_to_http_is_refused_without_a_second_request() {
        val stub = RawStubServer(
            listOf(response(307, location = "http://127.0.0.1:PORT/next"))
        )
        try {
            val headers = linkedMapOf(
                "Authorization" to "bearer fake-token",
                "Content-Type" to "application/json",
            )
            val body = """{"code":"one-time-fake-code"}""".toByteArray(Charsets.UTF_8)
            var calls = 0
            val sender: (String, String, LinkedHashMap<String, String>, ByteArray?) -> RawResponse =
                { method, url, sendHeaders, sendBody ->
                    calls += 1
                    // The stub speaks plain HTTP; only the socket call changes scheme.
                    RawHttpClient.sendOnce(
                        method,
                        url.replaceFirst("https://", "http://"),
                        sendHeaders,
                        sendBody,
                    )
                }

            val error = assertThrows<EpicNetworkError> {
                RawHttpClient.request(
                    "POST",
                    "https://127.0.0.1:${stub.port}/start",
                    headers,
                    body,
                    sender,
                )
            }

            assertTrue(error.message.orEmpty().contains("HTTPS"), error.message)
            assertEquals(1, calls)
            assertEquals(1, stub.requests.size)
        } finally {
            stub.stop()
        }
    }

    @Test
    fun a_cross_origin_redirect_strips_authorization() {
        val second = RawStubServer(listOf(response(200, body = "{}")))
        val first = RawStubServer(
            listOf(response(307, location = "http://127.0.0.1:${second.port}/next"))
        )
        try {
            val headers = linkedMapOf(
                "Authorization" to "bearer fake-token",
                "Content-Type" to "application/json",
            )
            val reply = RawHttpClient.request(
                "POST",
                "http://127.0.0.1:${first.port}/start",
                headers,
                """{"x":1}""".toByteArray(Charsets.UTF_8),
            )

            assertEquals(200, reply.status)
            val firstText = String(first.requests.single(), Charsets.ISO_8859_1)
            assertTrue(firstText.contains("Authorization: bearer fake-token"), firstText)
            val secondText = String(second.requests.single(), Charsets.ISO_8859_1)
            assertFalse(
                secondText.contains("Authorization:", ignoreCase = true),
                "Authorization leaked to another origin: $secondText",
            )
            assertTrue(secondText.startsWith("POST /next "), secondText)
        } finally {
            first.stop()
            second.stop()
        }
    }

    @Test
    fun a_reply_larger_than_the_cap_is_refused_before_it_is_read() {
        val stub = RawStubServer(
            listOf(
                ("HTTP/1.1 200 OK\r\nContent-Length: ${RawHttpClient.MAX_REPLY_BYTES + 1}\r\n" +
                    "Connection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
            )
        )
        try {
            val error = assertThrows<EpicNetworkError> {
                RawHttpClient.request(
                    "GET",
                    "http://127.0.0.1:${stub.port}/large",
                    linkedMapOf(),
                    null,
                )
            }
            assertTrue(error.message.orEmpty().contains("too large"), error.message)
        } finally {
            stub.stop()
        }
    }
}
