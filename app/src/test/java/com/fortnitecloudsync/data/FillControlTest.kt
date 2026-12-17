package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FillTransport(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val PARTY = "e5ebb42431c649b68887369cb5b3c3d4-60067245-default"
private const val TOKEN = "TOKEN"

/**
 * The real party record read on 2026-12-12: one party, one member (him, leader),
 * revision and fill as the read showed them. `joinability` is `OPEN`, the invite
 * permission is `Anyone`, and the fill key is `Default:PreferredPrivacy_s`.
 */
private fun partyReply(fill: String? = "Fill", revision: Int = 5, role: String = "CAPTAIN"): String {
    val fillLine = if (fill == null) "" else "\"Default:PreferredPrivacy_s\":\"$fill\","
    return "{\"current\":[{\"id\":\"$PARTY\"," +
        "\"config\":{\"type\":\"DEFAULT\",\"joinability\":\"OPEN\"," +
        "\"discoverability\":\"ALL\",\"sub_type\":\"default\",\"max_size\":16}," +
        "\"members\":[{\"account_id\":\"$ACCOUNT\",\"role\":\"$role\"," +
        "\"connections\":[{\"id\":\"V2:$ACCOUNT@prod\",\"revision\":3}]," +
        "\"revision\":3}]," +
        "\"meta\":{$fillLine" +
        "\"urn:epic:cfg:invite-perm_s\":\"Anyone\"," +
        "\"urn:epic:cfg:accepting-members_b\":\"true\"}," +
        "\"revision\":$revision}]}"
}

/** The same party, as the party-by-id route answers it. */
private fun partyById(fill: String?, revision: Int, role: String = "CAPTAIN"): String {
    val fillLine = if (fill == null) "" else "\"Default:PreferredPrivacy_s\":\"$fill\","
    return "{\"id\":\"$PARTY\"," +
        "\"config\":{\"type\":\"DEFAULT\",\"joinability\":\"OPEN\"}," +
        "\"members\":[{\"account_id\":\"$ACCOUNT\",\"role\":\"$role\"," +
        "\"connections\":[{\"id\":\"V2:$ACCOUNT@prod\",\"revision\":3}]," +
        "\"revision\":3}]," +
        "\"meta\":{$fillLine" +
        "\"urn:epic:cfg:invite-perm_s\":\"Anyone\"," +
        "\"urn:epic:cfg:accepting-members_b\":\"true\"}," +
        "\"revision\":$revision}"
}

class FillControlTest {

    @Test
    fun the_leader_is_read_from_his_own_record_not_the_first_mention() {
        // His id appears in a chat field before the members. The old read took the
        // role after that first mention, which was the friend's CAPTAIN.
        val party = "{\"id\":\"$PARTY\",\"chat_conversation_id\":\"$ACCOUNT\"," +
            "\"members\":[{\"account_id\":\"friend-1\",\"role\":\"CAPTAIN\"}," +
            "{\"account_id\":\"$ACCOUNT\",\"role\":\"MEMBER\"}]}"
        assertFalse(PartyFill.isCaptain(party, ACCOUNT))
    }

    @Test
    fun his_own_captain_record_is_read_even_when_his_id_appears_earlier() {
        val party = "{\"id\":\"$PARTY\",\"chat_conversation_id\":\"$ACCOUNT\"," +
            "\"members\":[{\"account_id\":\"friend-1\",\"role\":\"MEMBER\"}," +
            "{\"account_id\":\"$ACCOUNT\",\"role\":\"CAPTAIN\"}]}"
        assertTrue(PartyFill.isCaptain(party, ACCOUNT))
    }

    private fun fill(transport: EpicTransport) =
        PartyFill({ TOKEN }, { ACCOUNT }, transport)

    @Test
    fun the_fill_patch_is_the_proved_body_for_no_fill() {
        val request = PartyFill.patchRequest(PARTY, 5, TOKEN, Fill.OFF)
        assertEquals("PATCH", request.method)
        assertEquals(
            "https://party-service-prod.ol.epicgames.com/party/api/v1/Fortnite/parties/$PARTY",
            request.url
        )
        assertEquals(
            """{"revision":5,"meta":{"update":{"Default:PreferredPrivacy_s":"NoFill"},"delete":[]}}""",
            request.body
        )
        assertEquals(
            listOf(
                "Authorization" to "bearer TOKEN",
                "Content-Type" to "application/json",
                "User-Agent" to "python-requests/2.34.2",
                "Accept" to "*/*",
                "Accept-Encoding" to "gzip, deflate",
                "Connection" to "keep-alive"
            ),
            request.headers
        )
    }

    @Test
    fun the_fill_patch_for_fill_uses_the_same_body_with_fill() {
        val request = PartyFill.patchRequest(PARTY, 7, TOKEN, Fill.ON)
        assertEquals(
            """{"revision":7,"meta":{"update":{"Default:PreferredPrivacy_s":"Fill"},"delete":[]}}""",
            request.body
        )
    }

    @Test
    fun the_party_revision_is_not_a_members_earlier_revision() {
        assertEquals(5, PartyFill.revisionIn(partyReply("Fill", 5)))
        assertEquals(5, PartyFill.revisionIn(partyById("Fill", 5)))
        assertEquals(5, PartyFill.stateOf(PARTY, partyReply("Fill", 5), ACCOUNT).revision)
        assertEquals(5, PartyFill.stateOf(PARTY, partyById("Fill", 5), ACCOUNT).revision)
    }

    @Test
    fun the_real_party_read_says_fill_on_at_revision_five() {
        val transport = FillTransport(200 to partyReply(), 200 to partyById("Fill", 5))
        val state = fill(transport).read().getOrThrow()
        assertEquals(PARTY, state.partyId)
        assertEquals(5, state.revision)
        assertTrue(state.isCaptain)
        assertEquals(Fill.ON, state.fill)
        assertEquals("Fill is on for your party.", state.spoken)
    }

    @Test
    fun no_fill_is_written_and_the_read_back_shows_revision_six() {
        val transport = FillTransport(
            200 to partyReply("Fill", 5),
            200 to partyById("Fill", 5),
            204 to "",
            200 to partyById("NoFill", 6)
        )
        val report = fill(transport).set(Fill.OFF)
        assertTrue(report.ok)
        assertEquals("The party kept no fill.", report.spoken)
        assertEquals(4, transport.requests.size)
        val patch = transport.requests[2]
        assertEquals("PATCH", patch.method)
        assertEquals(
            """{"revision":5,"meta":{"update":{"Default:PreferredPrivacy_s":"NoFill"},"delete":[]}}""",
            patch.body
        )
        assertTrue(report.detail.contains("revision 5 -> 6"))
        assertTrue(report.detail.contains("fill=NoFill"))
    }

    @Test
    fun fill_is_written_back_and_the_read_back_shows_revision_seven() {
        val transport = FillTransport(
            200 to partyReply("NoFill", 6),
            200 to partyById("NoFill", 6),
            204 to "",
            200 to partyById("Fill", 7)
        )
        val report = fill(transport).set(Fill.ON)
        assertTrue(report.ok)
        assertEquals("The party kept fill on.", report.spoken)
        assertEquals(
            """{"revision":6,"meta":{"update":{"Default:PreferredPrivacy_s":"Fill"},"delete":[]}}""",
            transport.requests[2].body
        )
        assertTrue(report.detail.contains("revision 6 -> 7"))
        assertTrue(report.detail.contains("fill=Fill"))
    }

    @Test
    fun a_party_without_the_key_says_fill_is_not_known() {
        val transport = FillTransport(
            200 to partyReply(null, 5),
            200 to partyById(null, 5)
        )
        val state = fill(transport).read().getOrThrow()
        assertNull(state.fill)
        assertEquals("The party does not say whether fill is on.", state.spoken)
    }

    @Test
    fun a_party_that_drops_the_key_is_not_confirmed() {
        val transport = FillTransport(
            200 to partyReply("Fill", 5),
            200 to partyById("Fill", 5),
            204 to "",
            200 to partyById(null, 6)
        )
        val report = fill(transport).set(Fill.OFF)
        assertFalse(report.ok)
        assertTrue(report.spoken.contains("did not keep a fill setting"))
    }

    @Test
    fun a_read_back_that_disagrees_is_reported_as_not_changed() {
        val transport = FillTransport(
            200 to partyReply("Fill", 5),
            200 to partyById("Fill", 5),
            204 to "",
            200 to partyById("Fill", 6)
        )
        val report = fill(transport).set(Fill.OFF)
        assertFalse(report.ok)
        assertEquals("Fill did not change. The party still says fill on.", report.spoken)
    }

    @Test
    fun a_member_who_is_not_the_leader_sends_nothing() {
        val transport = FillTransport(
            200 to partyReply("Fill", 5, role = "MEMBER"),
            200 to partyById("Fill", 5, role = "MEMBER")
        )
        val report = fill(transport).set(Fill.OFF)
        assertFalse(report.ok)
        assertEquals("Only the party leader can change fill. Nothing was sent.", report.spoken)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun a_stale_revision_is_spoken_with_epics_reason() {
        val transport = FillTransport(
            200 to partyReply("Fill", 5),
            200 to partyById("Fill", 5),
            400 to """{"errorCode":"errors.com.epicgames.social.party.stale_revision",""" +
                """"errorMessage":"Party revision is stale"}"""
        )
        val report = fill(transport).set(Fill.OFF)
        assertFalse(report.ok)
        assertTrue(report.spoken.contains("Party revision is stale"))
        assertTrue(report.spoken.contains("stale_revision"))
        assertEquals(3, transport.requests.size)
    }

    @Test
    fun no_party_sends_nothing() {
        val transport = FillTransport(200 to """{"current":[]}""")
        val report = fill(transport).set(Fill.OFF)
        assertFalse(report.ok)
        assertTrue(report.spoken.contains("You are not in a party right now."))
        assertTrue(report.spoken.endsWith("Nothing was sent."))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun no_token_sends_nothing() {
        val transport = FillTransport()
        val report = PartyFill({ null }, { ACCOUNT }, transport).set(Fill.OFF)
        assertFalse(report.ok)
        assertEquals(
            "Not signed in to Epic, so nothing was sent. Sign in to Epic first.",
            report.spoken
        )
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun a_failed_read_back_is_not_confirmed() {
        val transport = FillTransport(
            200 to partyReply("Fill", 5),
            200 to partyById("Fill", 5),
            204 to "",
            500 to ""
        )
        val report = fill(transport).set(Fill.OFF)
        assertFalse(report.ok)
        assertTrue(report.spoken.contains("could not be read back"))
        assertTrue(report.spoken.contains("not confirmed"))
    }

    @Test
    fun the_athena_key_is_never_read_or_written() {
        val transport = FillTransport(
            200 to partyReply("Fill", 5),
            200 to partyById("Fill", 5),
            204 to "",
            200 to partyById("NoFill", 6)
        )
        val report = fill(transport).set(Fill.OFF)
        assertTrue(report.ok)
        transport.requests.forEach { request ->
            assertFalse(request.body.orEmpty().contains("AthenaSquadFill_b"))
            assertFalse(request.url.contains("AthenaSquadFill_b"))
        }
        assertFalse(report.spoken.contains("MatchFill"))
        assertFalse(report.spoken.contains("PreferredPrivacy"))
        assertFalse(report.spoken.contains("/Fortnite.com"))
    }
}
