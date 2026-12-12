package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Quest ids, buckets and states copied from live/quests-live.json, 2026-12-12.
private fun quest(
    templateId: String,
    bucket: String? = null,
    state: String = "Active",
    completions: Map<String, Int> = emptyMap(),
    bundleGuid: String? = null
) = QuestProgress(
    templateId = templateId,
    itemId = "guid",
    state = state,
    completions = completions,
    bundleGuid = bundleGuid,
    bucket = bucket,
    expiry = null
)

// The live fn-api.cc answer for quest_s44_bp_br_c1_04.
private fun textC1() = QuestTextApi.parse(
    """
    {"name":"Quest_S44_BP_BR_C1_04","description":"Damage opponents beyond 50 meters",
     "objectives":{"quest_s44_bp_br_c1_04_obj0":{"description":null,"count":2000}},
     "rewards":null}
    """
)!!

class QuestListTest {

    // --- The group rule ---------------------------------------------------

    @Test
    fun a_battle_pass_quest_is_read_from_its_bundle() {
        val q = quest(
            "Quest:quest_s44_bp_br_c1_04",
            bundleGuid = "bundle-c1"
        )

        assertEquals(
            QuestGroup.BATTLE_PASS,
            QuestGroups.of(q, "ChallengeBundle:missionbundle_s44_bp_br_c1")
        )
    }

    @Test
    fun the_weekly_story_and_milestone_words_name_their_own_groups() {
        assertEquals(
            QuestGroup.WEEKLY,
            QuestGroups.of(quest("Quest:quest_s44_weekly_w02_q03"), null)
        )
        assertEquals(
            QuestGroup.STORY,
            QuestGroups.of(quest("Quest:quest_s44_story_drop_01_q05"), null)
        )
        assertEquals(
            QuestGroup.MILESTONE,
            QuestGroups.of(
                quest("Quest:quest_figment_milestone_eliminateopponents", "Figment_Milestone_Combat"),
                null
            )
        )
    }

    @Test
    fun an_event_quest_is_read_from_its_bucket_before_its_words() {
        // The bucket says FF Evolving, the words say nothing about an event.
        assertEquals(
            QuestGroup.EVENT,
            QuestGroups.of(quest("Quest:quest_x_search_q02", "Evergreen_FF_Evolving_Other"), null)
        )
        // A daily bonus goal is an event goal, not a daily quest.
        assertEquals(
            QuestGroup.EVENT,
            QuestGroups.of(quest("Quest:quest_ev_dailybonusgoal_04", "DailyEvolvingBonusGoal"), null)
        )
        assertEquals(
            QuestGroup.EVENT,
            QuestGroups.of(quest("Quest:quest_s40_ff_ev_search_q02", null), null)
        )
    }

    @Test
    fun a_daily_quest_is_read_from_its_bucket_or_its_words() {
        assertEquals(
            QuestGroup.DAILY,
            QuestGroups.of(
                quest("Quest:quest_daily_noncombat_31", "Evergreen_BR_S43_NonCombat"),
                null
            )
        )
        // The bucket is the data, and it says sprout dailies.
        assertEquals(
            QuestGroup.DAILY,
            QuestGroups.of(quest("Quest:quest_s44_sproutkeep_p01_q05", "Sprout_Dailies"), null)
        )
    }

    @Test
    fun a_weekly_creative_quest_is_creative_and_not_weekly() {
        val q = quest("Quest:quest_weeklycreative_v1_fs_category_br_q02")

        assertEquals(QuestGroup.CREATIVE, QuestGroups.of(q, null))
    }

    @Test
    fun a_quest_with_no_mark_is_other() {
        assertEquals(
            QuestGroup.OTHER,
            QuestGroups.of(quest("Quest:quest_s44_masteryprogressiontrack_01"), null)
        )
    }

    @Test
    fun only_groups_with_a_quest_are_kept_in_screen_order() {
        val quests = listOf(
            quest("Quest:quest_s44_masteryprogressiontrack_01"),
            quest("Quest:quest_daily_noncombat_31", "Evergreen_BR_S43_NonCombat"),
            quest("Quest:quest_s44_bp_br_c1_04", bundleGuid = "bundle-c1"),
            quest("Quest:quest_figment_milestone_eliminateopponents", "Figment_Milestone_Combat")
        )
        val bundles = mapOf("bundle-c1" to "ChallengeBundle:missionbundle_s44_bp_br_c1")

        val sections = QuestGroups.sections(quests, bundles)

        assertEquals(
            listOf(QuestGroup.BATTLE_PASS, QuestGroup.MILESTONE, QuestGroup.DAILY, QuestGroup.OTHER),
            sections.map { it.group }
        )
        assertEquals(listOf(1, 1, 1, 1), sections.map { it.quests.size })
    }

    // --- The row sentence -------------------------------------------------

    @Test
    fun the_row_says_the_description_the_numbers_and_the_state() {
        assertEquals(
            "Quest. Damage opponents beyond 50 meters. 1351 of 2000. Not claimed.",
            QuestSentence.of("Damage opponents beyond 50 meters", "1351 of 2000", false)
        )
    }

    @Test
    fun a_quest_with_no_text_says_so_and_never_a_number() {
        assertEquals(
            "Quest. No quest text yet. Progress not available. Not claimed.",
            QuestSentence.of(null, ProgressText.NOT_AVAILABLE, false)
        )
    }

    @Test
    fun a_claimed_quest_says_done_and_claimed() {
        assertEquals(
            "Quest. Search chests. Done. Claimed.",
            QuestSentence.of("Search chests", ProgressText.DONE, true)
        )
    }

    @Test
    fun a_template_name_is_not_read_as_words() {
        assertNull("a template name is not a description", QuestSentence.words("Quest_S44_BP_BR_C1_04"))
        assertEquals(
            "Search Golden Chests or Rare Chests",
            QuestSentence.words("Search Golden Chests or Rare Chests")
        )
        assertNull(QuestSentence.words("  "))
    }

    @Test
    fun the_reading_sentence_says_one_thing() {
        assertEquals("Quest. Reading quest text.", QuestSentence.reading())
    }

    // --- The rows the screen draws ---------------------------------------

    @Test
    fun a_row_uses_the_profile_value_and_the_live_target() {
        val quest = quest(
            "Quest:quest_s44_bp_br_c1_04",
            completions = mapOf("quest_s44_bp_br_c1_04_obj0" to 1351)
        )
        val sections = listOf(QuestSection(QuestGroup.BATTLE_PASS, listOf(quest)))

        val groups = QuestList.build(
            sections,
            texts = mapOf("Quest:quest_s44_bp_br_c1_04" to textC1())
        )

        assertEquals("Battle Pass", groups.single().name)
        assertEquals(
            "Quest. Damage opponents beyond 50 meters. 1351 of 2000. Not claimed.",
            groups.single().rows.single().sentence
        )
    }

    @Test
    fun a_row_whose_text_has_not_arrived_says_reading() {
        val quest = quest(
            "Quest:quest_s44_bp_br_c1_04",
            completions = mapOf("quest_s44_bp_br_c1_04_obj0" to 1351)
        )
        val sections = listOf(QuestSection(QuestGroup.BATTLE_PASS, listOf(quest)))

        val groups = QuestList.build(
            sections,
            texts = emptyMap(),
            reading = setOf("Quest:quest_s44_bp_br_c1_04")
        )

        assertEquals("Quest. Reading quest text.", groups.single().rows.single().sentence)
    }

    @Test
    fun a_row_whose_text_failed_says_no_text_and_no_progress() {
        val quest = quest(
            "Quest:quest_s44_bp_br_c1_04",
            completions = mapOf("quest_s44_bp_br_c1_04_obj0" to 1351)
        )
        val sections = listOf(QuestSection(QuestGroup.BATTLE_PASS, listOf(quest)))

        val groups = QuestList.build(
            sections,
            texts = mapOf("Quest:quest_s44_bp_br_c1_04" to null)
        )

        assertEquals(
            "Quest. No quest text yet. Progress not available. Not claimed.",
            groups.single().rows.single().sentence
        )
    }

    @Test
    fun the_count_line_says_the_quests_and_the_groups() {
        val sections = QuestGroups.sections(
            listOf(
                quest("Quest:quest_s44_bp_br_c1_04", bundleGuid = "bundle-c1"),
                quest("Quest:quest_daily_noncombat_31", "Evergreen_BR_S43_NonCombat"),
                quest("Quest:quest_s44_weekly_w02_q03")
            ),
            mapOf("bundle-c1" to "ChallengeBundle:missionbundle_s44_bp_br_c1")
        )
        val groups = QuestList.build(sections, texts = emptyMap())

        assertEquals("3 quests in 3 groups.", QuestList.countLine(groups))

        val one = QuestList.build(
            listOf(QuestSection(QuestGroup.DAILY, listOf(quest("Quest:quest_daily_noncombat_31")))),
            texts = emptyMap()
        )
        assertEquals("1 quest in 1 group.", QuestList.countLine(one))
        assertEquals("", QuestList.countLine(emptyList()))
    }
}
