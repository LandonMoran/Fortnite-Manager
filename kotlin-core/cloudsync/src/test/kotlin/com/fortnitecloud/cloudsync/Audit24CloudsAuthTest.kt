package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Audit 24 item 8: blank tokens are not a session and the old expiry fallback must be positive. */
class Audit24CloudsAuthTest {

    private fun response(body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + bytes
    }

    private fun exchange(body: String): Pair<EpicGamesAuth, Pair<Boolean, String>> {
        val result: Pair<EpicGamesAuth, Pair<Boolean, String>> =
            StubServer(listOf(ScriptStep.Respond(response(body)))).use { server ->
                val auth = EpicGamesAuth(accountBaseUrl = "http://127.0.0.1:${server.port}")
                val answer = auth.exchangeCodeLogin("fake-code")
                auth to answer
            }
        return result
    }

    @Test
    fun whitespace_tokens_are_not_stored_or_accepted() {
        val (auth, answer) = exchange(
            """{"access_token":"   ","account_id":"account","refresh_token":"r","expires_in":3600}"""
        )
        assertFalse(answer.first)
        assertNull(auth.accessToken)
        assertEquals("account", auth.accountId)

        val (accountAuth, accountAnswer) = exchange(
            """{"access_token":"token","account_id":"   ","refresh_token":"r","expires_in":3600}"""
        )
        assertFalse(accountAnswer.first)
        assertNull(accountAuth.accountId)
    }

    @Test
    fun old_expiry_fallback_must_be_positive() {
        val (auth, answer) = exchange(
            """{"access_token":"t","account_id":"a","refresh_expires":0,"refresh_expires_in":-5}"""
        )
        assertEquals(true, answer.first)
        assertEquals(0L, auth.refreshExpiresInSeconds)

        val (okAuth, _) = exchange(
            """{"access_token":"t","account_id":"a","refresh_expires":0,"refresh_expires_in":3600}"""
        )
        assertEquals(3600L, okAuth.refreshExpiresInSeconds)
    }
}
