package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Audit 21 S5: cloudsync EpicGamesAuth reads refresh_expires first with a positive check. */
class Audit21EpicAuthRefreshTest {

    private fun response(status: Int, body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status X\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + bytes
    }

    private fun loginBody(refreshFields: String): String =
        """{"access_token":"test-access","account_id":"test-account",""" +
            """"refresh_token":"test-refresh","expires_in":7200,$refreshFields}"""

    @Test
    fun refresh_expires_is_preferred_when_positive() {
        val body = loginBody(""""refresh_expires":28800,"refresh_expires_in":86400""")
        StubServer(listOf(ScriptStep.Respond(response(200, body)))).use { server ->
            val auth = EpicGamesAuth(accountBaseUrl = "http://127.0.0.1:${server.port}")

            val (success, _) = auth.exchangeCodeLogin("test-code")

            assertTrue(success)
            assertEquals(28800L, auth.refreshExpiresInSeconds)
        }
    }

    @Test
    fun a_null_or_zero_refresh_expires_falls_back_to_refresh_expires_in() {
        for (fields in listOf(
            """"refresh_expires":null,"refresh_expires_in":86400""",
            """"refresh_expires":0,"refresh_expires_in":86400"""
        )) {
            val body = loginBody(fields)
            StubServer(listOf(ScriptStep.Respond(response(200, body)))).use { server ->
                val auth = EpicGamesAuth(accountBaseUrl = "http://127.0.0.1:${server.port}")

                val (success, _) = auth.exchangeCodeLogin("test-code")

                assertTrue(success)
                assertEquals(86400L, auth.refreshExpiresInSeconds)
            }
        }
    }
}
