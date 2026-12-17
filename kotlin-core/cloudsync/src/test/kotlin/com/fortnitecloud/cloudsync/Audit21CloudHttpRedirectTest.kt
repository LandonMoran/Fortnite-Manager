package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Audit 21 item 12: redirect parsing and cross-scheme credentials. */
class Audit21CloudHttpRedirectTest {

    private fun response(status: Int, body: String, location: String? = null): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status X\r\nContent-Type: application/json\r\n" +
            (if (location != null) "Location: $location\r\n" else "") +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + bytes
    }

    private fun capturedHeaders(request: CapturedRequest): String =
        String(request.headers, Charsets.ISO_8859_1)

    @Test
    fun authorization_is_removed_when_the_scheme_changes() {
        StubServer(listOf(ScriptStep.Respond(response(200, "{}")))).use { target ->
            val location = "ftp://127.0.0.1:${target.port}/next"
            StubServer(listOf(ScriptStep.Respond(response(302, "", location)))).use { start ->
                val result = CloudHttpClient().get(
                    "http://127.0.0.1:${start.port}/start",
                    mapOf("Authorization" to "bearer test-token")
                )

                assertEquals(200, result.status)
                start.awaitRequests(1)
                target.awaitRequests(1)
                assertTrue(capturedHeaders(start.requests.single()).contains("Authorization:"))
                assertFalse(capturedHeaders(target.requests.single()).contains("Authorization:"))
            }
        }
    }

    @Test
    fun a_malformed_redirect_url_is_a_cloud_connection_error() {
        StubServer(listOf(ScriptStep.Respond(response(302, "", "http://[bad")))).use { server ->
            val error = assertThrows(CloudConnectionError::class.java) {
                CloudHttpClient().get(
                    "http://127.0.0.1:${server.port}/start",
                    mapOf("Authorization" to "bearer test-token")
                )
            }
            assertTrue(error.transient.not(), "a malformed redirect is not transient")
        }
    }
}
