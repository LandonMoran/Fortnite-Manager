package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The keyless catalogue: the URL, and the plain names of his two keys. */
class SpriteCatalogTest {

    @Test
    fun the_catalogue_is_one_keyless_get() {
        val request = SpriteCatalog.request("FortniteCloudSync/1.0 (EOS)")
        assertEquals("GET", request.method)
        assertEquals("https://prod.fn-api.cc/v1/sprites", request.url)
        assertEquals(null, request.body)
        assertTrue(request.headers.keys.none { it.equals("Authorization", ignoreCase = true) })
        // The catalogue is about 1.4 MB plain, so gzip is asked for by name. This
        // fails the moment the ask is dropped from the one request.
        assertTrue("the catalogue was asked for without gzip", request.gzip)
    }

    @Test
    fun a_variant_key_reads_as_the_catalogues_own_name() {
        val catalog = SpriteCatalog.parse(TWO_NAMES)!!
        assertEquals("Water Sprite", catalog.name("Water_Variant_Base"))
        assertEquals("Fire Sprite", catalog.name("Spitfire_Variation_A"))
        // The Sprite id alone is named too.
        assertEquals("Water Sprite", catalog.name("Water"))
        assertNull(catalog.name("Unknown_Variant_Base"))
    }

    @Test
    fun this_seasons_code_its_words_and_its_count_are_read_from_the_catalogue() {
        val catalog = SpriteCatalog.parse(TWO_NAMES)!!
        // The ten entries the reply marks with `fromPreviousSeason: false`.
        assertEquals("Ch8S1", catalog.currentSeasonCode)
        assertEquals(10, catalog.countInSeason("Ch8S1"))
        assertEquals(10, catalog.countInSeason("ch8s1"))
        assertEquals(2, catalog.countInSeason("CH7S3"))
        assertEquals(0, catalog.countInSeason(null))
        assertEquals("Chapter 7 Season 3", catalog.seasonLabel("ch7s3"))
        // One Sprite is one entry, and its variant carries the same season.
        assertEquals("Chapter 7 Season 3", catalog.sprite("Water_Variant_Base")?.seasonLabel)
        assertEquals(1, catalog.sprite("Water_Variant_Base")?.dexNumber)
        assertNull(catalog.sprite("Unknown_Variant_Base"))
    }

    @Test
    fun a_new_season_is_the_one_the_reply_marks_and_the_old_one_is_not_current() {
        val catalog = SpriteCatalog.parse(NEW_SEASON)!!
        // The reply marks the new season, so that is the current one. No code is
        // typed in anywhere, so the first reply after a new season is read right.
        assertEquals("Ch9S2", catalog.currentSeasonCode)
        assertNotEquals("Ch8S1", catalog.currentSeasonCode)
        assertEquals(2, catalog.countInSeason("Ch9S2"))
        // The old season is still listed and still named; it is only not current.
        assertEquals(2, catalog.countInSeason("Ch8S1"))
        val name = SpriteSeasons.gameName(catalog.currentSeasonCode, catalog.seasonLabel(catalog.currentSeasonCode))
        assertEquals("Chapter 9 Season 2", name)
        assertEquals("Chapter 8 Season 1", SpriteSeasons.label("Ch8S1", catalog.seasonLabel("Ch8S1")))
    }

    @Test
    fun a_reply_that_marks_no_season_claims_none_and_an_odd_code_never_throws() {
        val catalog = SpriteCatalog.parse(NO_CURRENT_SEASON)!!
        // Every entry came from a past season, so no season is claimed: the
        // screen must show every Sprite instead of inventing the newest one.
        assertNull(catalog.currentSeasonCode)
        assertEquals(0, catalog.countInSeason(null))
        assertEquals("Another season", SpriteSeasons.gameName(catalog.currentSeasonCode, catalog.seasonLabel(catalog.currentSeasonCode)))
        // An odd code reaches only the naming path, and that answers words.
        assertEquals("Another season", SpriteSeasons.gameName("x9!", null))
        assertEquals("Another season", SpriteSeasons.words("Weird"))
        assertEquals("Chapter 9 Season 2", SpriteSeasons.words("Ch9S2"))
    }

    @Test
    fun a_variant_with_no_name_keeps_the_sprites_name() {
        val catalog = SpriteCatalog.parse(
            """{"data":[{"id":"Nox","name":"Nox","variants":[{"id":"Nox_Variant_Base"}]}]}"""
        )!!
        assertEquals("Nox", catalog.name("Nox_Variant_Base"))
    }

    @Test
    fun a_refusal_is_not_a_catalogue() {
        assertNull(SpriteCatalog.parse("error code: 1010"))
        assertNull(SpriteCatalog.parse("{\"data\":[]}"))
        assertNull(SpriteCatalog.parse("not json"))
    }

    // One read of the real catalogue, at build time, is never made. The names are
    // held here as the fixture above, so the test runs offline.
    @Test
    fun a_bad_catalogue_leaves_the_read_with_a_plain_name() {
        val transport = answers(
            answersTo(SpriteToken.DEFAULT_BASE_URL + SpriteToken.TOKEN_PATH, PartyResponse(200, TOKEN_ANSWER)),
            answersTo(SpriteCall.inventoryUrl(ACCOUNT), PartyResponse(200, HIS_INVENTORY)),
            answersTo(SpriteCatalog.url(), PartyResponse(403, "error code: 1010"))
        )
        val reading = SpritesService(transport = transport, newNonce = { NONCE }).read("eg1~abc", ACCOUNT)
        assertEquals(listOf("Spitfire", "Water"), reading.sprites.map { it.name })
        try {
            SpritesService(answers(anyUrl(PartyResponse(500, ""))), newNonce = { NONCE }).read("eg1~abc", ACCOUNT)
            fail("expected a SpriteException")
        } catch (e: SpriteException) {
            assertEquals(SpritesText.FAILED, e.spoken)
        }
    }
}

/** A reply after a new season started: Ch9S2 is marked current, Ch8S1 is not. */
private const val NEW_SEASON = """
{"data":[
{"id":"Nox","name":"Nox","dexNumber":70,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":true,"variants":[{"id":"Nox_Variant_Base"}]},
{"id":"Bookwyrm","name":"Specks","dexNumber":71,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":true,"variants":[]},
{"id":"Ember","name":"Ember Sprite","dexNumber":90,"season":"Ch9S2","released":"Chapter 9 Season 2","fromPreviousSeason":false,"variants":[{"id":"Ember_Variant_Base"}]},
{"id":"Glacier","name":"Glacier Sprite","dexNumber":91,"season":"Ch9S2","released":"Chapter 9 Season 2","fromPreviousSeason":false,"variants":[]}
]}
"""

/** A reply where every Sprite is from a past season, so no season is marked. */
private const val NO_CURRENT_SEASON = """
{"data":[
{"id":"Nox","name":"Nox","dexNumber":70,"season":"Ch8S1","released":"Chapter 8 Season 1","fromPreviousSeason":true,"variants":[{"id":"Nox_Variant_Base"}]},
{"id":"Mystery","name":"Mystery Sprite","dexNumber":90,"season":"S9-Beta","released":"","fromPreviousSeason":true,"variants":[]},
{"id":"Sock","name":"Old Sock","dexNumber":79,"variants":[]}
]}
"""
