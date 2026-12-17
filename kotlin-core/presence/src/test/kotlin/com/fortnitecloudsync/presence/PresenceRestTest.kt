package com.fortnitecloudsync.presence

import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresenceRestTest {

    private fun rest(transport: ReplayTransport) = PresenceRest(transport)

    @Test
    fun theReadIsTheRecordedShape() {
        val transport = ReplayTransport(PartyResponse(200, Fixtures.text("presence_now.json")))
        rest(transport).read(PRESENCE_TOKEN, ACCOUNT)

        assertEquals(Fixtures.text("rest_request.txt"), Fixtures.dump(transport.only()))
    }

    @Test
    fun theUrlAsksForBothCircles() {
        assertEquals(
            "https://presence-public-service-prod.ol.epicgames.com" +
                "/presence/api/v1/_/$ACCOUNT/presence?circle=self&circle=friends",
            PresenceRest(ReplayTransport(PartyResponse(200, "[]"))).url(ACCOUNT)
        )
    }

    @Test
    fun theProvenAnswerGivesFortyNinePlayers() {
        val transport = ReplayTransport(PartyResponse(200, Fixtures.text("presence_now.json")))
        val answer = rest(transport).read(PRESENCE_TOKEN, ACCOUNT)

        assertTrue(answer.isUsable)
        assertEquals(ACCOUNT, answer.record?.accountId)
        assertEquals(49, answer.record?.playersLeft)
        assertEquals("AthenaGameWithPlayers", answer.record?.richPresence)
        assertEquals(true, answer.record?.namespaceMatched)
    }

    @Test
    fun aFriendsNumberIsNeverRead() {
        // The fixture's friends circle says 12. The self circle says 49.
        val body = Fixtures.text("presence_now.json")
        val record = rest(ReplayTransport(PartyResponse(200, body))).selfRecord(body, ACCOUNT)

        assertEquals(49, record?.playersLeft)
    }

    @Test
    fun aNotFoundAnswerIsNotUsable() {
        val transport = ReplayTransport(PartyResponse(404, Fixtures.text("presence_not_found.json")))
        val answer = rest(transport).read(PRESENCE_TOKEN, ACCOUNT)

        assertFalse(answer.isUsable)
        assertEquals(404, answer.status)
        assertNull(answer.record)
    }

    @Test
    fun aLobbyRecordHasNoNumber() {
        val body = Fixtures.text("presence_now.json")
            .replace("\"Event_PlayersAlive\":\"s49\",", "")
            .replace("sAthenaGameWithPlayers", "sAthenaLobby")
            .replace("\"IsInZone\":\"btrue\"", "\"IsInZone\":\"bfalse\"")
        val record = rest(ReplayTransport(PartyResponse(200, body))).selfRecord(body, ACCOUNT)

        assertEquals("AthenaLobby", record?.richPresence)
        assertNull(record?.playersLeft)
    }

    @Test
    fun anotherGameHasNoFortniteNamespace() {
        val body = Fixtures.text("presence_now.json").replace(DEPLOYMENT, "a1b2c3d4e5f64789a0b1c2d3e4f56789")
        val record = rest(ReplayTransport(PartyResponse(200, body))).selfRecord(body, ACCOUNT)

        assertEquals(false, record?.namespaceMatched)
        assertNull(record?.playersLeft)
    }

    @Test
    fun anAnswerWithNoSelfCircleGivesNoRecord() {
        val body = """[{"presences":[{"accountId":"$ACCOUNT","perNs":[""" +
            """{"ns":"$DEPLOYMENT","props":{"Event_PlayersAlive":"i7"}}]}]}]"""
        val record = rest(ReplayTransport(PartyResponse(200, body))).selfRecord(body, ACCOUNT)

        assertNull("a circle without the self name was read", record)
    }

    @Test
    fun aFriendsCircleIsNeverReadAsHisOwnPresence() {
        val named = """[{"circle":"friends","presences":[""" +
            """{"accountId":"$ACCOUNT","perNs":[""" +
            """{"ns":"$DEPLOYMENT","props":{"Event_PlayersAlive":"i12"}}]}]}]"""
        val unnamed = """[{"circle":"friends","presences":[""" +
            """{"perNs":[""" +
            """{"ns":"$DEPLOYMENT","props":{"Event_PlayersAlive":"i12"}}]}]}]"""
        val subject = rest(ReplayTransport(PartyResponse(200, "[]")))

        assertNull("the friends circle was read as his", subject.selfRecord(named, ACCOUNT))
        assertNull("a single unnamed friend was taken as his", subject.selfRecord(unnamed, ACCOUNT))
    }

    @Test
    fun anEmptyAnswerHasNoRecord() {
        val record = rest(ReplayTransport(PartyResponse(200, "[]"))).selfRecord("[]", ACCOUNT)
        assertNull(record)
    }
    /** His own record is found by id, even when a friend's record comes first. */
    @Test
    fun aFriendsRecordFirstIsNeverReadAsHis() {
        val friend = "11112222333344445555666677778888"
        val body = """[{"circle":"self","presences":[""" +
            """{"accountId":"$friend","perNs":[""" +
            """{"ns":"$DEPLOYMENT","props":{"Event_PlayersAlive":"i12"}}]},""" +
            """{"accountId":"$ACCOUNT","perNs":[""" +
            """{"ns":"$DEPLOYMENT","props":{"Event_PlayersAlive":"i49"}}]}]}]"""
        val record = rest(ReplayTransport(PartyResponse(200, body))).selfRecord(body, ACCOUNT)

        assertEquals("a friend's count was read as his", 49, record?.playersLeft)
        assertEquals(ACCOUNT, record?.accountId)
    }

    /** A circle that names only a friend gives no number at all. */
    @Test
    fun aCircleThatNamesOnlyAFriendGivesNoNumber() {
        val friend = "11112222333344445555666677778888"
        val body = """[{"circle":"self","presences":[""" +
            """{"accountId":"$friend","perNs":[""" +
            """{"ns":"$DEPLOYMENT","props":{"Event_PlayersAlive":"i12"}}]}]}]"""
        val record = rest(ReplayTransport(PartyResponse(200, body))).selfRecord(body, ACCOUNT)

        assertNull("a friend's record was taken as his", record)
    }

    /** Two records with no id cannot be told apart, so neither is his. */
    @Test
    fun twoRecordsWithNoIdGiveNoNumber() {
        val body = """[{"circle":"self","presences":[""" +
            """{"perNs":[{"ns":"$DEPLOYMENT","props":{"Event_PlayersAlive":"i12"}}]},""" +
            """{"perNs":[{"ns":"$DEPLOYMENT","props":{"Event_PlayersAlive":"i49"}}]}]}]"""
        val record = rest(ReplayTransport(PartyResponse(200, body))).selfRecord(body, ACCOUNT)

        assertNull("a record was picked by position", record)
    }
}
