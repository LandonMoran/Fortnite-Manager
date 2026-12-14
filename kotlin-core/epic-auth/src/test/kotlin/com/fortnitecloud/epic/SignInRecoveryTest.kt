/**
 * The sign-in answers that used to be wrong or silent.
 *
 * A failed sign-in must not keep the account before it, a page that cannot be read must say so,
 * the link must name the client id it was given, and the two-try limit must really stop.
 */
package com.fortnitecloud.epic

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SignInRecoveryTest {
    private fun response(status: Int, body: String): ByteArray {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status X\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        return head.toByteArray(Charsets.ISO_8859_1) + bytes
    }

    @Test
    fun `a failed sign-in does not keep the old account`() {
        val stub = RawStubServer(
            listOf(response(400, """{"errorCode":"invalid_grant","errorMessage":"The code is not valid."}""")),
        )
        try {
            val auth = EpicGamesAuth(baseUrl = "http://127.0.0.1:${stub.port}")
            auth.restoreSession("old-access", "old-account", "old-refresh")

            val (success, message) = auth.exchangeCodeLogin("code")

            assertFalse(success, message)
            assertNull(auth.accessToken, "the old access token is gone")
            assertNull(auth.accountId, "the old account is gone")
            assertNull(auth.refreshToken, "the old refresh token is gone")
        } finally {
            stub.stop()
        }
    }

    @Test
    fun `a reply without an account keeps no account`() {
        val stub = RawStubServer(listOf(response(200, """{"refresh_token":"a-refresh-token"}""")))
        try {
            val auth = EpicGamesAuth(baseUrl = "http://127.0.0.1:${stub.port}")
            auth.restoreSession("old-access", "old-account", "old-refresh")

            val (success, message) = auth.exchangeCodeLogin("code")

            assertFalse(success, message)
            assertNull(auth.accountId, "the old account is gone")
            assertNull(auth.accessToken, "the old access token is gone")
            assertEquals("a-refresh-token", auth.refreshToken, "only this reply's token is kept")
        } finally {
            stub.stop()
        }
    }

    @Test
    fun `the sign-in link uses the client id it was given`() {
        val auth = EpicGamesAuth(clientIdValue = "anotherclientid")

        val url = auth.getAuthorizationUrl()

        assertTrue(url.contains("anotherclientid"), url)
        assertFalse(url.contains(EPIC_CLIENT_ID), "the link does not name the game's own client")
        assertEquals(AUTHORIZATION_URL, EpicGamesAuth().getAuthorizationUrl())
    }

    @Test
    fun `a page that cannot be read says what happened`() {
        val answer = EpicSigninBackend.pageError(
            "https://www.epicgames.com/id/api/redirect?code=a-sign-in-code",
        )
        val json = JsonParser.parseString(answer).asJsonObject

        assertFalse(json["ok"].asBoolean, "the answer is not a success")
        assertEquals("wait", json["action"].asString)
        assertEquals(PAGE_UNREADABLE, json["message"].asString)
        assertFalse(answer.contains("a-sign-in-code"), "the page's query is not repeated")
    }

    private fun read(url: String, text: String = "", source: String = "") =
        JsonParser.parseString(EpicSigninBackend.readPage(url, text, source)).asJsonObject

    @Test
    fun `the sign-in pages cannot spend the code page's read`() {
        EpicSigninBackend.reset()
        val login = "https://www.epicgames.com/id/login"
        val redirect = "https://www.epicgames.com/id/api/redirect"
        val codePage =
            "{\"authorizationCode\":\"CODE123\",\"redirectUrl\":null}"

        // The ask is one per page, so the sign-in pages never use up the code page's read.
        assertEquals("load", read(FNAUTH_URL)["action"].asString)
        assertEquals("wait", read(FNAUTH_URL)["action"].asString, "the ask is spent for this page")
        assertEquals("wait", read(login)["action"].asString, "the sign-in page waits")
        assertEquals("load", read(FNAUTH_URL)["action"].asString, "a sign-in page arms the ask again")

        val answer = read(redirect, codePage)
        assertEquals("code", answer["action"].asString, "the code page is always read")
        assertEquals("CODE123", answer["code"].asString)
    }
}
