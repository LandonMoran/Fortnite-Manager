package com.fortnitecloudsync.sprites

import com.fortnitecloudsync.eosparties.PartyResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two views of one read: this season when the tab opens, and every season
 * behind one control. Both are drawn from the same inventory answer.
 */
class SpriteViewsTest {

    private fun service(transport: UrlAnswers) =
        SpritesService(transport = transport, newNonce = { NONCE })

    private fun transport(inventory: String = HIS_INVENTORY, catalogue: String = TWO_NAMES) = answers(
        answersTo(SpriteToken.DEFAULT_BASE_URL + SpriteToken.TOKEN_PATH, PartyResponse(200, TOKEN_ANSWER)),
        answersTo(SpriteCall.inventoryUrl(ACCOUNT), PartyResponse(200, inventory)),
        answersTo(SpriteCatalog.url(), PartyResponse(200, catalogue))
    )

    private fun read(inventory: String = HIS_INVENTORY, catalogue: String = TWO_NAMES): SpriteReading =
        service(transport(inventory, catalogue)).read("eg1~abc", ACCOUNT)

    @Test
    fun the_default_view_is_this_season_and_says_its_name_and_his_count() {
        val season = SpriteViews.season(read())
        assertEquals("Your Sprites, Infinite Season 1.", season.heading)
        assertEquals("0 of the season's 10.", season.countLine)
        assertTrue(season.sprites.isEmpty())
        // His two Sprites are not invisible: one line says they exist.
        assertEquals("You own 2 Sprites from other seasons.", season.otherLine)
    }

    @Test
    fun a_sprite_of_this_season_is_read_in_the_default_view() {
        val season = SpriteViews.season(read(NOW_INVENTORY))
        assertEquals("Your Sprites, Infinite Season 1.", season.heading)
        assertEquals("1 of the season's 10.", season.countLine)
        assertEquals(listOf("Nox, level 2 of 5, not mastered."), season.sprites.map { it.sentence })
        assertEquals("", season.otherLine)
    }

    @Test
    fun the_one_control_lists_every_season_in_words() {
        val groups = SpriteViews.all(read())
        assertEquals(listOf("Chapter 7 Season 3, 2 Sprites"), groups.map { it.heading })
        assertEquals(
            listOf(
                "Fire Sprite, level 1 of 5, not mastered.",
                "Water Sprite, level 1 of 5, not mastered."
            ),
            groups[0].sprites.map { it.sentence }
        )
    }

    @Test
    fun the_newest_season_comes_first() {
        val groups = SpriteViews.all(read(MIXED_INVENTORY))
        assertEquals(
            listOf("Chapter 8 Season 1, 1 Sprite", "Chapter 7 Season 3, 2 Sprites"),
            groups.map { it.heading }
        )
    }

    @Test
    fun a_sprite_the_catalogue_does_not_list_keeps_the_last_group() {
        val groups = SpriteViews.all(read(DROPPED_INVENTORY))
        assertEquals(
            listOf(
                "Chapter 7 Season 3, 1 Sprite",
                "Sprites Epic no longer lists, 2 Sprites"
            ),
            groups.map { it.heading }
        )
        assertEquals(
            listOf(
                "Mystery, level 1 of 5, not mastered.",
                "Old Sock, level 5 of 5, mastered."
            ),
            groups.last().sprites.map { it.sentence }
        )
        // A raw key is never said, in either view.
        val lines = groups.flatMap { group -> group.sprites.map { it.sentence } }
        for (line in lines) {
            assertFalse(line, line.contains("_"))
            assertFalse(line, line.contains("Variant"))
        }
    }

    @Test
    fun both_views_read_the_inventory_once() {
        val transport = transport()
        val reading = service(transport).read("eg1~abc", ACCOUNT)
        SpriteViews.season(reading)
        SpriteViews.all(reading)
        SpriteViews.season(reading)
        assertEquals(1, transport.requests.count { it.url == SpriteCall.inventoryUrl(ACCOUNT) })
        assertEquals(1, transport.requests.count { it.method == "POST" })
        assertEquals(1, transport.requests.count { it.url == SpriteCatalog.url() })
    }

    @Test
    fun a_catalogue_that_did_not_answer_hides_nothing_and_blames_no_one() {
        val reading = read(catalogue = "error code: 1010")
        val season = SpriteViews.season(reading)
        assertEquals("Your Sprites.", season.heading)
        assertEquals("2 Sprites.", season.countLine)
        assertEquals(2, season.sprites.size)
        // No season is claimed, and a catalogue that never answered is not
        // quoted as one that dropped these Sprites.
        assertEquals(
            listOf("Sprites the catalogue did not name, 2 Sprites"),
            SpriteViews.all(reading).map { it.heading }
        )
    }

    @Test
    fun a_season_is_named_in_words_and_never_by_its_code() {
        assertEquals("Infinite Season 1", SpriteSeasons.gameName("Ch8S1", "Chapter 8 Season 1"))
        assertEquals("Chapter 7 Season 3", SpriteSeasons.label("CH7S3", "Chapter 7 Season 3"))
        assertEquals("Chapter 7 Mini Season", SpriteSeasons.words("Ch7MS"))
        assertEquals("Chapter 8 Season 1", SpriteSeasons.words("Ch8S1"))
        assertEquals("Another season", SpriteSeasons.words("Weird"))
        assertEquals("Chapter 7 Season 3, 3 Sprites", SpritesText.groupHeading("Chapter 7 Season 3", 3))
        assertEquals("1 Sprite", SpritesText.countSprites(1))
        assertEquals("2 Sprites in 1 group.", SpritesText.allCount(2, 1))
        assertEquals("7 Sprites in 3 groups.", SpritesText.allCount(7, 3))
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
