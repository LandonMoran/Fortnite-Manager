package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

private class A22BlankConnectTransport : PartyTransport {
    override fun send(request: PartyRequest): PartyResponse =
        PartyResponse(200, """{"access_token":"   ","expires_in":3599,"features":[]}""")
}

class Audit22ConnectTokenTest {

    @Test
    fun a_blank_access_token_is_refused() {
        val token = ConnectToken(
            transport = A22BlankConnectTransport(),
            clientId = "client",
            clientSecret = "secret"
        )
        try {
            token.validToken("eg1~test")
            fail("expected a blank token to fail")
        } catch (_: LockerException) {
            assertNull(token.accessToken)
        }
    }
}
