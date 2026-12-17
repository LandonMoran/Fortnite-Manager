package com.fortnitecloudsync.data.token

import com.fortnitecloudsync.data.EpicRequest
import com.fortnitecloudsync.data.EpicResponse
import com.fortnitecloudsync.data.EpicTransport
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Test

private class Audit21RenewEpic : EpicTransport {
    override fun send(request: EpicRequest): EpicResponse = when {
        request.url.endsWith("/oauth/exchange") -> EpicResponse(200, """{"code":"code-1"}""")
        request.url.endsWith("/oauth/token") && request.body.orEmpty().contains("exchange_code") ->
            EpicResponse(200, """{"access_token":"eg1~renewed","expires_in":7200}""")
        request.url.endsWith("/oauth/token") ->
            EpicResponse(200, """{"access_token":"android-bearer","refresh_token":"android-rt","expires_in":7200}""")
        else -> EpicResponse(500, "")
    }
}

private class Audit21QuietParty : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse = PartyResponse(200, "{}")
}

private class Audit21FailingWriteStore(initial: SavedTokens) : TokenStore {
    private var held: SavedTokens? = initial
    override fun read(): SavedTokens? = held
    override fun write(tokens: SavedTokens) {
        throw java.io.IOException("the token store could not be written")
    }
}

/** Audit 21 item 18: a store write failure still returns the valid renewed token. */
class Audit21DeviceKeyWriteFailureTest {

    private val account = "0123456789abcdef0123456789abcdef"
    private val device = "dev-fake-1"
    private val secret = "secret-fake-1"
    private val clock = 1_700_000_000_000L

    @Test
    fun a_failed_store_write_keeps_the_renewed_token_and_its_sentence() {
        val store = Audit21FailingWriteStore(
            SavedTokens(
                accountId = account,
                epicAccessToken = "eg1~old",
                epicRefreshToken = "rt-old",
                epicExpiresAtMs = clock - 1,
                epicRefreshExpiresAtMs = clock + 3_600_000L
            )
        )
        val keys = MemoryDeviceKeyStore(DeviceKey(device, account, secret))
        val lines = mutableListOf<String>()
        val keeper = SessionKeeper(
            store = store,
            deviceKeyStore = keys,
            epicTransport = Audit21RenewEpic(),
            partyTransport = Audit21QuietParty(),
            now = { clock },
            log = { lines.add(it) }
        )

        assertEquals("eg1~renewed", keeper.epicToken())
        assertEquals(SessionKeeper.DEVICE_KEY_LINE, keeper.takeDeviceKeySentence())
        assertEquals(true, lines.any { it.contains("Epic sent a new eg1 token.") })
    }
}
