package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.eosparties.PartyException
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
 * The silent renewal, in the shapes it really meets on the phone.
 *
 * The rules these tests pin:
 *
 * * a code works once, so a spent code is replaced by a new mint, never retried;
 * * a renewal that fails is tried again, and never asks him to sign in again;
 * * a party failure is the party's failure, and leaves the Epic sign-in alone.
 */

private const val ACCOUNT = "0123456789abcdef0123456789abcdef"
private const val DEVICE = "dev-abc-123"
private const val SECRET = "s3cr3t-xyz-987"
private const val OLD_EG1 = "eg1~old"
private const val NEW_EG1 = "eg1~new"

private const val DEVICE_GRANT =
    """{"access_token":"$ACCOUNT","refresh_token":"android-rt-1","account_id":"$ACCOUNT",""" +
        """"expires_in":7200,"refresh_expires_in":86400}"""

private const val CODE_ONE = """{"code":"code-one"}"""
private const val CODE_TWO = """{"code":"code-two"}"""

private const val TRADE_ONE = """{"access_token":"$NEW_EG1","expires_in":7200}"""

/** An Epic transport that answers in order and keeps every request. */
private class RenewalEpic(vararg answers: Pair<Int, String>) : EpicTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<EpicRequest>()

    override fun send(request: EpicRequest): EpicResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 500 to "" else queue.removeAt(0)
        return EpicResponse(answer.first, answer.second)
    }
}

/** The party half, answering what a test scripts. */
private class RenewalParty(vararg answers: Pair<Int, String>) : PartyTransport {
    private val queue = answers.toMutableList()
    val requests = mutableListOf<PartyRequest>()

    override fun send(request: PartyRequest): PartyResponse {
        requests.add(request)
        val answer = if (queue.isEmpty()) 403 to "" else queue.removeAt(0)
        return PartyResponse(answer.first, answer.second)
    }
}

private fun expiredTokens() = SavedTokens(
    accountId = ACCOUNT,
    epicAccessToken = OLD_EG1,
    epicRefreshToken = "old-refresh",
    epicExpiresAtMs = 1L,
    epicRefreshExpiresAtMs = Long.MAX_VALUE
)

private fun keeper(
    epic: EpicTransport,
    party: PartyTransport = RenewalParty(),
    tokens: SavedTokens = expiredTokens(),
    key: DeviceKeyStore? = MemoryDeviceKeyStore(DeviceKey(DEVICE, ACCOUNT, SECRET)),
    now: () -> Long = { 1_000_000L }
) = SessionKeeper(
    store = MemoryTokenStore(tokens),
    deviceKeyStore = key,
    epicTransport = epic,
    partyTransport = party,
    now = now,
    log = {}
)

class SessionRenewalTest {

    @Test
    fun aSpentCodeGetsANewMintAndNeverAsksForASignIn() {
        val epic = RenewalEpic(
            200 to DEVICE_GRANT,   // the key's Android token
            200 to CODE_ONE,       // the first code
            400 to """{"errorCode":"errors.com.epicgames.account.oauth.exchange_code_not_found"}""",
            200 to DEVICE_GRANT,    // the new mint
            200 to CODE_TWO,        // the second code
            200 to TRADE_ONE        // the trade that works
        )
        val session = keeper(epic)

        assertEquals(NEW_EG1, session.epicToken())
        assertNull("a spent code is not a sign-in failure", session.lastFailure)

        // Six calls: the key was used twice, and no code was sent twice.
        assertEquals(6, epic.requests.size)
        val codesSent = epic.requests.map { it.body.orEmpty() }
            .filter { it.startsWith("grant_type=exchange_code") }
        assertEquals(2, codesSent.size)
        assertTrue(codesSent[0].contains("code-one"))
        assertTrue(codesSent[1].contains("code-two"))
    }

    @Test
    fun aFailedRenewalSaysItWillTryAgainAndNeverSignIn() {
        val epic = RenewalEpic(500 to "")
        val session = keeper(epic, key = null)

        assertNull(session.epicToken())
        val line = session.lastFailure
        assertNotNull(line)
        assertFalse("no sign-in again for a renewal", line!!.contains("ign in again"))
        assertEquals(SessionKeeper.SIGN_IN_UNPROVED, line)
    }

    @Test
    fun aFailedRenewalIsTriedAgainWithTheDeviceKey() {
        var nowMs = 1_000_000L
        val epic = RenewalEpic(
            500 to "",             // the key does not answer
            500 to "",             // the refresh token does not answer
            200 to DEVICE_GRANT,   // one wait later, the key answers
            200 to CODE_TWO,
            200 to TRADE_ONE
        )
        val session = keeper(epic, now = { nowMs })

        assertNull(session.epicToken())
        assertNotNull(session.lastFailure)

        // After the wait the same call tries again, with the key, and succeeds.
        nowMs += SessionKeeper.RENEW_RETRY_AFTER_MS + 1
        assertEquals(NEW_EG1, session.epicToken())
        assertNull(session.lastFailure)
    }

    @Test
    fun aPartyFailureLeavesTheEpicSignInAlone() {
        val tokens = SavedTokens(
            accountId = ACCOUNT,
            epicAccessToken = OLD_EG1,
            epicRefreshToken = "old-refresh",
            epicExpiresAtMs = Long.MAX_VALUE,
            epicRefreshExpiresAtMs = Long.MAX_VALUE
        )
        val party = RenewalParty(403 to """{"errorCode":"errors.com.epicgames.common.authorization"}""")
        val session = keeper(RenewalEpic(), party = party, tokens = tokens)

        assertNull(session.partyToken())
        // The Epic token is good, so the sentence names the party, not the sign-in.
        assertEquals(SessionKeeper.PARTY_NOT_THE_SIGN_IN, session.partyFailure)

        // Quests, the profile, the locker and the shop use the Epic token, and it
        // is still good: the party failure did not clear it or close the session.
        assertEquals(OLD_EG1, session.epicToken())
        assertNull(session.lastFailure)
        assertTrue("the sign-in is still saved", session.hasSignIn())
    }
}
