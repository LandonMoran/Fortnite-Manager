package com.fortnitecloudsync.ui

import com.fortnitecloudsync.progress.AthenaProgress
import com.fortnitecloudsync.progress.PassesText
import com.fortnitecloudsync.progress.SeasonPassCatalogue
import com.fortnitecloudsync.progress.SeasonPassKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The new 1.0.27 reads, with the three shapes a reply can have: empty, null and
 * one item. Nothing here may throw, and a missing field is never guessed.
 */
class PassesParseTest {

    private val oneReward = """
        {"success":true,"seasonPass":{"modeId":"juno","passName":"LEGO® Pass",
        "seasonName":"Winter Wishes","seasonNumber":8,"maxLevel":29,
        "categories":[{"id":"JunoSeason08PassCategory1","title":"LEGO® Pass",
        "pages":[{"entries":[{"type":"Reward",
        "offer":{"id":"Offer_Bricksickle","currency":"JunoSeasonPassCurrency","cost":2,"isFreeReward":false},
        "rewards":[{"item":{"name":"Bricksickle Den","description":"","type":{"name":"Outfit","template":"AthenaCharacter:cid_1"}}}]}]}]}]}}
    """.trimIndent()

    @Test
    fun an_empty_or_null_body_is_no_catalogue_and_does_not_throw() {
        assertNull(SeasonPassCatalogue.parse(""))
        assertNull(SeasonPassCatalogue.parse("null"))
        assertNull(SeasonPassCatalogue.parse("{}"))
        assertNull(SeasonPassCatalogue.parse("""{"seasonPass":{}}"""))
        assertNull(SeasonPassCatalogue.parse("""{"seasonPass":{"categories":[]}}"""))
        assertNull(SeasonPassCatalogue.parse("""{"seasonPass":{"categories":[null]}}"""))
    }

    @Test
    fun one_item_is_read_with_its_own_name_level_cost_and_currency() {
        val pass = SeasonPassCatalogue.parse(oneReward)!!
        assertEquals("Winter Wishes", pass.seasonName)
        assertEquals(29, pass.maxLevel)
        assertEquals(1, pass.categories.size)
        val reward = pass.categories.first().rewards.single()
        assertEquals("Offer_Bricksickle", reward.offerId)
        assertEquals("Bricksickle Den", reward.itemName)
        assertEquals("JunoSeasonPassCurrency", reward.currency)
        assertEquals(2, reward.cost)
        assertEquals("2 pass currency", PassesText.price(reward.cost, reward.currency, reward.isFree))
    }

    @Test
    fun an_unknown_mode_id_names_no_pass_and_an_empty_template_names_none() {
        assertNull(SeasonPassKind.ofMode(""))
        assertNull(SeasonPassKind.ofMode("og"))
        assertNull(SeasonPassKind.ofMode("br "))
        assertFalse(SeasonPassKind.BATTLE.names(""))
        assertTrue(SeasonPassKind.BATTLE.names("AthenaSeason:athenaseason44"))
    }

    @Test
    fun a_level_with_no_cap_is_said_without_a_cap() {
        assertEquals("Level 22", PassesText.levelOf(22, null))
        assertEquals("Level 22", PassesText.levelOf(22, 0))
        assertEquals("Level 22 of 29", PassesText.levelOf(22, 29))
    }

    @Test
    fun a_profile_with_no_purchase_flag_does_not_claim_ownership() {
        val body = """{"profileChanges":[{"profile":{"items":{},"stats":{"attributes":{}}}}]}"""
        val progress = AthenaProgress.parse(body)!!
        assertNull(progress.owned(SeasonPassKind.BATTLE))
        assertEquals("Battle Pass: ownership is not reported.",
            PassesText.ownership(SeasonPassKind.BATTLE, progress.owned(SeasonPassKind.BATTLE)))
    }
}
