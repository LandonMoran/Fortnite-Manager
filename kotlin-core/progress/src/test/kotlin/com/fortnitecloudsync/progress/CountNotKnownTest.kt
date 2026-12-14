package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Four lines that used to state a number the app was not sent, or that hid where
 * the number came from.
 *
 *  - A quest text with no count no longer becomes a target of 1.
 *  - A cached count that was never saved no longer becomes 0.
 *  - "Resets soon" says it is this app's own two-day rule.
 *  - The level cost says it is this app's own reference figure, not Epic's.
 */
class CountNotKnownTest {

    private val now = Instant.parse("2026-12-12T12:00:00Z").toEpochMilli()

    private fun quest(templateId: String, completions: Map<String, Int> = emptyMap(), expiry: String? = null) =
        QuestProgress(
            templateId = templateId,
            itemId = "guid-$templateId",
            state = "Active",
            completions = completions,
            bundleGuid = null,
            bucket = null,
            expiry = expiry
        )

    /** The objective id is the full completion key, as the quest text carries it. */
    private fun text(count: Int?, id: String) = QuestText(
        name = "Quest_S44_Count",
        description = "Damage opponents beyond 50 meters",
        objectives = mapOf(id to QuestObjective(id, "", count)),
        tags = listOf("QuestCategory.BR.Daily"),
        subtype = "None"
    )

    private fun entry(quest: QuestProgress, words: QuestText?) = QuestEntry(
        quest = quest,
        text = words,
        xp = null,
        category = QuestCategory.WEEKLY,
        place = QuestPlace.BATTLE_ROYALE
    )

    // --- A4: the count is not known, and it is never 1 -----------------------

    @Test
    fun a_text_with_no_count_says_the_count_is_not_known_and_never_one_of_one() {
        val words = text(null, "quest_count_unknown_obj0")
        val row = entry(quest("Quest:quest_count_unknown", mapOf("quest_count_unknown_obj0" to 1)), words)

        assertNull("a count the text did not give is not a target", row.target())
        assertNull(row.fraction)
        assertFalse("no guessed target can make the quest complete", row.complete)
        assertTrue(row.countUnknown)
        assertEquals("Damage opponents beyond 50 meters. The count is not known.", row.sentence())
        assertFalse(row.sentence(), row.sentence().contains(" of "))
        assertFalse(row.sentence(), row.sentence().contains("Completed"))
        // The Quests tab's own progress cell says the same, not a number.
        assertEquals("The count is not known.", row.quest.progressLine(words))
    }

    @Test
    fun a_count_the_text_did_give_still_says_its_fraction() {
        val row = entry(
            quest("Quest:quest_count_known", mapOf("quest_count_known_obj0" to 3)),
            text(2000, "quest_count_known_obj0")
        )

        assertEquals(QuestTarget(3, 2000), row.target())
        assertFalse(row.countUnknown)
        assertEquals("Damage opponents beyond 50 meters. 3 of 2,000.", row.sentence())
    }

    // --- A5: the cached copy keeps an unknown count unknown ------------------

    @Test
    fun a_cached_record_with_no_count_decodes_as_not_known_not_zero() {
        val cached = """
            {"version":1,"quests":{"quest_s44_count":{"n":"Quest_S44_Count",
            "d":"Damage opponents","s":"None","t":[],
            "o":{"quest_s44_count_obj0":{"d":""}}}}}
        """.trimIndent()

        val decoded = FileQuestTextStore.decode(cached)
        val objective = decoded.getValue("quest_s44_count").objectives.getValue("quest_s44_count_obj0")

        assertNull("a count the cache did not hold stays unknown", objective.count)
        val row = entry(
            quest("Quest:quest_s44_count", mapOf("quest_s44_count_obj0" to 1)),
            decoded["quest_s44_count"]
        )
        assertTrue(row.countUnknown)
        assertEquals("Damage opponents. The count is not known.", row.sentence())
    }

    // --- A6: the two-day window is this app's rule --------------------------

    @Test
    fun the_resets_soon_heading_says_the_two_day_window_is_the_apps_own_rule() {
        val inThreeHours = Instant.ofEpochMilli(now + 3L * 60L * 60L * 1000L).toString()
        val row = entry(quest("Quest:quest_s44_weekly", expiry = inThreeHours), null)

        val section = QuestFilters.sections(listOf(row), QuestFilter.RESETS_SOON, now).single()

        assertTrue(
            "the rule is named as the app's own: ${section.name}",
            section.name.startsWith(QuestFilters.RESET_RULE)
        )
        assertTrue(
            "the time comes from expiry_time: ${section.name}",
            section.name.endsWith("The first resets in 3 hours.")
        )
    }

    @Test
    fun the_empty_resets_soon_line_says_the_two_day_window_is_the_apps_own_rule() {
        assertEquals(
            "No weekly or daily quests are due within two days, by this app's own rule.",
            QuestFilters.resultLine(QuestFilter.RESETS_SOON, 0)
        )
    }

    // --- A7: the level cost is the app's figure -----------------------------

    @Test
    fun the_level_cost_says_it_is_the_apps_reference_figure_and_not_epics() {
        val line = LevelXpText.cost(80_000)

        assertEquals(
            "A level costs 80,000 XP this season. " +
                "That is this app's own reference figure, not Epic's.",
            line
        )
    }
}
