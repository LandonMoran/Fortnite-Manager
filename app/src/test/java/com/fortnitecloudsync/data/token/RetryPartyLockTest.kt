package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"

private class NeverEpic : EpicTransport {
    override fun send(request: EpicRequest): EpicResponse = EpicResponse(200, "{}")
}

/** Holds the party mint in the network call until the test releases it. */
private class BlockedParty : PartyTransport {
    private val inside = CountDownLatch(1)
    private val release = CountDownLatch(1)
    override fun send(request: PartyRequest): PartyResponse {
        inside.countDown()
        release.await(5, TimeUnit.SECONDS)
        return PartyResponse(500, "{}")
    }
    fun awaitInside() = inside.await(5, TimeUnit.SECONDS)
    fun releaseNow() = release.countDown()
}

class RetryPartyLockTest {

    @Test
    fun retry_party_does_not_wait_for_a_mint_in_flight() {
        val store = MemoryTokenStore(
            SavedTokens(
                accountId = ACCOUNT,
                epicAccessToken = "eg1~test",
                epicRefreshToken = "rt-test",
                epicExpiresAtMs = 9_000_000_000_000L
            )
        )
        val party = BlockedParty()
        val keeper = SessionKeeper(
            store = store,
            epicTransport = NeverEpic(),
            partyTransport = party,
            now = { 1_000L },
            log = {}
        )

        val mint = Thread { keeper.partyToken() }
        mint.start()
        assertTrue("the mint did not reach the network", party.awaitInside())

        var retryDone = false
        val retry = Thread {
            keeper.retryParty()
            retryDone = true
        }
        retry.start()
        retry.join(1_000)
        assertTrue("retryParty waited for the network mint", retryDone)
        assertEquals("the main call must not wait", true, retryDone)

        party.releaseNow()
        mint.join(5_000)
    }
}
