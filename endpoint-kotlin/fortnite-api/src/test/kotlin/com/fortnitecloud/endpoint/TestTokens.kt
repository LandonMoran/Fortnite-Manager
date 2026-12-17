package com.fortnitecloud.endpoint

import com.google.gson.JsonObject
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.Deflater

/** Builds test tokens in the same shape as Epic `eg1` tokens. */
object TestTokens {

    fun jwt(permissions: List<String> = listOf("social:party")): String {
        val payload = JsonObject().apply {
            addProperty("sub", "account-1")
            addProperty("iss", "epicgames")
            addProperty("p", encodePermissions(permissions))
        }
        val encoded = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(payload.toString().toByteArray(StandardCharsets.UTF_8))
        return "eyJhbGciOiJIUzI1NiJ9.$encoded.signature-part"
    }

    /** zlib-compresses a permission list and returns base64url text, as Epic does. */
    fun encodePermissions(permissions: List<String>): String {
        val text = permissions.joinToString("\n")
        val deflater = Deflater()
        val output = ByteArrayOutputStream()
        try {
            deflater.setInput(text.toByteArray(StandardCharsets.UTF_8))
            deflater.finish()
            val buffer = ByteArray(4096)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                output.write(buffer, 0, count)
            }
        } finally {
            deflater.end()
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(output.toByteArray())
    }

    /** A token endpoint response body. */
    fun tokenResponse(
        accessToken: String,
        refreshToken: String,
        expiresIn: Long = 3600,
        refreshExpiresIn: Long = 86400,
        accountId: String? = "account-1",
        displayName: String? = "Blind Player",
    ): String = JsonObject().apply {
        addProperty("access_token", accessToken)
        addProperty("expires_in", expiresIn)
        addProperty("token_type", "bearer")
        addProperty("refresh_token", refreshToken)
        addProperty("refresh_expires", refreshExpiresIn)
        accountId?.let { addProperty("account_id", it) }
        displayName?.let { addProperty("displayName", it) }
        addProperty("app", "fortnite")
    }.toString()
}
