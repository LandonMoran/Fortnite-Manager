package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** A reply over the cap stops with one plain sentence, not a whole huge body. */
class CloudReplyLimitTest {

    @Test
    fun `a reply over the cap fails with one plain sentence`() {
        val body = "x".repeat(64)
        val response = (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Type: text/plain\r\n" +
                "Content-Length: ${body.length}\r\n\r\n" +
                body
            ).toByteArray(Charsets.ISO_8859_1)
        StubServer(listOf(ScriptStep.Respond(response))).use { server ->
            val error = assertThrows<CloudConnectionError> {
                CloudHttpClient(maxReplyBytes = 16).get(
                    "http://127.0.0.1:${server.port}/fortnite/api/cloudstorage/user/test",
                    emptyMap(),
                )
            }
            assertEquals(REPLY_TOO_LARGE, error.message)
        }
    }

    @Test
    fun `a chunked reply over the cap fails with the same sentence`() {
        val chunk = "y".repeat(32)
        val response = (
            "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "20\r\n$chunk\r\n0\r\n\r\n"
            ).toByteArray(Charsets.ISO_8859_1)
        StubServer(listOf(ScriptStep.Respond(response))).use { server ->
            val error = assertThrows<CloudConnectionError> {
                CloudHttpClient(maxReplyBytes = 16).get(
                    "http://127.0.0.1:${server.port}/fortnite/api/cloudstorage/user/test",
                    emptyMap(),
                )
            }
            assertEquals(REPLY_TOO_LARGE, error.message)
        }
    }

    @Test
    fun `a negative content length is a bad header and not a crash`() {
        val response = (
            "HTTP/1.1 200 OK\r\n" +
                "Content-Length: -1\r\n\r\n"
            ).toByteArray(Charsets.ISO_8859_1)
        StubServer(listOf(ScriptStep.Respond(response))).use { server ->
            val error = assertThrows<CloudConnectionError> {
                CloudHttpClient().get(
                    "http://127.0.0.1:${server.port}/fortnite/api/cloudstorage/user/test",
                    emptyMap(),
                )
            }
            assertEquals("Bad Content-Length: -1", error.message)
            assertFalse(error.transient)
        }
    }

    @Test
    fun `a negative chunk size is a bad header and not a crash`() {
        val response = (
            "HTTP/1.1 200 OK\r\n" +
                "Transfer-Encoding: chunked\r\n\r\n" +
                "-1\r\n"
            ).toByteArray(Charsets.ISO_8859_1)
        StubServer(listOf(ScriptStep.Respond(response))).use { server ->
            val error = assertThrows<CloudConnectionError> {
                CloudHttpClient().get(
                    "http://127.0.0.1:${server.port}/fortnite/api/cloudstorage/user/test",
                    emptyMap(),
                )
            }
            assertEquals("Bad chunk size: -1", error.message)
            assertFalse(error.transient)
        }
    }
}
