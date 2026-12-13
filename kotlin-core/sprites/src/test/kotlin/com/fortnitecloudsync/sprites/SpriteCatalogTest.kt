package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertEquals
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
