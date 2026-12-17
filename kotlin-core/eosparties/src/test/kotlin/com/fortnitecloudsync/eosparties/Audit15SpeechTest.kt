package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Test

private const val ME = "0123456789abcdef0123456789abcdef"

private class NeverReplies : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = throw java.io.IOException("no network")
}

/** Each party action has its own complete sentence for a missing sign-in or lost connection. */
class Audit15SpeechTest {

    @Test
    fun every_party_action_has_its_own_missing_sign_in_sentence() {
        val api = EosPartyApi(NeverReplies(), { null }, ME)
        val expected = mapOf(
            "reading your party" to "You are not signed in, so I cannot read your party.",
            "reading the party" to "You are not signed in, so I cannot read the party.",
            "the party invite" to "You are not signed in, so I cannot send the party invite.",
            "declining the party invite" to "You are not signed in, so I cannot decline the party invite.",
            "joining the party" to "You are not signed in, so I cannot join the party.",
            "staying in the party" to "You are not signed in, so I cannot stay in the party.",
            "removing the party member" to "You are not signed in, so I cannot remove the party member.",
            "promoting the party member" to "You are not signed in, so I cannot promote the party member.",
            "the request to join" to "You are not signed in, so I cannot send the request to join.",
            "declining the request to join" to
                "You are not signed in, so I cannot decline the request to join.",
        )
        for ((operation, sentence) in expected) {
            val error = try {
                api.raw("GET", "/test", null, operation)
                null
            } catch (e: PartyException) {
                e
            }
            assertEquals(operation, sentence, error?.speakable)
        }
    }

    @Test
    fun every_party_action_has_its_own_connection_sentence() {
        val api = EosPartyApi(NeverReplies(), { "test-token" }, ME)
        val expected = mapOf(
            "reading your party" to "The connection failed while reading your party. Check your connection.",
            "reading the party" to "The connection failed while reading the party. Check your connection.",
            "the party invite" to "The connection failed while sending the party invite. Check your connection.",
            "declining the party invite" to
                "The connection failed while declining the party invite. Check your connection.",
            "joining the party" to "The connection failed while joining the party. Check your connection.",
            "staying in the party" to "The connection failed while staying in the party. Check your connection.",
            "removing the party member" to
                "The connection failed while removing the party member. Check your connection.",
            "promoting the party member" to
                "The connection failed while promoting the party member. Check your connection.",
            "the request to join" to
                "The connection failed while sending the request to join. Check your connection.",
            "declining the request to join" to
                "The connection failed while declining the request to join. Check your connection.",
        )
        for ((operation, sentence) in expected) {
            val error = try {
                api.raw("GET", "/test", null, operation)
                null
            } catch (e: PartyException) {
                e
            }
            assertEquals(operation, sentence, error?.speakable)
        }
    }

    @Test
    fun the_live_party_read_uses_a_complete_connection_sentence() {
        val error = try {
            LegacyPartyRead(NeverReplies(), { "test-token" }, ME).state()
            null
        } catch (e: PartyException) {
            e
        }
        assertEquals(
            "The connection failed while reading your party. Check your connection.",
            error?.speakable,
        )
    }
}
