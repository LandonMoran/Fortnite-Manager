package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

private const val A23_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val A23_PARTY = "aaaabbbbccccddddeeeeffff00001111"

private fun assertA23PartyReadFailed(body: String) {
    try {
        PartyStateParser.parseState(body)
        fail("a malformed party field was accepted: $body")
    } catch (e: PartyException) {
        assertEquals(PartyException.PARTY_READ_FAILED, e.speakable)
    }
}

class Audit23PartyStateTest {

    @Test
    fun non_string_party_id_is_malformed_not_no_party() {
        assertA23PartyReadFailed("""{"current":{"id":123}}""")
        assertA23PartyReadFailed("""{"current":{"id":null}}""")
    }

    @Test
    fun non_string_chat_conversation_id_is_malformed() {
        assertA23PartyReadFailed("""{"current":{"id":"$A23_PARTY","chat_conversation_id":123}}""")
        assertA23PartyReadFailed("""{"current":{"id":"$A23_PARTY","chat_conversation_id":null}}""")
    }

    @Test
    fun non_string_deployment_id_is_malformed() {
        assertA23PartyReadFailed(
            """{"current":{"id":"$A23_PARTY","members":[{"account_id":"$A23_ACCOUNT","connections":[{"id":"conn-1","deployment_id":123}]}]}}"""
        )
        assertA23PartyReadFailed(
            """{"current":{"id":"$A23_PARTY","members":[{"account_id":"$A23_ACCOUNT","connections":[{"id":"conn-1","deployment_id":null}]}]}}"""
        )
    }

    @Test
    fun missing_deployment_id_still_uses_the_fortnite_deployment() {
        val state = PartyStateParser.parseState(
            """{"current":{"id":"$A23_PARTY","members":[{"account_id":"$A23_ACCOUNT","connections":[{"id":"conn-1"}]}]}}"""
        )
        val connection = state.party!!.members.single().connections.single()
        assertEquals(EosPartyApi.FORTNITE_DEPLOYMENT_ID, connection.deploymentId)
        assertNull(state.party!!.members.single().displayName.ifBlank { null })
        assertFalse(state.party!!.memberIds.isEmpty())
    }

    @Test
    fun malformed_friend_groups_fail_the_read() {
        val summaries = listOf(
            """{"friends":[{"accountId":"friend-1","groups":"BLOCKED"}]}""",
            """{"friends":[{"accountId":"friend-1","groups":null}]}""",
            """{"friends":[{"accountId":"friend-1","groups":["FRIEND",123]}]}"""
        )
        for (summary in summaries) {
            val reader = Friends(
                transport = object : PartyTransport {
                    override fun send(request: PartyRequest) = PartyResponse(200, summary)
                },
                accessToken = { "eg1~test" },
                accountId = A23_ACCOUNT
            )
            assertTrue(reader.all().isEmpty())
            assertTrue("malformed groups must fail the read: $summary", reader.lastReadFailed)
        }
    }
}
