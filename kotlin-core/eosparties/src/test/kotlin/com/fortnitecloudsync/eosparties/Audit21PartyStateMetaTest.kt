package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

private const val A21_ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val A21_PARTY = "aaaabbbbccccddddeeeeffff00001111"

private fun assertMetaReadFailed(body: String) {
    try {
        PartyStateParser.parseState(body)
        fail("a malformed meta was accepted: $body")
    } catch (e: PartyException) {
        assertEquals(PartyException.PARTY_READ_FAILED, e.speakable)
    }
}

class Audit21PartyStateMetaTest {

    @Test
    fun presentNonObjectMetaFailsTheWholeRead() {
        val bodies = listOf(
            """{"current":{"id":"$A21_PARTY","meta":"bad"}}""",
            """{"current":{"id":"$A21_PARTY","meta":123}}""",
            """{"current":{"id":"$A21_PARTY","meta":null}}""",
            """{"current":{"id":"$A21_PARTY","members":[
               {"account_id":"$A21_ACCOUNT","meta":"bad"}]}}""",
            """{"current":{"id":"$A21_PARTY","members":[
               {"account_id":"$A21_ACCOUNT","meta":123}]}}""",
            """{"current":{"id":"$A21_PARTY","members":[
               {"account_id":"$A21_ACCOUNT","meta":null}]}}""",
            """{"current":{"id":"$A21_PARTY","members":[{"account_id":"$A21_ACCOUNT",
               "connections":[{"id":"conn-1","meta":"bad"}]}]}}""",
            """{"current":{"id":"$A21_PARTY","members":[{"account_id":"$A21_ACCOUNT",
               "connections":[{"id":"conn-1","meta":123}]}]}}""",
            """{"invites":[{"party_id":"$A21_PARTY","sent_by":"$A21_ACCOUNT","meta":"bad"}]}""",
            """{"invites":[{"party_id":"$A21_PARTY","sent_by":"$A21_ACCOUNT","meta":123}]}""",
            """{"invites":[{"party_id":"$A21_PARTY","sent_by":"$A21_ACCOUNT","meta":null}]}"""
        )
        for (body in bodies) assertMetaReadFailed(body)
    }

    @Test
    fun missingMetaAndObjectMetaStillRead() {
        val state = PartyStateParser.parseState(
            """{"current":{"id":"$A21_PARTY","party_lead":"$A21_ACCOUNT","members":[
               {"account_id":"$A21_ACCOUNT","connections":[
                 {"id":"conn-1","meta":{"game":"fn"}}]}]},
               "invites":[{"party_id":"$A21_PARTY","sent_by":"$A21_ACCOUNT"}],
               "join_requests":[{"requester_id":"$A21_ACCOUNT"}]}"""
        )
        assertEquals(A21_PARTY, state.party?.id)
        assertEquals("fn", state.party?.members?.single()?.connections?.single()?.meta?.get("game"))
    }
}
