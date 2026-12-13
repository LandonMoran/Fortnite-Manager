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
    fun the_join_ignores_case_and_the_quest_prefix() {
        assertEquals(10000, SeasonXpApi.of(xp, "Quest_S44_BP_BR_C1_04"))
        assertEquals(10000, SeasonXpApi.of(xp, "quest_s44_bp_br_c1_04"))
        assertEquals(10000, SeasonXpApi.of(xp, "QUEST_S44_BP_BR_C1_04"))
        // The profile's own template id carries the prefix; the XP service does not.
        assertEquals(10000, SeasonXpApi.of(xp, "Quest:quest_s44_bp_br_c1_04"))
    }

    @Test
    fun a_quest_with_no_xp_reward_says_nothing() {
        assertNull(SeasonXpApi.of(xp, "Quest_S44_MasteryProgressionTrack_01"))
        // A list that did not load says nothing either: no amount is guessed.
        assertNull(SeasonXpApi.of(null, "Quest_S44_BP_BR_C1_04"))
    }

    @Test
    fun the_quest_sentence_carries_the_xp_after_the_progress() {
        assertEquals(
            "Damage opponents beyond 50 meters. 1,351 of 2,000 done, 68 percent. " +
                "10,000 XP.",
            QuestSentence.of(
                description = "Damage opponents beyond 50 meters",
                target = QuestTarget(1351, 2000),
                xp = 10_000,
                claimed = false
            )
        )
    }

    @Test
    fun a_quest_without_xp_keeps_its_progress_sentence() {
        assertEquals(
            "Win a match. 0 of 1 done, 0 percent.",
            QuestSentence.of(
                description = "Win a match",
                target = QuestTarget(0, 1),
                xp = null,
                claimed = false
            )
        )
        // A finished quest says Done, whatever number the profile still holds.
        assertEquals(
            "Win a match. Done.",
            QuestSentence.of("Win a match", QuestTarget(1, 1), null, claimed = true)
        )
        assertEquals(
            "Win a match. Done.",
            QuestSentence.of("Win a match", null, null, claimed = true)
        )
    }

    @Test
    fun a_quest_row_never_says_claimed() {
        val sentences = listOf(
            QuestSentence.of("Win a match", QuestTarget(0, 1), 10_000, claimed = false),
            QuestSentence.of("Win a match", QuestTarget(1, 1), 10_000, claimed = true),
            QuestSentence.of("Win a match", QuestTarget(1, 1), 10_000, claimed = true, xpPaid = true)
        )
        sentences.forEach { sentence ->
            assertTrue(sentence, !sentence.contains("claim", ignoreCase = true))
        }
    }

    @Test
    fun paid_xp_is_said_in_one_short_sentence_after_the_amount() {
        assertEquals(
            "Win a match. Done. 10,000 XP. XP paid.",
            QuestSentence.of("Win a match", QuestTarget(1, 1), 10_000, claimed = true, xpPaid = true)
        )
        // A quest still open is never said to be paid.
        assertEquals(
            "Win a match. 0 of 1 done, 0 percent. 10,000 XP.",
            QuestSentence.of("Win a match", QuestTarget(0, 1), 10_000, claimed = false, xpPaid = true)
        )
        // No amount is known, so nothing is said to be paid.
        assertEquals(
            "Win a match. Done.",
            QuestSentence.of("Win a match", QuestTarget(1, 1), null, claimed = true, xpPaid = true)
        )
    }

    @Test
    fun a_body_that_is_not_a_quest_list_answers_null() {
        assertNull(SeasonXpApi.parse("not json"))
        assertTrue(SeasonXpApi.parse("""{"questBundles":[]}""")!!.isEmpty())
    }
}
