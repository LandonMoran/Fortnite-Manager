package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The whole read, against his real answer: an EOS token, the Sprite module,
 * then the free catalogue for the plain names.
 */
class SpritesServiceTest {

    private fun service(transport: UrlAnswers) =
        SpritesService(transport = transport, newNonce = { NONCE })

    private fun fullRead(inventory: PartyResponse = PartyResponse(200, HIS_INVENTORY)) = answers(
        answersTo(SpriteToken.DEFAULT_BASE_URL + SpriteToken.TOKEN_PATH, PartyResponse(200, TOKEN_ANSWER)),
        answersTo(SpriteCall.inventoryUrl(ACCOUNT), inventory),
        answersTo(SpriteCatalog.url(), PartyResponse(200, TWO_NAMES))
    )

    @Test
    fun the_three_calls_go_out_in_the_proved_order() {
        val transport = fullRead()
        service(transport).read("eg1~abc", ACCOUNT)
        assertEquals(3, transport.requests.size)
        assertEquals("POST", transport.requests[0].method)
        assertEquals("GET", transport.requests[1].method)
        assertEquals(SpriteCall.inventoryUrl(ACCOUNT), transport.requests[1].url)
        assertEquals("Bearer eos-token", transport.requests[1].headers["Authorization"])
        assertEquals(EpicUserAgent.VALUE, transport.requests[1].headers["User-Agent"])
        assertEquals(SpriteCatalog.url(), transport.requests[2].url)
    }

    @Test
    fun his_two_sprites_are_said_by_name_with_their_level_and_mastery() {
        val reading = service(fullRead()).read("eg1~abc", ACCOUNT)
        assertEquals(
            listOf(
                "Fire Sprite, level 1, $WORKED_OUT, not mastered.",
                "Water Sprite, level 1, $WORKED_OUT, not mastered."
            ),
            reading.sprites.map { it.sentence }
        )
        assertEquals("210 Sprite Dust.", reading.dustLine)
        assertEquals("Your starter Sprite is the Fire Sprite.", reading.starterLine)
    }

    @Test
    fun each_sprite_carries_the_season_it_came_from() {
        val reading = service(fullRead()).read("eg1~abc", ACCOUNT)
        assertEquals("Ch8S1", reading.currentSeasonCode)
        assertEquals("Infinite Season 1", reading.currentSeasonName)
        assertEquals(10, reading.seasonTotal)
        assertEquals(
            listOf("CH7S3", "CH7S3"),
            reading.sprites.map { it.seasonCode }
        )
        assertEquals(
            listOf("Chapter 7 Season 3", "Chapter 7 Season 3"),
            reading.sprites.map { it.seasonLabel }
        )
    }

    @Test
    fun a_read_that_is_no_longer_current_after_the_catalogue_throws() {
        var current = true
        val transport = answers(
            answersTo(SpriteToken.DEFAULT_BASE_URL + SpriteToken.TOKEN_PATH, PartyResponse(200, TOKEN_ANSWER)),
            answersTo(SpriteCall.inventoryUrl(ACCOUNT), PartyResponse(200, HIS_INVENTORY)),
            Pair(
                { request: com.fortnitecloudsync.eosparties.PartyRequest ->
                    if (request.url == SpriteCatalog.url()) {
                        current = false
                        true
                    } else {
                        false
                    }
                },
                PartyResponse(200, TWO_NAMES)
            )
        )
        try {
            service(transport).read("eg1~abc", ACCOUNT) { current }
            fail("expected a SpriteException")
        } catch (e: SpriteException) {
            assertEquals(SpritesText.NOT_SIGNED_IN, e.spoken)
        }
    }

    @Test
    fun no_sentence_carries_a_raw_key() {
        val reading = service(fullRead()).read("eg1~abc", ACCOUNT)
        val lines = reading.sprites.map { it.sentence } +
            listOfNotNull(reading.dustLine, reading.starterLine)
        for (line in lines) {
            assertFalse(line, line.contains("_"))
            assertFalse(line, line.contains("Variant"))
            assertFalse(line, line.contains("Variation"))
        }
    }

    @Test
    fun a_cloudflare_refusal_is_a_failure_and_never_an_empty_collection() {
        val transport = fullRead(PartyResponse(403, "error code: 1010"))
        try {
            service(transport).read("eg1~abc", ACCOUNT)
            fail("expected a SpriteException")
        } catch (e: SpriteException) {
            assertEquals(SpritesText.FAILED, e.spoken)
            assertEquals(403, e.status)
        }
        // Two inventory sends: the app's agent, then the game's own agent.
        val inventory = transport.requests.filter { it.url == SpriteCall.inventoryUrl(ACCOUNT) }
        assertEquals(2, inventory.size)
        assertEquals(EpicUserAgent.VALUE, inventory[0].headers["User-Agent"])
        assertEquals(SpriteCall.GAME_USER_AGENT, inventory[1].headers["User-Agent"])
    }

    @Test
    fun the_game_agent_alone_lets_the_read_finish() {
        val inventoryUrl = SpriteCall.inventoryUrl(ACCOUNT)
        val transport = answers(
            answersTo(SpriteToken.DEFAULT_BASE_URL + SpriteToken.TOKEN_PATH, PartyResponse(200, TOKEN_ANSWER)),
            // Cloudflare refuses the app's agent, and only that agent.
            Pair(
                { request: com.fortnitecloudsync.eosparties.PartyRequest ->
                    request.url == inventoryUrl && request.headers["User-Agent"] != SpriteCall.GAME_USER_AGENT
                },
                PartyResponse(403, "error code: 1010")
            ),
            answersTo(inventoryUrl, PartyResponse(200, HIS_INVENTORY)),
            answersTo(SpriteCatalog.url(), PartyResponse(200, TWO_NAMES))
        )
        val reading = service(transport).read("eg1~abc", ACCOUNT)
        assertEquals(2, reading.sprites.size)
        assertEquals(
            "Water Sprite, level 1, $WORKED_OUT, not mastered.",
            reading.sprites.last().sentence
        )
    }

    @Test
    fun a_1010_body_with_a_200_status_is_still_a_failure() {
        try {
            service(fullRead(PartyResponse(200, "error code: 1010"))).read("eg1~abc", ACCOUNT)
            fail("expected a SpriteException")
        } catch (e: SpriteException) {
            assertEquals(SpritesText.SERVICE_UNANSWERED, e.spoken)
        }
    }

    @Test
    fun no_sign_in_sends_nothing() {
        val transport = answers()
        try {
            service(transport).read(null, ACCOUNT)
            fail("expected a SpriteException")
        } catch (e: SpriteException) {
            assertEquals(SpritesText.NOT_SIGNED_IN, e.spoken)
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun the_catalogue_is_read_once_per_session() {
        val transport = fullRead()
        val reading = service(transport)
        reading.read("eg1~abc", ACCOUNT)
        reading.read("eg1~abc", ACCOUNT)
        assertEquals(1, transport.requests.count { it.url == SpriteCatalog.url() })
        assertEquals(1, transport.requests.count { it.method == "POST" })
        assertEquals(2, transport.requests.count { it.url == SpriteCall.inventoryUrl(ACCOUNT) })
    }

    @Test
    fun a_refused_inventory_token_is_minted_again_and_read_once_more() {
        val inventoryUrl = SpriteCall.inventoryUrl(ACCOUNT)
        // The first inventory read is refused. Every read after it answers.
        var firstReadDone = false
        val transport = answers(
            answersTo(SpriteToken.DEFAULT_BASE_URL + SpriteToken.TOKEN_PATH, PartyResponse(200, TOKEN_ANSWER)),
            Pair(
                { request: com.fortnitecloudsync.eosparties.PartyRequest ->
                    val first = request.url == inventoryUrl && !firstReadDone
                    if (first) firstReadDone = true
                    first
                },
                PartyResponse(401, """{"errorCode":"errors.com.epicgames.common.authentication"}""")
            ),
            answersTo(inventoryUrl, PartyResponse(200, HIS_INVENTORY)),
            answersTo(SpriteCatalog.url(), PartyResponse(200, TWO_NAMES))
        )

        val reading = service(transport).read("eg1~abc", ACCOUNT)

        assertEquals(2, reading.sprites.size)
        // Two mints and two inventory reads: one try, then one retry.
        assertEquals(2, transport.requests.count { it.method == "POST" })
        assertEquals(2, transport.requests.count { it.url == inventoryUrl })
        val lastMint = transport.requests.filter { it.method == "POST" }.last()
        assertTrue(
            "a fresh mint carries a new nonce",
            lastMint.body.orEmpty().contains("&nonce=$NONCE")
        )
    }

    @Test
    fun a_second_refusal_says_the_true_reason_and_never_the_false_claim() {
        val inventoryUrl = SpriteCall.inventoryUrl(ACCOUNT)
        val transport = answers(
            answersTo(SpriteToken.DEFAULT_BASE_URL + SpriteToken.TOKEN_PATH, PartyResponse(200, TOKEN_ANSWER)),
            answersTo(inventoryUrl, PartyResponse(401, "{}"))
        )
        try {
            service(transport).read("eg1~abc", ACCOUNT)
            fail("expected a SpriteException")
        } catch (e: SpriteException) {
            assertEquals(SpritesText.TOKEN_REFUSED, e.spoken)
            assertFalse(
                "no false claim about his account: " + e.spoken,
                e.spoken.contains("cannot", ignoreCase = true)
            )
            assertFalse(
                "no false claim about his account: " + e.spoken,
                e.spoken.contains("not publish", ignoreCase = true)
            )
        }
        // Two inventory reads: the retry after the fresh mint.
        assertEquals(2, transport.requests.count { it.url == inventoryUrl })
    }

    @Test
    fun every_failure_sentence_is_a_full_sentence_about_the_service() {
        for (line in listOf(
            SpritesText.FAILED,
            SpritesText.TOKEN_REFUSED,
            SpritesText.TOKEN_UNANSWERED,
            SpritesText.NO_TOKEN,
            SpritesText.SERVICE_UNANSWERED
        )) {
            assertTrue(line, line.endsWith("."))
            assertFalse(line, line.contains("cannot", ignoreCase = true))
            assertFalse(line, line.contains("_") )
        }
    }

    private companion object {
        /** The app's own words for where a Sprite's level comes from. */
        const val WORKED_OUT = "worked out by this app from the Sprite XP it read"
    }
}
