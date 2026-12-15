package com.fortnitecloud.epic

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.util.Base64

/**
 * Replays Python's own sign-in HTTP calls and compares the bytes.
 *
 * `tools/generate_fixtures.py` ran the real `fortnite_cloud_sync_backend.EpicGamesAuth` against
 * a raw socket server and stored each request byte for byte. This test starts the same kind of
 * server, runs the Kotlin port, and asserts that the method, path, query, header lines and
 * order, and body bytes are identical. It also compares the result and the token fields.
 */
class EpicHttpReplayTest {
    @TestFactory
    fun `sign-in requests and answers match Python byte for byte`(): List<DynamicTest> =
        Fixtures.cases("http_cases.json").map { case ->
            DynamicTest.dynamicTest(case.get("name").asString) { check(case) }
        }

    private fun check(case: com.google.gson.JsonObject) {
        val responses = Fixtures.array(case.get("responses_b64"))?.map {
            Base64.getDecoder().decode(it.asString)
        } ?: emptyList()
        val expectedRequests = Fixtures.array(case.get("requests_b64"))?.map {
            String(Base64.getDecoder().decode(it.asString), Charsets.ISO_8859_1)
        } ?: emptyList()

        val kind = case.get("kind").asString
        val initial = case.getAsJsonObject("initial")
        val stub = if (responses.isEmpty()) null else RawStubServer(responses)
        try {
            // The port is only known after the server is bound.
            val auth = if (stub == null) EpicGamesAuth() else EpicGamesAuth(baseUrl = "http://127.0.0.1:${stub.port}")
            auth.restoreSession(
                accessToken = Fixtures.string(initial.get("access")),
                accountId = Fixtures.string(initial.get("account")),
                refreshToken = Fixtures.string(initial.get("refresh")),
            )
            when (kind) {
                "exchange" -> {
                    val code = case.get("code").asString
                    val (success, message) = auth.exchangeCodeLogin(code)
                    val expected = case.getAsJsonArray("result")
                    assertEquals(expected[0].asBoolean, success, "${case.get("name").asString}: success ($message)")
                    if (case.get("exact_message").asBoolean) {
                        assertEquals(expected[1].asString, message, "${case.get("name").asString}: message")
                    } else {
                        assertTrue(
                            message.startsWith("The sign-in request failed: "),
                            "${case.get("name").asString}: network failure, was $message",
                        )
                    }
                }
                "verify" -> {
                    assertEquals(case.get("result").asBoolean, auth.verifyToken(), "${case.get("name").asString}: result")
                }
                "clear" -> {
                    auth.clearSession()
                    assertNull(auth.accessToken)
                    assertNull(auth.accountId)
                    assertNull(auth.refreshToken)
                }
            }

            if (stub != null) {
                assertEquals(expectedRequests.size, stub.requests.size, "${case.get("name").asString}: request count")
                for ((index, expected) in expectedRequests.withIndex()) {
                    assertEquals(expected, stub.normalized(stub.requests[index]), "${case.get("name").asString}: request $index")
                }
            } else {
                assertEquals(0, expectedRequests.size, "${case.get("name").asString}: no request was expected")
            }

            val tokens = case.getAsJsonObject("tokens")
            assertEquals(Fixtures.string(tokens.get("access")), auth.accessToken, "${case.get("name").asString}: access token")
            assertEquals(Fixtures.string(tokens.get("account")), auth.accountId, "${case.get("name").asString}: account id")
            assertEquals(Fixtures.string(tokens.get("refresh")), auth.refreshToken, "${case.get("name").asString}: refresh token")
        } finally {
            stub?.stop()
        }
    }
}
