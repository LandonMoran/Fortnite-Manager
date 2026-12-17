package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Test

private const val TEST_ME = "0123456789abcdef0123456789abcdef"

private class NeverReplies : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = throw java.io.IOException("no network")
}

/** Each locker action has its own complete sentence for a missing sign-in. */
class Audit15SpeechTest {

    @Test
    fun every_locker_action_has_its_own_missing_sign_in_sentence() {
        val api = LockerApi(NeverReplies(), { null }, TEST_ME)
        val expected = mapOf(
            "reading your locker" to "You are not signed in, so I cannot read your locker.",
            "reading your presets" to "You are not signed in, so I cannot read your presets.",
            "saving your locker" to "You are not signed in, so I cannot save your locker.",
            "reading what you own" to "You are not signed in, so I cannot read what you own.",
        )
        for ((operation, sentence) in expected) {
            val error = try {
                api.raw("GET", LockerApi.ITEMS, null, operation)
                null
            } catch (e: LockerException) {
                e
            }
            assertEquals(operation, sentence, error?.speakable)
        }
    }

    @Test
    fun the_profile_actions_have_complete_sentences() {
        val missing = AthenaProfile(NeverReplies(), { null }, TEST_ME)
        val missingItems = try {
            missing.items()
            null
        } catch (e: LockerException) {
            e
        }
        assertEquals(
            "You are not signed in, so I cannot read your items.",
            missingItems?.speakable,
        )
        val missingWrite = try {
            missing.unarchive(listOf("guid-one"))
            null
        } catch (e: LockerException) {
            e
        }
        assertEquals(
            "You are not signed in, so I cannot unarchive that item.",
            missingWrite?.speakable,
        )

        val offline = AthenaProfile(NeverReplies(), { "test-token" }, TEST_ME)
        val offlineWrite = try {
            offline.unarchive(listOf("guid-one"))
            null
        } catch (e: LockerException) {
            e
        }
        assertEquals(
            "I could not reach the item service to unarchive that item. Check your connection.",
            offlineWrite?.speakable,
        )
    }
}
