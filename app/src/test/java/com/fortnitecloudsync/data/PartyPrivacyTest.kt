package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class ScriptedTransport(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val PARTY = "0aefa610574d4af3a7584b3cdd533182-60067245-default"
private const val TOKEN = "TOKEN"

private fun userDoc(role: String = "CAPTAIN") =
    """{"current":[{"id":"$PARTY","config":{"joinability":"OPEN"},""" +
        """"members":[{"account_id":"$ACCOUNT","role":"$role"}]}]}"""

private fun partyDoc(joinability: String, invite: String, role: String = "CAPTAIN") =
    """{"id":"$PARTY","config":{"type":"DEFAULT","joinability":"$joinability"},""" +
        """"members":[{"account_id":"$ACCOUNT","meta":{"urn:epic:cfg:invite-perm_s":"$invite"},""" +
        """"role":"$role"}],"revision":9}"""

class PartyPrivacyTest {

    private fun privacy(transport: EpicTransport) =
        PartyPrivacy({ TOKEN }, { ACCOUNT }, transport)

    @Test
    fun the_patch_body_is_exact_and_writes_both_settings_once() {
        val request = PartyPrivacy.patchRequest(
            PARTY, 9, TOKEN, Joinability.INVITE_ONLY, InvitePermission.LEADER
        )
        assertEquals("PATCH", request.method)
        assertEquals(
            """{"revision":9,"config":{"joinability":"INVITE_ONLY"},""" +
                """"meta":{"update":{"urn:epic:cfg:invite-perm_s":"Leader"},"delete":[]}}""",
            request.body
        )
    }

    @Test
    fun the_current_privacy_is_read_from_the_party() {
        val transport = ScriptedTransport(200 to userDoc(), 200 to partyDoc("INVITE_ONLY", "Leader"))
        val state = privacy(transport).read().getOrThrow()
        assertEquals(PARTY, state.partyId)
        assertEquals(9, state.revision)
        assertEquals(1, state.memberCount)
        assertTrue(state.isCaptain)
        assertEquals(Joinability.INVITE_ONLY, state.joinability)
        assertEquals(InvitePermission.LEADER, state.invitePermission)
        assertTrue(state.spoken.contains("only people you invite can join your party"))
        assertTrue(state.spoken.contains("Who can invite: only the leader."))
    }

    @Test
    fun a_member_who_is_not_the_leader_sends_nothing() {
        val transport = ScriptedTransport(200 to userDoc("MEMBER"), 200 to partyDoc("OPEN", "Anyone", "MEMBER"))
        val report = privacy(transport).set(Joinability.OPEN, InvitePermission.ANYONE)
        assertFalse(report.ok)
        assertEquals("Only the party leader can change the party privacy. Nothing was sent.", report.spoken)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun the_write_is_confirmed_by_the_read_back() {
        val transport = ScriptedTransport(
            200 to userDoc(),
            200 to partyDoc("OPEN", "Anyone"),
            204 to "",
            200 to partyDoc("INVITE_ONLY", "Leader")
        )
        val report = privacy(transport).set(Joinability.INVITE_ONLY, InvitePermission.LEADER)
        assertTrue(report.ok)
        assertTrue(report.spoken.startsWith("The party service kept both settings."))
        assertEquals(4, transport.requests.size)
        assertEquals("PATCH", transport.requests[2].method)
    }

    @Test
    fun a_change_the_service_did_not_keep_is_reported_as_failed() {
        val transport = ScriptedTransport(
            200 to userDoc(),
            200 to partyDoc("OPEN", "Anyone"),
            204 to "",
            200 to partyDoc("OPEN", "Anyone")
        )
        val report = privacy(transport).set(Joinability.CLOSED, InvitePermission.LEADER)
        assertFalse(report.ok)
        assertTrue(report.spoken.startsWith("The party service did not keep the change."))
    }

    @Test
    fun one_setting_sticking_and_the_other_not_is_said_plainly() {
        val transport = ScriptedTransport(
            200 to userDoc(),
            200 to partyDoc("OPEN", "Anyone"),
            204 to "",
            200 to partyDoc("INVITE_ONLY", "Anyone")
        )
        val report = privacy(transport).set(Joinability.INVITE_ONLY, InvitePermission.LEADER)
        assertFalse(report.ok)
        assertTrue(report.spoken.contains("the invite permission did not stick"))
    }

    @Test
    fun a_stale_revision_is_spoken_with_epics_reason() {
        val transport = ScriptedTransport(
            200 to userDoc(),
            200 to partyDoc("OPEN", "Anyone"),
            400 to """{"errorCode":"errors.com.epicgames.social.party.stale_revision","errorMessage":"Party revision is stale"}"""
        )
        val report = privacy(transport).set(Joinability.OPEN, InvitePermission.ANYONE)
        assertFalse(report.ok)
        assertTrue(report.spoken.contains("Party revision is stale"))
        assertTrue(report.spoken.contains("stale_revision"))
    }

    @Test
    fun the_party_revision_is_not_a_members_earlier_revision() {
        val party = """{"id":"$PARTY","config":{"joinability":"OPEN"},""" +
            """"members":[{"account_id":"$ACCOUNT","role":"CAPTAIN",""" +
            """"connections":[{"id":"V2:$ACCOUNT@prod","revision":3}],""" +
            """"revision":3}],"meta":{"urn:epic:cfg:invite-perm_s":"Anyone"},""" +
            """"revision":9}"""
        val transport = ScriptedTransport(200 to userDoc(), 200 to party)
        val state = privacy(transport).read().getOrThrow()
        assertEquals(9, state.revision)
    }

    @Test
    fun a_friend_who_is_leader_is_not_read_as_him() {
        // His id appears in a chat field before the members. The old read took the
        // role after that first mention, which was the friend's CAPTAIN.
        val party = """{"id":"$PARTY","chat_conversation_id":"$ACCOUNT",""" +
            """"config":{"joinability":"OPEN"},"members":[""" +
            """{"account_id":"friend-1","role":"CAPTAIN"},""" +
            """{"account_id":"$ACCOUNT","role":"MEMBER"}]}"""
        val transport = ScriptedTransport(200 to userDoc("MEMBER"), 200 to party)
        val state = privacy(transport).read().getOrThrow()
        assertFalse("a friend's role was read as his", state.isCaptain)
    }

    @Test
    fun his_own_captain_record_is_read_even_when_his_id_appears_earlier() {
        val party = """{"id":"$PARTY","chat_conversation_id":"$ACCOUNT",""" +
            """"config":{"joinability":"OPEN"},"members":[""" +
            """{"account_id":"friend-1","role":"MEMBER"},""" +
            """{"account_id":"$ACCOUNT","role":"CAPTAIN"}]}"""
        val transport = ScriptedTransport(200 to userDoc(), 200 to party)
        val state = privacy(transport).read().getOrThrow()
        assertTrue("his own CAPTAIN record was not read", state.isCaptain)
    }

    @Test
    fun no_party_is_reported_in_words() {
        val transport = ScriptedTransport(200 to """{"current":[]}""")
        val report = privacy(transport).set(Joinability.OPEN, InvitePermission.ANYONE)
        assertFalse(report.ok)
        assertTrue(report.spoken.contains("You are not in a party right now."))
    }
}
