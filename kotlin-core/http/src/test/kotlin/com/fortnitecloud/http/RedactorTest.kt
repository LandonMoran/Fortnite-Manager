package com.fortnitecloud.http

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RedactorTest {

    @Test
    fun tokens_device_keys_and_account_ids_are_masked() {
        val account = "0123456789abcdef0123456789abcdef"
        val device = "a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6"
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signature"
        val text = """
            Authorization: Bearer $jwt
            Authorization: basic ZWM2ODRiOGM2ODdmNDc5ZmFkZWEzY2IyYWQ4M2Y1YzY6ZTFmMzFjMjExZjI4NDEzMTg2MjYyZDM3YTEzZmM4NGQ=
            eg1~opaque-token-value
            {"access_token":"$account","device_id":"$device","refresh_token":"refresh-secret-value"}
            account_id=$account&device_id=$device
            /fortnite/api/cloudstorage/user/$account
        """.trimIndent()

        val safe = Redactor.redact(text)

        for (secret in listOf(account, device, jwt, "opaque-token-value", "refresh-secret-value")) {
            assertFalse(safe.contains(secret), "$secret leaked in: $safe")
        }
        assertTrue(safe.contains("<redacted>"), "nothing was masked: $safe")
        assertEquals("The call to Epic failed.", Redactor.redact("The call to Epic failed."))
    }
}
