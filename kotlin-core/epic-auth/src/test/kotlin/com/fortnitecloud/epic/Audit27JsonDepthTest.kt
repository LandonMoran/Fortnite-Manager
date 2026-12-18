package com.fortnitecloud.epic

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Audit 27 item 9: deeply nested JSON fails normally instead of overflowing the stack. */
class Audit27JsonDepthTest {

    private val deep = "[".repeat(5000) + "]".repeat(5000)

    private fun response(status: String, body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + bytes
    }

    private fun exchange(body: String, status: String): Pair<Boolean, String> {
        val stub = RawStubServer(listOf(response(status, body)))
        try {
            val auth = EpicGamesAuth(baseUrl = "http://127.0.0.1:${stub.port}")
            return auth.exchangeCodeLogin("code")
        } finally {
            stub.stop()
        }
    }

    @Test
    fun deeply_nested_token_reply_is_not_read() {
        val (success, message) = exchange(deep, "200 OK")
        assertFalse(success)
        assertTrue(message.contains("could not read"), message)
    }

    @Test
    fun deeply_nested_error_reply_is_not_read() {
        val (success, message) = exchange(deep, "400 Bad Request")
        assertFalse(success)
        assertTrue(message.startsWith("Authentication failed"), message.take(80))
    }
}
