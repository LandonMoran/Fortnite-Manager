package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import org.junit.Assert.assertEquals
import org.junit.Test

private class Audit21Epic(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()

    override fun send(request: EpicRequest): EpicResponse {
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

/** Audit 21 S5: the renewal reads refresh_expires first when it is positive. */
class Audit21SessionKeeperTest {

    private val account = "0123456789abcdef0123456789abcdef"
    private val clock = 1_700_000_000_000L

    private fun keeper(epic: EpicTransport): SessionKeeper {
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = account,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-old",
                epicExpiresAtMs = clock - 1,
                epicRefreshExpiresAtMs = clock + 1_000L
            )
        )
        return SessionKeeper(
            store = store,
            epicTransport = epic,
            partyTransport = object : com.fortnitecloudsync.eosparties.PartyTransport {
                override fun send(request: com.fortnitecloudsync.eosparties.PartyRequest) =
                    com.fortnitecloudsync.eosparties.PartyResponse(200, "{}")
            },
            now = { clock }
        )
    }

    @Test
    fun refresh_expires_is_preferred_over_refresh_expires_in() {
        val body = """{"access_token":"eg1~new","refresh_token":"rt-new",""" +
            """"expires_in":7200,"refresh_expires":28800,"refresh_expires_in":86400}"""
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = account,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-old",
                epicExpiresAtMs = clock - 1,
                epicRefreshExpiresAtMs = clock + 1_000L
            )
        )
        val epic = Audit21Epic(200 to body)
        val keeper = SessionKeeper(
            store = store,
            epicTransport = epic,
            partyTransport = object : com.fortnitecloudsync.eosparties.PartyTransport {
                override fun send(request: com.fortnitecloudsync.eosparties.PartyRequest) =
                    com.fortnitecloudsync.eosparties.PartyResponse(200, "{}")
            },
            now = { clock }
        )

        assertEquals("eg1~new", keeper.epicToken())
        assertEquals(clock + 28_800_000L, store.read()!!.epicRefreshExpiresAtMs)
    }

    @Test
    fun a_blank_renewal_reply_does_not_use_an_empty_token_or_overwrite_the_saved_refresh_token() {
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = account,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-old",
                epicExpiresAtMs = clock - 1,
                epicRefreshExpiresAtMs = clock + 1_000L
            )
        )
        val epic = Audit21Epic(
            200 to """{"access_token":"","refresh_token":"","expires_in":7200,""" +
                """"refresh_expires":0,"refresh_expires_in":0}"""
        )
        val keeper = SessionKeeper(
            store = store,
            epicTransport = epic,
            partyTransport = object : com.fortnitecloudsync.eosparties.PartyTransport {
                override fun send(request: com.fortnitecloudsync.eosparties.PartyRequest) =
                    com.fortnitecloudsync.eosparties.PartyResponse(200, "{}")
            },
            now = { clock }
        )

        assertEquals(null, keeper.epicToken())
        assertEquals("rt-old", store.read()!!.epicRefreshToken)
        assertEquals("eg1~old", store.read()!!.epicAccessToken)
    }

    @Test
    fun a_non_positive_old_expiry_does_not_overwrite_the_saved_expiry() {
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = account,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-old",
                epicExpiresAtMs = clock - 1,
                epicRefreshExpiresAtMs = clock + 1_000L
            )
        )
        val epic = Audit21Epic(
            200 to """{"access_token":"eg1~new","refresh_token":"   ",""" +
                """"expires_in":7200,"refresh_expires":0,"refresh_expires_in":-5}"""
        )
        val keeper = SessionKeeper(
            store = store,
            epicTransport = epic,
            partyTransport = object : com.fortnitecloudsync.eosparties.PartyTransport {
                override fun send(request: com.fortnitecloudsync.eosparties.PartyRequest) =
                    com.fortnitecloudsync.eosparties.PartyResponse(200, "{}")
            },
            now = { clock }
        )

        assertEquals("eg1~new", keeper.epicToken())
        assertEquals("rt-old", store.read()!!.epicRefreshToken)
        assertEquals(clock + 1_000L, store.read()!!.epicRefreshExpiresAtMs)
    }

    @Test
    fun refresh_expires_zero_falls_back_to_refresh_expires_in() {
        val body = """{"access_token":"eg1~new","refresh_token":"rt-new",""" +
            """"expires_in":7200,"refresh_expires":0,"refresh_expires_in":86400}"""
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = account,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-old",
                epicExpiresAtMs = clock - 1,
                epicRefreshExpiresAtMs = clock + 1_000L
            )
        )
        val epic = Audit21Epic(200 to body)
        val keeper = SessionKeeper(
            store = store,
            epicTransport = epic,
            partyTransport = object : com.fortnitecloudsync.eosparties.PartyTransport {
                override fun send(request: com.fortnitecloudsync.eosparties.PartyRequest) =
                    com.fortnitecloudsync.eosparties.PartyResponse(200, "{}")
            },
            now = { clock }
        )

        assertEquals("eg1~new", keeper.epicToken())
        assertEquals(clock + 86_400_000L, store.read()!!.epicRefreshExpiresAtMs)
    }
}
