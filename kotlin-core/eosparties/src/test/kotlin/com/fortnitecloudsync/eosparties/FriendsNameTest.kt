package com.fortnitecloudsync.eosparties

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Fake ids only. They are not real accounts.
private const val ME = "0123456789abcdef0123456789abcdef"
private const val ONE = "fedcba9876543210fedcba9876543210"
private const val TWO = "11112222333344445555666677778888"

/** The summary as the live service answers it: an account id and nothing else. */
private const val NO_NAMES = """
{"friends":[
 {"accountId":"$ONE","created":"2024-01-01T00:00:00.000Z","favorite":false,"groups":["FRIEND"]},
 {"accountId":"$TWO","created":"2024-01-02T00:00:00.000Z","favorite":false,"groups":["FRIEND"]}
]}
"""

/** The account service answer: one row per account id, with the name. */
private const val ACCOUNTS = """
[{"id":"$ONE","displayName":"Sam","name":"Sam","externalAuths":{}},
 {"id":"$TWO","displayName":"Alexa","name":"Alexa","externalAuths":{}}]
"""

private class Script(vararg answers: PartyResponse) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        return if (queue.isEmpty()) PartyResponse(200, "{}") else queue.removeAt(0)
    }
}

private fun reader(transport: PartyTransport, token: String? = "test-token"): Friends = Friends(
    transport = transport,
    accessToken = { token },
    accountId = ME,
    newCorrelationId = { "correlation-id-for-test" }
)

/**
 * Names. The live friends answers carry the account id only, so every row was
 * said as a player with no name. The name is read from the account service.
 */
class FriendsNameTest {

    @Test
    fun a_friend_list_with_no_names_is_given_the_names_from_the_account_service() {
        val transport = Script(PartyResponse(200, NO_NAMES), PartyResponse(200, ACCOUNTS))
        val list = reader(transport).all()

        assertEquals(listOf("Sam", "Alexa"), list.map { it.displayName })
        assertEquals(2, transport.requests.size)
        val lookup = transport.requests[1]
        assertEquals("GET", lookup.method)
        assertEquals(
            "https://account-public-service-prod03.ol.epicgames.com/account/api/public/account" +
                "?accountId=$ONE&accountId=$TWO",
            lookup.url
        )
        assertEquals("Bearer test-token", lookup.headers["Authorization"])
    }

    @Test
    fun a_name_read_that_fails_leaves_the_friend_listed_and_does_not_fail_the_list() {
        val transport = Script(PartyResponse(200, NO_NAMES), PartyResponse(500, "{}"))
        val friends = reader(transport)
        val list = friends.all()

        assertEquals(2, list.size)
        assertEquals(listOf("", ""), list.map { it.displayName })
        // The friends read itself worked, so the tab does not say it failed.
        assertTrue(!friends.lastReadFailed)
    }

    @Test
    fun a_list_that_already_has_names_makes_no_second_call() {
        val named = """
        {"friends":[{"accountId":"$ONE","displayName":"Sam","groups":["FRIEND"]}]}
        """
        val transport = Script(PartyResponse(200, named))
        val list = reader(transport).all()

        assertEquals(listOf("Sam"), list.map { it.displayName })
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun a_name_read_that_is_not_a_list_is_ignored_and_the_row_stays_unnamed() {
        val transport = Script(PartyResponse(200, NO_NAMES), PartyResponse(200, "{\"error\":\"no\"}"))
        val list = reader(transport).all()

        assertEquals(2, list.size)
        assertEquals(listOf("", ""), list.map { it.displayName })
    }
}
