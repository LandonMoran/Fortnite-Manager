package com.fortnitecloud.endpoint.auth

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

class Audit23SessionStoreTest {

    @TempDir
    lateinit var tempDir: Path

    private fun writeSession(accountId: String, accessToken: String, refreshToken: String) {
        val text = """
            {
              "version": 1,
              "account_id": "$accountId",
              "display_name": "Player",
              "access_token": "$accessToken",
              "refresh_token": "$refreshToken",
              "access_token_expires_at": "2026-01-01T01:00:00Z",
              "refresh_token_expires_at": "2026-01-02T00:00:00Z"
            }
        """.trimIndent()
        Files.writeString(tempDir.resolve("session.json"), text)
    }

    @Test
    fun `blank account id is rejected`() {
        writeSession("   ", "access-1", "refresh-1")
        val store = SessionStore(tempDir.resolve("session.json"))
        assertThrows(IOException::class.java) { store.load() }
    }

    @Test
    fun `blank access token is rejected`() {
        writeSession("account-1", "  ", "refresh-1")
        val store = SessionStore(tempDir.resolve("session.json"))
        assertThrows(IOException::class.java) { store.load() }
    }

    @Test
    fun `blank refresh token is rejected`() {
        writeSession("account-1", "access-1", "")
        val store = SessionStore(tempDir.resolve("session.json"))
        assertThrows(IOException::class.java) { store.load() }
    }
}
