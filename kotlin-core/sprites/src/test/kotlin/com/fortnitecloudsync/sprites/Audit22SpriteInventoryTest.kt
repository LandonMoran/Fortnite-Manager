package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

private const val A22_MODULE = "70329e8f-f377-4a73-90cf-76b7ace87a07"

class Audit22SpriteInventoryTest {

    private fun module(extra: String): String =
        """{"inventory":[{"moduleId":"$A22_MODULE","counts":{"Nox":1},$extra}]}"""

    @Test
    fun malformed_present_sprite_fields_fail_the_read() {
        assertNull(
            "a non-numeric dust count must fail",
            SpriteInventoryParser.parse(
                """{"inventory":[{"moduleId":"$A22_MODULE","counts":{"Currency_ExtractionPoints":"many"}}]}"""
            )
        )
        assertNull(
            "a malformed sprite metadata entry must fail",
            SpriteInventoryParser.parse(module(""""entitlementMetadata":{"Nox":123}"""))
        )
        assertNull(
            "a malformed attributes field must fail",
            SpriteInventoryParser.parse(
                module(""""entitlementMetadata":{"Nox":{"attributes":123}}""")
            )
        )
        assertNull(
            "a non-string starter relic must fail",
            SpriteInventoryParser.parse(module(""""metadata":{"StarterRelic":123}"""))
        )
    }
}

private class A22BlankTokenTransport : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse =
        PartyResponse(200, """{"access_token":"   ","expires_in":7200}""")
}

class Audit22SpriteTokenTest {

    @Test
    fun a_blank_access_token_is_refused() {
        val token = SpriteToken(transport = A22BlankTokenTransport(), newNonce = { "nonce" })
        try {
            token.mint("eg1~test")
            fail("expected a blank token to fail")
        } catch (e: SpriteException) {
            assertNull(token.accessToken)
        }
    }
}
