package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TEST_EG1 = "eg1.test.token"

private fun answer(token: String) =
    """{"access_token":"$token","expires_in":3599,"features":["LockerService"]}"""

class ConnectTokenAccountTest {

    @Test
    fun a_token_minted_for_one_account_is_not_reused_for_another() {
        var calls = 0
        val transport = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse {
                calls += 1
                return PartyResponse(200, answer("connect-$calls"))
            }
        }
        val token = ConnectToken(transport, "client", "secret")
        assertEquals("connect-1", token.validToken(TEST_EG1, "account-a"))
        assertEquals("connect-1", token.validToken(TEST_EG1, "account-a"))
        assertEquals(1, calls)
        assertEquals("connect-2", token.validToken(TEST_EG1, "account-b"))
        assertEquals(2, calls)
    }

    @Test
    fun a_mint_that_finishes_after_clear_throws_and_stores_nothing() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        var calls = 0
        val transport = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse {
                calls += 1
                val number = calls
                if (number == 1) {
                    started.countDown()
                    release.await(2, TimeUnit.SECONDS)
                }
                return PartyResponse(200, answer("connect-$number"))
            }
        }
        val token = ConnectToken(transport, "client", "secret")
        var failure: LockerException? = null
        val worker = Thread {
            try {
                token.validToken(TEST_EG1, "account-a")
            } catch (e: LockerException) {
                failure = e
            }
        }
        worker.start()
        assertTrue(started.await(2, TimeUnit.SECONDS))
        token.clear()
        release.countDown()
        worker.join(2000)
        assertTrue("a mint invalidated by clear must not return a token", failure != null)
        assertTrue(failure!!.speakable.contains("not signed in"))
        assertNull("a token minted before clear survived", token.accessToken)
        assertEquals("connect-2", token.validToken(TEST_EG1, "account-b"))
    }

    @Test
    fun two_concurrent_mints_both_return_a_token_and_only_the_newest_is_stored() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        var calls = 0
        val transport = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse {
                calls += 1
                val number = calls
                if (number == 1) {
                    started.countDown()
                    release.await(2, TimeUnit.SECONDS)
                }
                return PartyResponse(200, answer("connect-$number"))
            }
        }
        val token = ConnectToken(transport, "client", "secret")
        var firstResult: String? = null
        var firstFailure: Throwable? = null
        val worker = Thread {
            try {
                firstResult = token.validToken(TEST_EG1, "account-a")
            } catch (t: Throwable) {
                firstFailure = t
            }
        }
        worker.start()
        assertTrue(started.await(2, TimeUnit.SECONDS))
        val second = token.validToken(TEST_EG1, "account-a")
        release.countDown()
        worker.join(2000)
        assertEquals("connect-2", second)
        assertNull("the older concurrent mint must not throw", firstFailure)
        assertEquals("the older mint still returns its own token", "connect-1", firstResult)
        assertEquals("only the newest mint is stored", "connect-2", token.accessToken)
        assertEquals("the stored newest token is reused", "connect-2", token.validToken(TEST_EG1, "account-a"))
        assertEquals(2, calls)
    }

    @Test
    fun a_cancelled_request_never_starts_or_stores() {
        var calls = 0
        val transport = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse {
                calls += 1
                return PartyResponse(200, answer("connect-$calls"))
            }
        }
        val token = ConnectToken(transport, "client", "secret")
        try {
            token.validToken(TEST_EG1, "account-a") { false }
            fail("expected a LockerException")
        } catch (e: LockerException) {
            assertTrue(e.speakable.contains("not signed in"))
        }
        assertEquals(0, calls)
        assertNull(token.accessToken)
    }
}
