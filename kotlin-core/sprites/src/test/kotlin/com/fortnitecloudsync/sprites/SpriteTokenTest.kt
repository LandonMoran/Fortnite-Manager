package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SpriteTokenTest {

    private val nonce = "3f6a1d0e-1b7c-4a4e-9d2f-0c5b8e7a6d41"

    private val request get() = answers(anyUrl(PartyResponse(200, TOKEN_ANSWER))).let { transport ->
        SpriteToken(transport = transport, newNonce = { nonce }).mint("eg1~abc")
        transport.requests.single()
    }

    @Test
    fun the_token_call_is_the_proved_external_auth_grant() {
        assertEquals("POST", request.method)
        assertEquals("https://api.epicgames.dev/auth/v1/oauth/token", request.url)
        assertEquals(
            "grant_type=external_auth" +
                "&external_auth_type=epicgames_access_token" +
                "&external_auth_token=eg1~abc" +
                "&deployment_id=62a9473a2dca46b29ccf17577fcf42d7" +
                "&nonce=$nonce",
            request.body
        )
    }

    @Test
    fun the_nonce_is_a_random_uuid_and_never_a_timestamp() {
        val transport = answers(anyUrl(PartyResponse(200, TOKEN_ANSWER)))
        SpriteToken(transport = transport).mint("eg1~abc")
        val sent = transport.requests.single().body.orEmpty().substringAfter("&nonce=")
        assertTrue(
            "the nonce is a uuid: $sent",
            Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
                .matches(sent)
        )
        // A number here is what the service refused on the phone.
        assertTrue("the nonce is not a timestamp", sent.toLongOrNull() == null)
    }

    @Test
    fun the_token_call_carries_the_pc_game_client() {
        val basic = Base64.getEncoder().encodeToString(
            (
                "ec684b8c687f479fadea3cb2ad83f5c6:" +
                    "e1f31c211f28413186262d37a13fc84d"
                ).toByteArray(Charsets.UTF_8)
        )
        assertEquals("Basic $basic", request.headers["Authorization"])
        assertEquals("application/x-www-form-urlencoded", request.headers["Content-Type"])
        assertEquals(EpicUserAgent.VALUE, request.headers["User-Agent"])
    }

    @Test
    fun an_eg1_token_is_url_encoded_in_the_body() {
        val body = SpriteToken(answers()).body("eg1~a+b/c=d&e", nonce)
        assertTrue(body, body.contains("&external_auth_token=eg1~a%2Bb%2Fc%3Dd%26e&"))
        assertEquals(nonce, body.substringAfter("&nonce="))
    }

    @Test
    fun the_token_is_kept_until_a_minute_before_it_expires() {
        val transport = answers(anyUrl(PartyResponse(200, TOKEN_ANSWER)))
        val token = SpriteToken(transport = transport, newNonce = { nonce })
        assertEquals("eos-token", token.valid("eg1~abc"))
        assertEquals("eos-token", token.valid("eg1~abc"))
        assertEquals(1, transport.requests.size)
    }

    @Test
    fun a_token_minted_for_one_account_is_not_reused_for_another() {
        var calls = 0
        val transport = object : PartyTransport {
            override fun send(request: PartyRequest): PartyResponse {
                calls += 1
                return PartyResponse(
                    200,
                    "{\"access_token\":\"eos-$calls\",\"expires_in\":7200}"
                )
            }
        }
        val token = SpriteToken(transport = transport, newNonce = { nonce })
        assertEquals("eos-1", token.valid("eg1~a", "account-a"))
        assertEquals("eos-1", token.valid("eg1~a", "account-a"))
        assertEquals(1, calls)
        assertEquals("eos-2", token.valid("eg1~b", "account-b"))
        assertEquals(2, calls)
    }

    @Test
    fun a_mint_that_finishes_after_clear_does_not_store_its_token() {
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
                return PartyResponse(
                    200,
                    "{\"access_token\":\"eos-$number\",\"expires_in\":7200}"
                )
            }
        }
        val token = SpriteToken(transport = transport, newNonce = { nonce })
        var failure: SpriteException? = null
        val worker = Thread {
            try {
                token.mint("eg1~a", "account-a")
            } catch (e: SpriteException) {
                failure = e
            }
        }
        worker.start()
        assertTrue(started.await(2, TimeUnit.SECONDS))
        token.clear()
        release.countDown()
        worker.join(2000)
        assertEquals("a mint invalidated by clear must not return a token", SpritesText.NOT_SIGNED_IN, failure?.spoken)
        assertNull("a token minted before clear survived", token.accessToken)
        assertEquals("eos-2", token.valid("eg1~b", "account-b"))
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
                return PartyResponse(
                    200,
                    "{\"access_token\":\"eos-$number\",\"expires_in\":7200}"
                )
            }
        }
        val token = SpriteToken(transport = transport, newNonce = { nonce })
        var firstResult: String? = null
        var firstFailure: Throwable? = null
        val worker = Thread {
            try {
                firstResult = token.valid("eg1~a", "account-a")
            } catch (t: Throwable) {
                firstFailure = t
            }
        }
        worker.start()
        assertTrue(started.await(2, TimeUnit.SECONDS))
        val second = token.valid("eg1~a", "account-a")
        release.countDown()
        worker.join(2000)
        assertEquals("eos-2", second)
        assertNull("the older concurrent mint must not throw", firstFailure)
        assertEquals("the older mint still returns its own token", "eos-1", firstResult)
        assertEquals("only the newest mint is stored", "eos-2", token.accessToken)
        assertEquals("the stored newest token is reused", "eos-2", token.valid("eg1~a", "account-a"))
        assertEquals(2, calls)
    }

    @Test
    fun a_mint_whose_read_was_cancelled_throws_and_stores_nothing() {
        val transport = answers(anyUrl(PartyResponse(200, TOKEN_ANSWER)))
        val token = SpriteToken(transport = transport, newNonce = { nonce })
        try {
            token.mint("eg1~a", "account-a") { false }
            fail("expected a SpriteException")
        } catch (e: SpriteException) {
            assertEquals(SpritesText.NOT_SIGNED_IN, e.spoken)
        }
        assertNull(token.accessToken)
        assertTrue("no request is sent after cancellation", transport.requests.isEmpty())
    }

    @Test
    fun a_refused_token_is_one_sentence_and_no_token() {
        val transport = answers(anyUrl(PartyResponse(401, "{}")))
        try {
            SpriteToken(transport = transport, newNonce = { nonce }).mint("eg1~abc")
            fail("expected a SpriteException")
        } catch (e: SpriteException) {
            assertEquals(401, e.status)
            assertEquals(SpritesText.TOKEN_REFUSED, e.spoken)
        }
    }

    @Test
    fun an_empty_epic_token_stops_before_the_network() {
        val transport = answers()
        try {
            SpriteToken(transport = transport, newNonce = { nonce }).mint(" ")
            fail("expected a SpriteException")
        } catch (e: SpriteException) {
            assertEquals(SpritesText.NOT_SIGNED_IN, e.spoken)
            assertTrue(transport.requests.isEmpty())
        }
    }
}
