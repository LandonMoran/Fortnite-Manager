package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Quest items copied from live/quests-live.json, 2026-12-12, trimmed to the
// attributes the progress line reads. The values and the states are Epic's own.
private const val LIVE = """
{"profileChanges":[{"profile":{
 "stats":{"attributes":{"level":21,"xp":65471,"book_level":21,"book_xp":65471,
   "accountLevel":6026,"season_num":44,"season":{"numWins":2},
   "tracked_quests":["c79e6b42-044d-4d81-b1d9-30daf63afcd2"]}},
 "items":{
  "01a24d3a-6898-7d95-85dc-c0b304decec7":{"templateId":"Quest:quest_s44_bp_br_c1_04",
   "attributes":{"quest_state":"Active","quest_rarity":"unattainable","level":-1,
     "challenge_bundle_id":"1875d6a6-ee52-4536-aaad-b7798e01c95c",
     "completion_quest_s44_bp_br_c1_04_obj0":1351}},
  "01a24d3a-6898-7ac9-9533-8e49f36f4509":{"templateId":"Quest:quest_s44_bp_br_c1_05",
   "attributes":{"quest_state":"Active","quest_rarity":"unattainable","level":-1,
     "challenge_bundle_id":"1875d6a6-ee52-4536-aaad-b7798e01c95c"}},
  "01a24d3a-6899-7a8f-bbc4-b6dc6fab96dd":{"templateId":"Quest:quest_s44_bp_br_c1_06",
   "attributes":{"quest_state":"Claimed","quest_rarity":"unattainable","level":-1,
     "completion_quest_s44_bp_br_c1_06_obj0":3}},
  "008f53cf-1ea4-48d8-8d76-4bc9486ae101":{"templateId":"Quest:quest_daily_noncombat_31",
   "attributes":{"quest_state":"Active","quest_rarity":"unattainable","level":-1,
     "bucket":"Evergreen_BR_S43_NonCombat",
     "expiry_time":"2026-12-12T14:00:00.000Z",
     "completion_quest_daily_noncombat_31_obj0":2}},
  "01a26801-6f3d-7c83-a2ab-d1f342a3239b":{"templateId":"Quest:quest_s40_ff_ev_search_q02",
   "attributes":{"quest_state":"Active","quest_rarity":"unattainable","level":-1,
     "bucket":"Evergreen_FF_Evolving_Other","expiry_time":"max",
     "completion_quest_s40_ff_ev_search_q02_obj0":2}},
  "0579e4d1-0000-0000-0000-000000000001":{"templateId":"Quest:quest_other_one",
   "attributes":{"quest_state":"Active","quest_rarity":"unattainable","level":-1,
     "completion_quest_other_one_obj0":4}},
  "0579e4d1-0000-0000-0000-000000000002":{"templateId":"Quest:quest_foreign_key",
   "attributes":{"quest_state":"Active","quest_rarity":"unattainable","level":-1,
     "completion_quest_other_one_obj0":4}},
  "0579e4d1-0000-0000-0000-000000000003":{"templateId":"Quest:quest_over_target",
   "attributes":{"quest_state":"Active","quest_rarity":"unattainable","level":-1,
     "completion_quest_over_target_obj0":12}},
  "0579e4d1-0000-0000-0000-000000000004":{"templateId":"Quest:quest_blastberry_discover",
   "attributes":{"quest_state":"Active","quest_rarity":"unattainable","level":-1,
     "completion_quest_blastberry_discover_impossible":0,
     "completion_quest_blastberry_discover_tiltedtowers":1,
     "completion_quest_blastberry_discover_pleasantpark":1,
     "completion_quest_blastberry_discover_pool":0}}
 }}}]}
"""

// The live fn-api.cc answer for quest_s44_bp_br_c1_04, 2026-12-12.
private const val TEXT_C1_04 = """
{"name":"Quest_S44_BP_BR_C1_04","description":"Damage opponents beyond 50 meters",
 "type":"AthenaChallengeBundleQuest","subtype":"None",
 "objectives":{"quest_s44_bp_br_c1_04_obj0":
   {"description":null,"hudDescription":null,"count":2000}},
 "rewards":null,"source":"athena"}
"""

// The live answer for quest_daily_noncombat_31, 2026-12-12.
private const val TEXT_DAILY_31 = """
{"name":"Search chests","description":"Search chests","type":"AthenaDailyQuest",
 "objectives":{"quest_daily_noncombat_31_obj0":{"description":null,"count":5}},
 "rewards":null}
"""

// The live answer for quest_s40_ff_ev_search_q02, 2026-12-12. The name carries
// an image tag, so the tag must not be read out.
private const val TEXT_SEARCH_Q02 = """
{"name":"<img id=\"BlitzEvergreenTier2\"/> Search Golden Chests or Rare Chests",
 "description":"<img id=\"BlitzEvergreenTier2\"/> Search Golden Chests or Rare Chests",
 "type":"AthenaDailyQuest","subtype":"Autofill",
 "objectives":{"quest_s40_ff_ev_search_q02_obj0":
   {"description":null,"count":7,"displayStage":2,"displayMaxStage":3}},
 "rewards":null}
"""

class QuestProgressLineTest {

    private val progress = AthenaProgress.parse(LIVE)!!

    private fun quest(name: String) =
        progress.quests.first { it.templateId == "Quest:$name" }

    private fun text(body: String) = QuestTextApi.parse(body)!!

    @Test
    fun a_live_quest_reads_its_own_number_against_the_live_target() {
        val quest = quest("quest_s44_bp_br_c1_04")

        assertEquals(1351, quest.completed)
        assertEquals("1,351 of 2,000 done, 68 percent", quest.progressLine(text(TEXT_C1_04)))
    }

    @Test
    fun no_text_says_progress_not_available_instead_of_a_wrong_number() {
        val quest = quest("quest_s44_bp_br_c1_04")

        assertNull("the target is not in the profile", quest.progressLine(null))
        assertEquals("progress not available", ProgressText.NOT_AVAILABLE)
    }

    @Test
    fun a_quest_with_no_completion_key_reads_zero_of_the_target() {
        val quest = quest("quest_s44_bp_br_c1_05")

        assertTrue(quest.ownCompletions().isEmpty())
        assertEquals("0 of 2,000 done, 0 percent", quest.progressLine(text(TEXT_C1_04)))
    }

    @Test
    fun no_completion_key_and_no_text_is_not_a_number() {
        val quest = quest("quest_s44_bp_br_c1_05")

        assertNull(quest.progressLine(null))
    }

    @Test
    fun a_claimed_quest_reads_done() {
        val quest = quest("quest_s44_bp_br_c1_06")

        assertEquals("done", quest.progressLine(text(TEXT_C1_04)))
        assertTrue(quest.claimed)
    }

    @Test
    fun a_key_that_names_another_quest_is_not_this_quests_progress() {
        val foreign = quest("quest_foreign_key")

        assertTrue("the key belongs to another quest", foreign.ownCompletions().isEmpty())
        assertEquals(0, foreign.completed)
        assertNull(foreign.progressLine(null))
    }

    @Test
    fun a_daily_quest_reads_the_number_epic_stored() {
        val quest = quest("quest_daily_noncombat_31")

        assertEquals("2 of 5 done, 40 percent", quest.progressLine(text(TEXT_DAILY_31)))
    }

    @Test
    fun a_quest_that_ran_past_its_target_is_capped_at_the_target() {
        val quest = progress.quests.first { it.templateId == "Quest:quest_over_target" }
        val over = text("""{"name":"Over","objectives":{"quest_over_target_obj0":{"count":10}}}""")

        assertEquals("10 of 10 done, 100 percent", quest.progressLine(over))
    }

    @Test
    fun the_hidden_impossible_objective_is_not_counted() {
        val quest = progress.quests.first { it.templateId == "Quest:quest_blastberry_discover" }
        val body = """{"name":"Discover named locations","objectives":{
            "quest_blastberry_discover_impossible":{"count":9001},
            "quest_blastberry_discover_tiltedtowers":{"count":1},
            "quest_blastberry_discover_pleasantpark":{"count":1},
            "quest_blastberry_discover_pool":{"count":1}}}"""

        assertEquals("2 of 3 done, 67 percent", quest.progressLine(text(body)))
    }

    @Test
    fun a_multi_stage_daily_quest_reads_the_live_number() {
        val quest = quest("quest_s40_ff_ev_search_q02")

        assertEquals("2 of 7 done, 29 percent", quest.progressLine(text(TEXT_SEARCH_Q02)))
    }

    @Test
    fun the_image_tag_in_a_live_name_is_not_read_out() {
        val words = text(TEXT_SEARCH_Q02)

        assertEquals("Search Golden Chests or Rare Chests", words.name)
        assertEquals("Search Golden Chests or Rare Chests", words.description)
        assertTrue(!words.name.contains("<"))
    }
}
