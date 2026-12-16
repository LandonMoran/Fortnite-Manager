package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.SignInWords
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The profile read, in the shapes it really meets.
 *
 * The URL, the bearer and the words are checked here: a 401 is Epic refusing the
 * token, and it must say so instead of blaming the connection.
 */
private const val ME = "0123456789abcdef0123456789abcdef"

private const val PROFILE =
    """{"profileChanges":[{"profile":{"items":{},"stats":{"attributes":{}}}}]}"""

private class AnsweringParty(private val status: Int, private val body: String) : PartyTransport {
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return PartyResponse(status, body)
    }
}

private class DeadParty : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = throw java.io.IOException("no route to host")
}

class AthenaRefusalTest {

    @Test
    fun a_valid_token_returns_a_profile_from_the_proved_route() {
        val transport = AnsweringParty(200, PROFILE)
        val answer = AthenaQuery.answer(transport, "eg1~token", ME)

        assertNotNull(answer.progress)
        assertFalse(answer.refused)
        assertEquals(
            "https://fortnite-public-service-prod11.ol.epicgames.com" +
                "/fortnite/api/game/v2/profile/$ME/client/QueryProfile?profileId=athena&rvn=-1",
            transport.requests.single().url
        )
        assertEquals("Bearer eg1~token", transport.requests.single().headers["Authorization"])
    }

    @Test
    fun a_401_on_the_profile_read_says_epic_refused() {
        val answer = AthenaQuery.answer(AnsweringParty(401, """{"errorMessage":"Unauthorized"}"""), "eg1~t", ME)

        assertTrue(answer.refused)
        assertNull(answer.progress)
        assertEquals(SignInWords.REFUSED, SignInWords.profileFailure(answer.refused, answer.unreadable))
    }

    @Test
    fun a_403_on_the_profile_read_is_forbidden_not_a_sign_in_problem() {
        val answer = AthenaQuery.answer(AnsweringParty(403, ""), "eg1~t", ME)

        assertFalse(answer.refused)
        assertTrue(answer.forbidden)
        assertEquals(
            SignInWords.PROFILE_FORBIDDEN,
            SignInWords.profileFailure(
                refused = answer.refused,
                unreadable = answer.unreadable,
                forbidden = answer.forbidden
            )
        )
    }

    @Test
    fun no_answer_is_not_a_refusal() {
        val answer = AthenaQuery.answer(DeadParty(), "eg1~t", ME)

        assertFalse(answer.refused)
        assertNull(answer.progress)
        assertEquals(
            SignInWords.PROFILE_NO_ANSWER,
            SignInWords.profileFailure(answer.refused, answer.unreadable)
        )
    }

    @Test
    fun a_body_that_is_not_a_profile_says_so() {
        val answer = AthenaQuery.answer(AnsweringParty(200, "{}"), "eg1~t", ME)

        assertNull(answer.progress)
        assertTrue(answer.unreadable)
        assertEquals(SignInWords.UNREADABLE, SignInWords.profileFailure(answer.refused, answer.unreadable))
    }
}
