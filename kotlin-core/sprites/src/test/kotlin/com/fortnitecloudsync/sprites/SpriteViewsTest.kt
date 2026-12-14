package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * His Sprites in one view: every Sprite he owns, in groups by Chapter and Season.
 * There is no filter and no second view, so the tab opens on all of them.
 */
class SpriteViewsTest {

    private fun service(transport: UrlAnswers) =
        SpritesService(transport = transport, newNonce = { NONCE })

    private fun transport(
        inventory: String = HIS_INVENTORY,
        catalogue: String = TWO_NAMES,
        catalogueStatus: Int = 200
    ) = answers(
        answersTo(SpriteToken.DEFAULT_BASE_URL + SpriteToken.TOKEN_PATH, PartyResponse(200, TOKEN_ANSWER)),
        answersTo(SpriteCall.inventoryUrl(ACCOUNT), PartyResponse(200, inventory)),
        answersTo(SpriteCatalog.url(), PartyResponse(catalogueStatus, catalogue))
    )

    private fun read(
        inventory: String = HIS_INVENTORY,
        catalogue: String = TWO_NAMES,
        catalogueStatus: Int = 200
    ): SpriteReading = service(transport(inventory, catalogue, catalogueStatus)).read("eg1~abc", ACCOUNT)

    @Test
    fun his_two_sprites_are_grouped_by_chapter_and_season_from_the_reply() {
        val groups = SpriteViews.groups(read())
        // The heading is the catalogue's own words, never the code it sends.
        assertEquals(listOf("Chapter 7 Season 3, 2 Sprites"), groups.map { it.heading })
        assertEquals(
            listOf(
                "Fire Sprite, level 1, $WORKED_OUT, not mastered.",
                "Water Sprite, level 1, $WORKED_OUT, not mastered."
            ),
            groups[0].sprites.map { it.sentence }
        )
    }

    @Test
    fun the_newest_season_comes_first() {
        val groups = SpriteViews.groups(read(MIXED_INVENTORY))
        assertEquals(
            listOf("Chapter 8 Season 1, 1 Sprite", "Chapter 7 Season 3, 2 Sprites"),
            groups.map { it.heading }
        )
    }

    @Test
    fun a_sprite_the_catalogue_did_not_name_keeps_a_plain_name_and_the_last_group() {
        val groups = SpriteViews.groups(read(DROPPED_INVENTORY))
        assertEquals(
            listOf(
                "Chapter 7 Season 3, 1 Sprite",
                "Sprites the catalogue did not name, 2 Sprites"
            ),
            groups.map { it.heading }
        )
        assertEquals(
            listOf(
                "Mystery, level 1, $WORKED_OUT, not mastered.",
                "Old Sock, level 5, $WORKED_OUT, mastered."
            ),
            groups.last().sprites.map { it.sentence }
        )
        // A raw key is never said, and Epic is never said to have dropped a Sprite
        // that the catalogue simply did not name.
        val lines = groups.flatMap { group -> group.sprites.map { it.sentence } }
        for (line in lines) {
            assertFalse(line, line.contains("_"))
            assertFalse(line, line.contains("Variant"))
            assertFalse(line, line.startsWith(","))
        }
        for (group in groups) {
            assertFalse(group.heading, group.heading.contains("no longer", ignoreCase = true))
        }
    }

    @Test
    fun a_catalogue_that_did_not_answer_still_shows_every_sprite_and_blames_no_one() {
        // The catalogue refused. His own read answered, so both Sprites are on
        // the screen, named in plain words, and nothing claims Epic dropped them.
        val reading = read(catalogue = "error code: 1010", catalogueStatus = 503)
        val groups = SpriteViews.groups(reading)
        assertEquals(2, reading.sprites.size)
        assertEquals(listOf("Spitfire", "Water"), reading.sprites.map { it.name })
        assertEquals(listOf("Sprites the catalogue did not name, 2 Sprites"), groups.map { it.heading })
        assertEquals(
            listOf(
                "Spitfire, level 1, $WORKED_OUT, not mastered.",
                "Water, level 1, $WORKED_OUT, not mastered."
            ),
            groups.single().sprites.map { it.sentence }
        )
        assertFalse(groups.single().heading.contains("no longer", ignoreCase = true))
    }

    @Test
    fun a_catalogue_entry_with_no_name_is_never_a_row_that_starts_with_a_comma() {
        val nameless = """
            {"data":[{"id":"Nox","name":"","variants":[{"id":"Nox_Variant_Base","name":""}]}]}
        """
        val reading = read(inventory = NOW_INVENTORY, catalogue = nameless)
        val line = SpriteViews.groups(reading).single().sprites.single().sentence
        assertTrue("the row lost its plain name: $line", line.startsWith("Nox"))
        assertFalse("the row starts with a comma: $line", line.startsWith(","))
    }

    @Test
    fun a_key_is_matched_without_caring_about_case() {
        val reading = read(LOWER_CASE_INVENTORY)
        assertEquals(listOf("Fire Sprite", "Water Sprite"), reading.sprites.map { it.name })
        assertEquals(
            listOf("Chapter 7 Season 3, 2 Sprites"),
            SpriteViews.groups(reading).map { it.heading }
        )
    }

    @Test
    fun the_whole_screen_comes_from_one_read() {
        val transport = transport()
        val reading = service(transport).read("eg1~abc", ACCOUNT)
        SpriteViews.groups(reading)
        SpriteViews.groups(reading)
        assertEquals(1, transport.requests.count { it.url == SpriteCall.inventoryUrl(ACCOUNT) })
        assertEquals(1, transport.requests.count { it.method == "POST" })
        assertEquals(1, transport.requests.count { it.url == SpriteCatalog.url() })
    }

    @Test
    fun a_season_is_named_in_words_and_never_by_its_code() {
        assertEquals("Chapter 7 Season 3", SpriteSeasons.label("CH7S3", "Chapter 7 Season 3"))
        assertEquals("Chapter 7 Mini Season", SpriteSeasons.words("Ch7MS"))
        assertEquals("Chapter 8 Season 1", SpriteSeasons.words("Ch8S1"))
        assertEquals("Another season", SpriteSeasons.words("Weird"))
        assertEquals("Chapter 7 Season 3, 3 Sprites", SpritesText.groupHeading("Chapter 7 Season 3", 3))
        assertEquals("1 Sprite", SpritesText.countSprites(1))
        assertEquals("2 Sprites in 1 group.", SpritesText.allCount(2, 1))
        assertEquals("7 Sprites in 3 groups.", SpritesText.allCount(7, 3))
    }

    private companion object {
        /** The app's own words for where a Sprite's level comes from. */
        const val WORKED_OUT = "worked out by this app from the Sprite XP it read"
    }
}

/** His own answer with one Sprite of this season added, at 500 XP. */
private const val NOW_INVENTORY = """
{"accountId":"$ACCOUNT","inventory":[{"counts":{"Nox_Variant_Base":1},
"entitlementMetadata":{"Nox_Variant_Base":"{\"xp\":500,\"ml\":false}"},
"metadata":"{}","moduleId":"70329e8f-f377-4a73-90cf-76b7ace87a07"}]}
"""

/** His own answer with one Sprite of this season added, and one line of Dust. */
private const val MIXED_INVENTORY = """
{"accountId":"$ACCOUNT","inventory":[{"counts":{"Nox_Variant_Base":1,"Spitfire_Variation_A":1,
"Water_Variant_Base":1,"Currency_ExtractionPoints":210},
"entitlementMetadata":{"Nox_Variant_Base":"{\"xp\":500,\"ml\":false}",
"Spitfire_Variation_A":"{\"xp\":0,\"ml\":false}","Water_Variant_Base":"{\"xp\":0,\"ml\":false}"},
"metadata":"{\"StarterRelic\":\"Spitfire_Variation_A\"}",
"moduleId":"70329e8f-f377-4a73-90cf-76b7ace87a07"}]}
"""

/** One Sprite the catalogue lists, and two keys it does not. */
private const val DROPPED_INVENTORY = """
{"accountId":"$ACCOUNT","inventory":[{"counts":{"Spitfire_Variation_A":1,"Mystery":1,"Old_Sock_Variant_Base":1},
"entitlementMetadata":{"Spitfire_Variation_A":"{\"xp\":0,\"ml\":false}",
"Mystery":"{\"xp\":0,\"ml\":false}","Old_Sock_Variant_Base":"{\"xp\":4300,\"ml\":true}"},
"metadata":"{}","moduleId":"70329e8f-f377-4a73-90cf-76b7ace87a07"}]}
"""

/** His own two Sprites, with the keys in another case than the catalogue's. */
private const val LOWER_CASE_INVENTORY = """
{"accountId":"$ACCOUNT","inventory":[{"counts":{"spitfire_variation_a":1,"water_variant_base":1},
"entitlementMetadata":{"spitfire_variation_a":"{\"xp\":0,\"ml\":false}",
"water_variant_base":"{\"xp\":0,\"ml\":false}"},
"metadata":"{}","moduleId":"70329e8f-f377-4a73-90cf-76b7ace87a07"}]}
"""
