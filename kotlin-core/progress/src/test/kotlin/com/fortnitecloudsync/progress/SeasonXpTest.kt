package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The live quests answer on 2026-12-12, trimmed to two quests: one that pays
// 10000 season XP plus a completion token, and one that pays no season XP.
private const val QUESTS = """
{"success":true,"questBundles":[
 {"id":"bundle-1","name":"Marked Bullet","category":"BattlePass","quests":[
  {"unlockedAt":"2026-12-05T14:00:00.000Z","quest":{
    "id":"Quest_S44_BP_BR_C1_04",
    "displayName":"Quest_S44_BP_BR_C1_04",
    "description":"Damage opponents beyond 50 meters",
    "objectives":[{"id":"Quest_S44_BP_BR_C1_04_obj0"}],
    "rewards":[
      {"grantedTemplateId":"AccountResource:athenaseasonalxp","quantity":10000,
       "grantedItem":{"name":"Season XP"}},
      {"grantedTemplateId":"Token:athena_s44_bp_br_markedbullet_token","quantity":1,
       "grantedItem":{"name":"MarkedBullet BP Quests Completion Token"}}]}},
  {"unlockedAt":"2026-12-05T14:00:00.000Z","quest":{
    "id":"Quest_S44_MasteryProgressionTrack_01",
    "description":"Win a match",
    "objectives":[{"id":"Quest_S44_MasteryProgressionTrack_01_obj0"}],
    "rewards":[{"grantedTemplateId":"Token:athena_s44_mastery_token","quantity":1}]}}
 ]}]}
"""

class SeasonXpTest {

    private val xp = SeasonXpApi.parse(QUESTS)!!

    @Test
    fun the_xp_comes_from_the_season_xp_reward_only() {
        assertEquals(1, xp.size)
        assertEquals(10000, xp["quest_s44_bp_br_c1_04"])
    }

    @Test
    fun the_join_ignores_case() {
        assertEquals(10000, SeasonXpApi.of(xp, "Quest_S44_BP_BR_C1_04"))
        assertEquals(10000, SeasonXpApi.of(xp, "quest_s44_bp_br_c1_04"))
        assertEquals(10000, SeasonXpApi.of(xp, "QUEST_S44_BP_BR_C1_04"))
    }

    @Test
    fun a_quest_with_no_xp_reward_says_nothing() {
        assertNull(SeasonXpApi.of(xp, "Quest_S44_MasteryProgressionTrack_01"))
        // A list that did not load says nothing either: no amount is guessed.
        assertNull(SeasonXpApi.of(null, "Quest_S44_BP_BR_C1_04"))
    }

    @Test
    fun the_quest_sentence_carries_the_xp_before_its_state() {
        assertEquals(
            "Quest. Damage opponents beyond 50 meters. 1351 of 2000. 10000 season XP. Not claimed.",
            QuestSentence.of(
                description = "Damage opponents beyond 50 meters",
                progress = "1351 of 2000",
                claimed = false,
                seasonXp = 10000
            )
        )
    }

    @Test
    fun a_quest_without_xp_keeps_its_old_sentence() {
        assertEquals(
            "Quest. Win a match. 0 of 1. Claimed.",
            QuestSentence.of(
                description = "Win a match",
                progress = "0 of 1",
                claimed = true,
                seasonXp = null
            )
        )
    }

    @Test
    fun a_body_that_is_not_a_quest_list_answers_null() {
        assertNull(SeasonXpApi.parse("not json"))
        assertTrue(SeasonXpApi.parse("""{"questBundles":[]}""")!!.isEmpty())
    }
}
