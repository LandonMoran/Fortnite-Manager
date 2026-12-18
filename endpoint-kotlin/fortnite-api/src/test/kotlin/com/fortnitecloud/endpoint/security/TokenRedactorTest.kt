package com.fortnitecloud.endpoint.security

import com.fortnitecloud.endpoint.TestTokens
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TokenRedactorTest {

    @Test
    fun `redacts bearer tokens, JWTs, form fields and JSON fields`() {
        val token = TestTokens.jwt()
        val text = buildString {
            append("Authorization: Bearer $token; ")
            append("access_token=$token&refresh_token=refresh-secret&code=one-time-code; ")
            append("""{"access_token":"$token","refresh_token":"refresh-secret"}""")
        }

        val redacted = TokenRedactor.redact(text)

        assertFalse(redacted.contains(token))
        assertFalse(redacted.contains("refresh-secret"))
        assertFalse(redacted.contains("one-time-code"))
        assertTrue(redacted.contains("<redacted>"))
        assertTrue(redacted.contains("Bearer <redacted>"))
    }

    @Test
    fun `redacts 32 hex account ids in URLs`() {
        val id = "0123456789abcdef0123456789abcdef"
        val text = "GET https://fortnite-public-service-prod11.ol.epicgames.com/fortnite/api/cloudstorage/user/$id/ClientSettings.sav"

        val redacted = TokenRedactor.redact(text)

        assertFalse(redacted.contains(id))
        assertTrue(redacted.contains("<redacted>"))
        assertTrue(redacted.endsWith("/ClientSettings.sav"))
    }

    @Test
    fun `redacts a bare eg1 token without a bearer prefix`() {
        val token = "eg1~secret-token-value-1234567890"
        val text = "The server said invalid token $token here."

        val redacted = TokenRedactor.redact(text)

        assertFalse(redacted.contains("secret-token-value"))
        assertTrue(redacted.contains("<redacted>"))
    }

    @Test
    fun `plain text stays unchanged`() {
        val text = "The party revision is 7 and the member count is 2."
        assertTrue(TokenRedactor.redact(text) == text)
    }
}
