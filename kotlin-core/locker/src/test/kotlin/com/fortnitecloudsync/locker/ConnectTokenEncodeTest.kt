package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** No call is made here: only the body is read. */
private class UnusedTransport : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
}

/**
 * The Epic token is a form value. One `+`, `&` or `=` left as it stands splits
 * the body, and Epic then refuses a token that is perfectly good.
 */
class ConnectTokenEncodeTest {

    private val token = ConnectToken(
        transport = UnusedTransport(),
        clientId = "client",
        clientSecret = "secret"
    )

    @Test
    fun the_token_is_form_encoded_in_the_body() {
        val body = token.body("eg1~ab+cd/ef=gh&ij")
        assertTrue("a plus was left raw: $body", body.contains("ab%2Bcd"))
        assertTrue("a slash was left raw: $body", body.contains("%2Fef"))
        assertTrue("an equals was left raw: $body", body.contains("%3Dgh"))
        assertFalse("an ampersand was left raw: $body", body.contains("gh&ij"))
    }

    @Test
    fun a_plain_token_decodes_back_to_itself_and_the_field_order_is_kept() {
        val body = token.body("eg1~plain.token")
        assertTrue(body.startsWith("grant_type=external_auth&external_auth_type=epicgames_access_token"))
        val value = body.substringAfter("external_auth_token=").substringBefore("&deployment_id=")
        assertEquals("eg1~plain.token", java.net.URLDecoder.decode(value, "UTF-8"))
        assertTrue(body.endsWith("&nonce=_"))
    }
}
