package com.fortnitecloudsync.presence

import org.junit.Assert.assertEquals
import org.junit.Test

/** Presence failures use complete sentences for each action. */
class Audit15SpeechTest {

    @Test
    fun missing_sign_in_sentences_are_complete() {
        assertEquals(
            "You are not signed in, so I cannot read your presence.",
            PresenceException.noSignIn("read presence").spoken,
        )
        assertEquals(
            "You are not signed in, so I cannot read your presence.",
            PresenceException.noSignIn("reading presence").spoken,
        )
        assertEquals(
            "You are not signed in, so I cannot read the exchange code.",
            PresenceException.noSignIn("reading the exchange code").spoken,
        )
        assertEquals(
            "You are not signed in, so I cannot get the presence token.",
            PresenceException.noSignIn("getting the presence token").spoken,
        )
    }

    @Test
    fun connection_sentences_are_complete() {
        assertEquals(
            "The connection failed while reading your presence. Check your connection.",
            PresenceException.connection("reading presence").spoken,
        )
        assertEquals(
            "The connection failed while reading the exchange code. Check your connection.",
            PresenceException.connection("reading the exchange code").spoken,
        )
        assertEquals(
            "The connection failed while getting the presence token. Check your connection.",
            PresenceException.connection("getting the presence token").spoken,
        )
    }

    @Test
    fun refusal_sentences_are_complete() {
        assertEquals(
            "Epic refused the presence read. Please sign in again.",
            PresenceException.refusal(401, "reading presence").spoken,
        )
        assertEquals(
            "Epic refused the exchange code read. Your account does not have permission for it.",
            PresenceException.refusal(403, "reading the exchange code").spoken,
        )
        assertEquals(
            "Epic had a problem with the presence token request. Try again in a moment.",
            PresenceException.refusal(500, "getting the presence token").spoken,
        )
    }
}
