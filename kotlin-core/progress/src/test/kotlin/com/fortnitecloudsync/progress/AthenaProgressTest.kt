package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// The real shape of a QueryProfile answer on athena, with fake guids.
private const val ATHENA = """
{"profileChanges":[{"profile":{
 "stats":{"attributes":{
   "level":20,"xp":19175,"accountLevel":6026,"season_num":44,
   "season":{"numWins":7},
   "tracked_quests":["guid-quest-two"]
 }},
 "items":{
  "guid-quest-one":{"templateId":"Quest:quest_s44_bp_br_c1_06","itemId":"guid-quest-one",
   "attributes":{"quest_state":"Active",
     "completion_quest_s44_bp_br_c1_06_obj0":3,
     "completion_quest_s44_bp_br_c1_06_obj1":2,
     "challenge_bundle_id":"bundle-guid-one",
     "bucket":"Sprout_Dailies",
     "expiry_time":"2026-12-20T00:00:00.000Z"}},
  "guid-quest-two":{"templateId":"Quest:quest_s44_br_sproutkeep_redeem_p02_q05","itemId":"guid-quest-two",
   "attributes":{"quest_state":"Active",
     "completion_quest_s44_br_sproutkeep_redeem_p02_q05_obj0":1,
     "expiry_time":"2026-12-13T00:00:00.000Z"}},
  "guid-quest-three":{"templateId":"Quest:quest_s44_claimed_one","itemId":"guid-quest-three",
   "attributes":{"quest_state":"Claimed","completion_quest_s44_claimed_one_obj0":5,
     "expiry_time":"2026-12-11T00:00:00.000Z"}},
  "bundle-guid-one":{"templateId":"ChallengeBundle:Season44_Sprout_Dailies","itemId":"bundle-guid-one",
   "attributes":{}},
  "season-guid":{"templateId":"AthenaSeason:athenaseason44","itemId":"season-guid",
   "attributes":{"level":20,"currency_season_total":19,
     "purchased_offers":[{"offerId":"5B20A4B64DB0CA24180F9FB95EEE4D0B"}]}},
  "leg-guid":{"templateId":"AthenaSeason:junoseason08pass_seasonasset","itemId":"leg-guid",
   "attributes":{"level":20,"currency_season_total":3}}
 }}}]}
"""

class AthenaProgressTest {

    private val progress = AthenaProgress.parse(ATHENA)!!

    @Test
    fun the_level_the_xp_and_the_account_level_are_read_as_epic_stores_them() {
        assertEquals(20, progress.level)
        assertEquals(19175, progress.xp)
        assertEquals(6026, progress.accountLevel)
        assertEquals(44, progress.seasonNumber)
        assertEquals(7, progress.seasonWins)
    }

    @Test
    fun the_lines_say_the_numbers_epic_sent() {
        assertEquals("Level 20", ProgressText.level(20))
        assertEquals("19,175 XP", ProgressText.xp(19175))
        assertEquals("Account level 6,026", ProgressText.accountLevel(6026))
        assertEquals("Season 44", ProgressText.season(44))
        assertEquals("Wins this season: 7", ProgressText.wins(7))
    }

    @Test
    fun a_quest_adds_up_only_the_completion_keys_that_name_it() {
        val quest = progress.quests.first { it.templateId == "Quest:quest_s44_bp_br_c1_06" }

        assertEquals(3, quest.completions["quest_s44_bp_br_c1_06_obj0"])
        assertEquals(2, quest.completions["quest_s44_bp_br_c1_06_obj1"])
        assertEquals(5, quest.completed)
        assertEquals(2, quest.ownCompletions().size)
    }

    @Test
    fun without_the_quest_text_there_is_no_number_to_say() {
        val quest = progress.quests.first { it.templateId == "Quest:quest_s44_bp_br_c1_06" }

        assertEquals(null, quest.progressLine(null))
        assertEquals("progress not available", ProgressText.NOT_AVAILABLE)
    }

    @Test
    fun the_bundle_guid_joins_the_bundle_item_inside_the_same_profile() {
        val quest = progress.quests.first { it.templateId == "Quest:quest_s44_bp_br_c1_06" }

        assertEquals("bundle-guid-one", quest.bundleGuid)
        assertEquals("ChallengeBundle:Season44_Sprout_Dailies", quest.bundleTemplate(progress.bundles))
        assertEquals("Sprout_Dailies", quest.bucket)
        assertEquals("2026-12-20T00:00:00.000Z", quest.expiry)
    }

    @Test
    fun the_tracked_quest_comes_first_then_the_soonest_expiry_then_the_rest() {
        val order = progress.orderedQuests().map { it.templateId }

        assertEquals(
            listOf(
                "Quest:quest_s44_br_sproutkeep_redeem_p02_q05",
                "Quest:quest_s44_bp_br_c1_06",
                "Quest:quest_s44_claimed_one"
            ),
            order
        )
        assertEquals(listOf("guid-quest-two"), progress.trackedQuests)
    }

    @Test
    fun the_battle_pass_item_holds_the_offers_he_claimed_and_his_battle_stars() {
        val item = progress.battlePassItem()!!

        assertEquals(20, item.level)
        assertEquals(19, item.seasonTotal)
        assertEquals(listOf("5B20A4B64DB0CA24180F9FB95EEE4D0B"), item.purchasedOffers)
    }

    @Test
    fun a_key_that_names_another_quest_with_the_same_prefix_is_not_counted() {
        val quest = QuestProgress(
            templateId = "Quest:quest_s44_weekly",
            itemId = "guid-weekly",
            state = "Active",
            completions = mapOf(
                "quest_s44_weekly_obj0" to 2,
                "quest_s44_weekly_w02_q03_obj0" to 3
            ),
            bundleGuid = null,
            bucket = null,
            expiry = null
        )

        assertEquals(mapOf("quest_s44_weekly_obj0" to 2), quest.ownCompletions())
        assertEquals(2, quest.completed)
    }

    @Test
    fun a_quest_outside_the_bundle_has_no_bundle() {
        val quest = progress.quests.first { it.templateId == "Quest:quest_s44_claimed_one" }

        assertEquals(null, quest.bundleGuid)
        assertEquals(null, quest.bundleTemplate(progress.bundles))
        assertTrue(quest.claimed)
    }

    @Test
    fun the_next_level_line_reads_book_level_and_book_xp_and_needs_both() {
        // This profile has book_level and book_xp, so the line is proved.
        val withBook = AthenaProgress.parse(
            """{"profileChanges":[{"profile":{"items":{},"stats":{"attributes":{
                "book_level":22,"book_xp":40602,"season_num":44}}}}]}"""
        )!!

        assertEquals(
            "39,398 XP to level 23. A level costs 80,000 XP this season. That is this app's own reference figure, not Epic's.",
            withBook.nextLevelText
        )
        // This profile has no book_level or book_xp, so there is no line at all.
        assertEquals("", progress.nextLevelText)
    }

    @Test
    fun a_body_that_is_not_a_profile_is_refused_and_says_no_number() {
        assertEquals(null, AthenaProgress.parse("not json"))
        assertEquals(null, AthenaProgress.parse("""{"profileChanges":[]}"""))
    }

    @Test
    fun missing_or_non_map_items_are_a_failed_read_not_an_empty_profile() {
        assertEquals(
            null,
            AthenaProgress.parse("""{"profileChanges":[{"profile":{"stats":{"attributes":{"level":20}}}}]}""")
        )
        assertEquals(
            null,
            AthenaProgress.parse("""{"profileChanges":[{"profile":{"items":"none","stats":{"attributes":{"level":20}}}}]}""")
        )
        assertEquals(
            null,
            AthenaProgress.parse("""{"profileChanges":[{"profile":{"items":{"a":"bad"},"stats":{"attributes":{"level":20}}}}]}""")
        )
    }
}
