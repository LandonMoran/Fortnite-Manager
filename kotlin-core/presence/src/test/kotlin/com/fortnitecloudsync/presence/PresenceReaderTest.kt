package com.fortnitecloudsync.presence

import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceReaderTest {

    @Test
    fun theProvenAnswerIsSpokenAsFortyNinePlayers() {
        val rest = PresenceRest(ReplayTransport(PartyResponse(200, Fixtures.text("presence_now.json"))))
        val reader = PresenceReader(rest, ACCOUNT) { PRESENCE_TOKEN }

        val reading = reader.read()

        assertEquals(PresenceSource.REST, reading.source)
        assertEquals(49, reading.playersLeft)
        assertEquals("49 players left", reading.spoken)
        assertEquals("", reading.note)
    }

    @Test
    fun aRecordWithoutThePropSaysNothingAndInventsNothing() {
        val body = Fixtures.text("presence_now.json").replace("\"Event_PlayersAlive\":\"s49\",", "")
        val rest = PresenceRest(ReplayTransport(PartyResponse(200, body)))
        val reader = PresenceReader(rest, ACCOUNT) { PRESENCE_TOKEN }

        val reading = reader.read()

        assertEquals(PresenceSource.REST, reading.source)
        assertNull(reading.playersLeft)
        assertNull("no sentence, so TalkBack says no number", reading.spoken)
        assertEquals("the record has no players-left prop", reading.note)
    }

    @Test
    fun aRefusalGivesNoNumberAndKeepsTheStatusForTheLog() {
        val rest = PresenceRest(ReplayTransport(PartyResponse(403, "{}")))
        val reader = PresenceReader(rest, ACCOUNT) { PRESENCE_TOKEN }

        val reading = reader.read()

        assertEquals(PresenceSource.NONE, reading.source)
        assertNull(reading.playersLeft)
        assertNull(reading.spoken)
        assertTrue(reading.note.contains("403"))
    }

    /** Epic's own code is the reason the read failed, so 429 and 500 differ. */
    @Test
    fun aRefusalKeepsEpicsOwnCodeAsTheReason() {
        val rest = PresenceRest(ReplayTransport(PartyResponse(429, "{}")))
        val reader = PresenceReader(rest, ACCOUNT) { PRESENCE_TOKEN }

        val reading = reader.read()

        assertEquals("429", reading.reason)
        assertNotNull(reading.detail)
        assertTrue(reading.detail!!.contains("429"))
    }

    /**
     * A record with no number is a read that worked: the lobby and a finished
     * match look like this. It is never reported as a failed read.
     */
    @Test
    fun aRecordWithoutThePropIsAReadAndNotAFailure() {
        val body = Fixtures.text("presence_now.json").replace("\"Event_PlayersAlive\":\"s49\",", "")
        val rest = PresenceRest(ReplayTransport(PartyResponse(200, body)))
        val reader = PresenceReader(rest, ACCOUNT) { PRESENCE_TOKEN }

        val reading = reader.read()

        assertEquals(PresenceSource.REST, reading.source)
        assertNotNull(reading.record)
        assertNull("a good read carried a failure reason", reading.reason)
        assertNull("a good read carried a failure detail", reading.detail)
    }

    @Test
    fun aMissingSessionTokenSaysSoAndMakesNoCall() {
        val transport = ReplayTransport(PartyResponse(200, "[]"))
        val reader = PresenceReader(PresenceRest(transport), ACCOUNT) {
            throw PresenceException.noSignIn("read presence")
        }

        val reading = reader.read()

        assertEquals(PresenceSource.NONE, reading.source)
        assertNull(reading.spoken)
        assertTrue(transport.requests.isEmpty())
    }
}
