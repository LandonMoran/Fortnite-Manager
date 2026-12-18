package com.fortnitecloud.epic

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Audit 23 item 14: blank tokens are not stored and the old expiry name must be positive. */
class Audit23EpicGamesAuthTest {

    private fun response(body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + bytes
    }

    private fun exchange(body: String): EpicGamesAuth {
        val stub = RawStubServer(listOf(response(body)))
        try {
            val auth = EpicGamesAuth(baseUrl = "http://127.0.0.1:${stub.port}")
            auth.exchangeCodeLogin("code")
            return auth
        } finally {
            stub.stop()
        }
    }

    @Test
    fun whitespace_access_token_is_not_stored_or_accepted() {
        val auth = exchange(
            """{"access_token":"   ","account_id":"account","refresh_token":"r","expires_in":3600}"""
        )
        assertNull(auth.accessToken)
        assertEquals("account", auth.accountId)
    }

    @Test
    fun whitespace_account_id_is_not_stored_or_accepted() {
        val auth = exchange(
            """{"access_token":"token","account_id":"   ","refresh_token":"r","expires_in":3600}"""
        )
        assertNull(auth.accountId)
        assertEquals("token", auth.accessToken)
    }

    @Test
    fun old_expiry_name_fallback_must_be_positive() {
        val ok = exchange(
            """{"access_token":"t","account_id":"a","refresh_expires":0,"refresh_expires_in":3600}"""
        )
        assertEquals(3600L, ok.refreshExpiresInSeconds)

        val negative = exchange(
            """{"access_token":"t","account_id":"a","refresh_expires":0,"refresh_expires_in":-5}"""
        )
        assertEquals(0L, negative.refreshExpiresInSeconds)

        val accepted = exchange(
            """{"access_token":"t","account_id":"a","refresh_expires_in":7200}"""
        )
        assertFalse(accepted.accessToken.isNullOrBlank())
        assertEquals(7200L, accepted.refreshExpiresInSeconds)
    }
}
