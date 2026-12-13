package com.fortnitecloudsync.service

import com.fortnitecloudsync.data.ConnectionLine
import com.fortnitecloudsync.eosparties.PartyException
import com.fortnitecloudsync.eosparties.PartyState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The connection line and the party link the foreground service publishes.
 *
 * The line is only "connected" after a real answer. Anything else, including a
 * line that was never set, is "not connected".
 */
class ConnectionLineTest {

    @Test
    fun theTwoLinesAreTheAgreedWords() {
        assertEquals("Connection, connected.", ConnectionLine.CONNECTED)
        assertEquals("Connection, not connected.", ConnectionLine.NOT_CONNECTED)
    }

    @Test
    fun aRealAnswerIsTheOnlyThingThatSaysConnected() {
        ConnectionLine.notConnected()
        assertEquals("Connection, not connected.", ConnectionLine.sentence())

        ConnectionLine.connected()
        assertEquals("Connection, connected.", ConnectionLine.sentence())

        ConnectionLine.notConnected()
        assertEquals("Connection, not connected.", ConnectionLine.sentence())
    }

    @Test
    fun thePartyLinkSaysOneTrueSentenceOnAFailure() {
        PartyLink.clear()
        PartyLink.fail(PartyException.PARTY_UNAVAILABLE)
        assertEquals(PartyException.PARTY_UNAVAILABLE, PartyLink.failure.value)
        assertEquals("The party service is not answering. Friends and quests still work.",
            PartyLink.failure.value)

        PartyLink.publish(PartyState.NONE)
        assertEquals("", PartyLink.failure.value)
        assertTrue(PartyLink.updatedAtMs.value > 0L)
    }
}
