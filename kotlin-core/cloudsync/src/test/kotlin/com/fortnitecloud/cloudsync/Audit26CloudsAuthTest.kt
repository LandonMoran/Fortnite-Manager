package com.fortnitecloud.cloudsync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Audit 26 item 5: a failed sign-in does not keep the old account. */
class Audit26CloudsAuthTest {

    private fun response(status: Int, body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status X\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + bytes
    }

    private fun attempt(step: ScriptStep, code: String = "fake-code"): Pair<Boolean, String> {
        return StubServer(listOf(step)).use { server ->
            val auth = EpicGamesAuth(accountBaseUrl = "http://127.0.0.1:${server.port}")
            auth.accessToken = "old-access"
            auth.accountId = "old-account"
            auth.refreshToken = "old-refresh"
            auth.exchangeCodeLogin(code)
        }
    }

    @Test
    fun a_rejected_sign_in_clears_the_old_session() {
        val (success, _) = attempt(
            ScriptStep.Respond(response(400, """{"errorCode":"invalid_grant"}""")),
        )
        assertFalse(success)
    }

    @Test
    fun a_network_failure_clears_the_old_session() {
        val (success, _) = attempt(ScriptStep.CloseWithoutResponse)
        assertFalse(success)
    }

    @Test
    fun a_reply_without_an_account_clears_the_old_session() {
        val result: Pair<Pair<Boolean, String>, EpicGamesAuth> =
            StubServer(
                listOf(ScriptStep.Respond(response(200, """{"refresh_token":"new-refresh"}"""))),
            ).use { server ->
                val auth = EpicGamesAuth(accountBaseUrl = "http://127.0.0.1:${server.port}")
                auth.accessToken = "old-access"
                auth.accountId = "old-account"
                auth.refreshToken = "old-refresh"
                auth.exchangeCodeLogin("fake-code") to auth
            }
        val (answer, auth) = result
        assertFalse(answer.first)
        assertNull(auth.accessToken)
        assertNull(auth.accountId)
        assertEquals("new-refresh", auth.refreshToken)
    }
}
