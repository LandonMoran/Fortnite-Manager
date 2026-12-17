package com.fortnitecloudsync.shop

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class NeverReplies : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = throw java.io.IOException("no network")
}

/** Each shop action has its own complete sentence for a missing sign-in. */
class Audit15SpeechTest {

    @Test
    fun every_shop_action_has_its_own_missing_sign_in_sentence() {
        val api = ShopApi(NeverReplies(), { null }, "0123456789abcdef0123456789abcdef")
        val expected = mapOf(
            "reading the item shop" to "You are not signed in, so I cannot read the item shop.",
            "reading your purchases" to "You are not signed in, so I cannot read your purchases.",
            "buying that item" to "You are not signed in, so I cannot buy that item.",
            "refunding that purchase" to "You are not signed in, so I cannot refund that purchase.",
        )
        for ((operation, sentence) in expected) {
            val error = try {
                api.raw("GET", "https://example.invalid", null, operation)
                null
            } catch (e: ShopException) {
                e
            }
            assertTrue("$operation must send nothing", error is ShopNothingSent)
            assertEquals(operation, sentence, error?.speakable)
        }
    }
}
