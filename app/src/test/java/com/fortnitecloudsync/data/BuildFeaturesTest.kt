package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import com.fortnitecloudsync.eosparties.PartyState
import com.fortnitecloudsync.progress.PassesText
import com.fortnitecloudsync.progress.QuestCategory
import com.fortnitecloudsync.progress.QuestEntry
import com.fortnitecloudsync.progress.QuestFilter
import com.fortnitecloudsync.progress.QuestFilters
import com.fortnitecloudsync.progress.QuestObjective
import com.fortnitecloudsync.progress.QuestPlace
import com.fortnitecloudsync.progress.QuestProgress
import com.fortnitecloudsync.progress.QuestText
import com.fortnitecloudsync.progress.SeasonPassCatalogue
import com.fortnitecloudsync.progress.SeasonXpText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * One small test for each feature the build must carry.
 *
 * These are not a test of a new behaviour. They fail when a feature that a
 * person already uses is missing from the build, which is what happened when
 * two chats rewrote the same files from their own stale copies.
 */
class BuildFeaturesTest {

    @Before
    fun rememberTheNames() {
        rememberDiscoverNamesFixture()
    }

    /** A solo party record, with the mode that his console wrote into it. */
    private val me = "0123456789abcdef0123456789abcdef"

    private fun soloParty(fill: String? = null): PartyInfo {
        val meta = LinkedHashMap<String, Any?>()
        meta["Default:PlaylistName_s"] = "playlist_nobuildbr_solo"
        if (fill != null) meta["Default:PreferredPrivacy_s"] = fill
        return PartyInfo(
            id = "party-1",
            leaderId = me,
            memberIds = listOf(me),
            chatConversationId = "chat-1",
            members = listOf(
                PartyMember(accountId = me, displayName = "Landon", connections = emptyList())
            ),
            meta = meta
        )
    }

    @Test
    fun the_build_has_eight_tabs_and_sprites_is_one_of_them() {
        assertEquals(8, ShellTabs.all.size)
        assertEquals("Sprites", ShellTab.SPRITES.label)
        assertEquals("Sprites", ShellTab.SPRITES.spoken)
    }

    @Test
    fun the_rewards_list_is_in_the_build() {
        val pass = SeasonPassCatalogue.parse(CATALOGUE)
        requireNotNull(pass) { "the catalogue no longer parses" }

        assertEquals(1, pass.rewardCount)
        val reward = pass.categories.single().rewards.single()
        assertEquals("Outfits", pass.categories.single().title)
        assertEquals("Sprite Falls", reward.itemName)
        assertEquals("Outfit", reward.itemType)
        assertTrue("a free reward costs no star", reward.freeForPlayer)
        assertEquals("free", PassesText.price(reward.cost, reward.currency, reward.isFree))

        // The same reward, as the row the screen draws.
        val row = RewardRowLine(
            offerId = reward.offerId,
            name = reward.itemName,
            typeName = reward.itemType,
            priceText = PassesText.price(reward.cost, reward.currency, reward.isFree),
            isFree = reward.freeForPlayer,
            cost = reward.cost,
            claimed = false,
            description = "",
            claimLabel = "Claim Sprite Falls, free reward."
        )
        val state = PassesUiState(rewardGroups = listOf(RewardGroupLine("Outfits", listOf(row))))
        assertEquals("Outfit, free reward, not claimed", state.rewardGroups.single().rows.single().rowLine)
    }

    @Test
    fun a_claim_asks_first_and_says_nothing_before_the_yes() {
        assertEquals("", PassesUiState().claimQuestion)
        assertEquals(
            "Claim Sprite Falls? Say yes.",
            PassesUiState(pendingClaim = "offer-1", pendingName = "Sprite Falls").claimQuestion
        )
        // A row that waits for the yes is the only thing that makes the question.
        assertNull(PassesUiState().pendingClaim)
    }

    @Test
    fun a_quest_row_says_n_of_m_and_the_season_xp() {
        val quest = QuestProgress(
            templateId = "Quest:quest_one",
            itemId = "item-1",
            state = "Active",
            completions = mapOf("quest_one_obj0" to 3),
            bundleGuid = null,
            bucket = null,
            expiry = null
        )
        val text = QuestText(
            name = "Quest_One",
            description = "Damage opponents beyond 50 meters",
            objectives = mapOf("quest_one_obj0" to QuestObjective("quest_one_obj0", "", 10)),
            tags = emptyList(),
            subtype = "None"
        )
        val entry = QuestEntry(
            quest = quest,
            text = text,
            xp = 10_000,
            category = QuestCategory.BATTLE_PASS,
            place = QuestPlace.BATTLE_ROYALE
        )
        val groups = QuestFilters.sections(listOf(entry), QuestFilter.CLOSEST_TO_DONE, 0L)

        val sentence = groups.single().rows.single().sentence
        assertTrue(sentence, sentence.contains("3 of 10"))
        assertTrue(sentence, sentence.contains("10,000 XP"))
        assertEquals("Closest to done. 1 quest.", QuestFilters.resultLine(QuestFilter.CLOSEST_TO_DONE, 1))
    }

    @Test
    fun the_pass_cap_line_is_in_the_build() {
        assertEquals(
            "One XP pool fills every pass you own, each up to its own cap.",
            SeasonXpText.POOL
        )
        assertEquals(
            "LEGO Pass, Winter Wishes, level 22 of 29",
            PassesText.ownedPass("LEGO Pass", "Winter Wishes", 22, 29)
        )
    }

    @Test
    fun the_mode_list_marks_an_island_row_and_starts_it_as_an_island() {
        val island = DiscoverRow("5003-9856-3648", "Star Wars Droid Tycoon", 1200)
        assertTrue(island.isIsland)
        assertTrue(
            DiscoverList.rowSpoken(island).endsWith(DiscoverList.ISLAND_SENTENCE)
        )
        val tap = DiscoverList.tap(island) as DiscoverTap.Launch
        assertTrue("an island row starts as an island", tap.island)
        assertEquals("5003-9856-3648", tap.code)

        val playlist = DiscoverRow("playlist_nobuildbr_solo", "Zero Build", 40)
        assertFalse(playlist.isIsland)
    }

    @Test
    fun the_party_is_read_from_the_live_record() {
        val line = PartyStatusLine.text(
            PartyState(soloParty(), emptyList(), emptyList()),
            me,
            UsualMode()
        )
        // The live record names the playlist and no fill key, so the fill is said
        // as not known. A saved value never stands in for it.
        assertEquals("Mode, Zero Build Solos. Fill not known. Party of one. You are the leader.", line)
    }

    /** The fill control: Fill and NoFill are read from the party record. */
    @Test
    fun the_fill_control_reads_the_party_record() {
        assertNull("a record with no fill says nothing", PartyStatusLine.fillSetting(soloParty(), me))
        assertEquals(Fill.OFF, Fill.byWire("NoFill"))
        assertEquals(Fill.ON, Fill.byWire("Fill"))
        assertEquals("no fill", Fill.OFF.spoken)
        assertEquals("fill on", Fill.ON.spoken)
        assertEquals(Fill.OFF, PartyFill.fillIn("\"meta\":{\"Default:PreferredPrivacy_s\":\"NoFill\"}"))
        assertEquals(Fill.ON, PartyFill.fillIn("\"meta\":{\"Default:PreferredPrivacy_s\":\"Fill\"}"))
        assertNull(PartyFill.fillIn("\"meta\":{}"))
    }

    @Test
    fun one_launch_is_in_flight_at_a_time() {
        LaunchGuard.clear()
        assertTrue("the first launch takes the gate", LaunchGuard.take(1_000L))
        assertFalse("a second tap sends nothing", LaunchGuard.take(1_001L))
        LaunchGuard.release(1_002L)
        assertFalse("the gate stays quiet while the game loads", LaunchGuard.take(1_003L))
        assertTrue(
            "a tap after the quiet time works again",
            LaunchGuard.take(1_002L + LaunchGuard.QUIET_MS)
        )
        LaunchGuard.clear()
    }

    private companion object {
        /** One category with one free reward, in the shape the catalogue sends. */
        const val CATALOGUE = """
{"seasonPass":{"seasonName":"Chapter 7 Season 1","seasonNumber":44,"maxLevel":200,
 "categories":[{"id":"outfits","title":"Outfits","pages":[{"entries":[
   {"type":"Reward",
    "offer":{"id":"offer-1","currency":"AthenaBattleStar","cost":0,"isFreeReward":true},
    "rewards":[{"item":{"name":"Sprite Falls","description":"An outfit.",
      "type":{"name":"Outfit","template":"AthenaCharacter:cid_1"},
      "set":{"name":"Sprites"}}}]}
 ]}]}]}}
"""
    }
}
