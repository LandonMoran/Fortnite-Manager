package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * The spoken truth of the quest screen: the real reset time, a started quest
 * that has any progress, the real stage of a multi-stage quest, a group mark
 * taken from the quest's own data, and the age of an old read.
 */
class QuestTruthSpeechTest {

    private val now = 1_800_000_000_000L

    private fun inHours(hours: Long): String =
        Instant.ofEpochMilli(now + hours * 3_600_000L).toString()

    private fun quest(
        id: String,
        expiry: String? = null,
        completions: Map<String, Int> = emptyMap(),
        bucket: String? = null,
        state: String = "Active"
    ) = QuestProgress(
        templateId = "Quest:$id",
        itemId = "item-$id",
        state = state,
        completions = completions,
        bundleGuid = null,
        bucket = bucket,
        expiry = expiry
    )

    private fun entry(
        id: String,
        expiry: String? = null,
        completions: Map<String, Int> = emptyMap(),
        text: QuestText? = null,
        bucket: String? = null
    ) = QuestEntry(
        quest = quest(id, expiry, completions, bucket),
        text = text,
        xp = 5_000,
        category = QuestCategories.of(bucket, null, "Quest:$id", text),
        place = QuestPlaces.of(bucket, null, "Quest:$id", text)
    )

    // 16. The reset time comes from the profile's own expiry_time.
    @Test
    fun resets_soon_says_the_real_time_left_and_never_a_typed_in_number() {
        val entries = listOf(
            entry("daily_a", expiry = inHours(3)),
            entry("daily_b", expiry = inHours(30))
        )

        val section = QuestFilters.sections(entries, QuestFilter.RESETS_SOON, now).single()

        assertTrue("the real first reset is not said: ${section.name}", section.name.contains("The first resets in 3 hours."))
        assertFalse("a fixed window is said as the time", section.name.contains("2 days"))
        assertEquals(2, section.rows.size)
    }

    @Test
    fun resets_soon_uses_the_earliest_expiry_not_the_order_it_was_given() {
        val entries = listOf(
            entry("daily_b", expiry = inHours(30)),
            entry("daily_a", expiry = inHours(3))
        )

        val section = QuestFilters.sections(entries, QuestFilter.RESETS_SOON, now).single()

        assertTrue(section.rows.first().templateId.endsWith("daily_a"))
        assertTrue(section.name.contains("3 hours"))
    }

    // 17. Any completion above zero is started.
    @Test
    fun only_started_counts_a_quest_with_any_progress_even_without_text() {
        val started = entry(
            "quest_started",
            completions = mapOf("quest_started_obj0" to 1)
        )
        val untouched = entry("quest_untouched")

        val rows = QuestFilters.sections(listOf(started, untouched), QuestFilter.ONLY_STARTED, now)
            .flatMap { it.rows }
            .map { it.templateId }

        assertEquals(listOf("Quest:quest_started"), rows)
    }

    // 18. A multi-stage quest names its real stage.
    @Test
    fun a_multi_stage_quest_names_the_stage_it_is_on() {
        val text = QuestTextApi.parse(
            """{"name":"Search Golden Chests","description":"Search Golden Chests",
               "objectives":{"q_obj0":{"description":null,"count":7,
               "displayStage":2,"displayMaxStage":3}}}"""
        )!!

        assertEquals("Stage 2 of 3.", text.stageLine())
        val row = entry("search", text = text).sentence()
        assertTrue("the stage is not in the row: $row", row.contains("Stage 2 of 3"))
        assertFalse("stage one is said for a stage two quest", row.contains("Stage 1"))
    }

    @Test
    fun a_quest_with_no_stage_data_says_no_stage_at_all() {
        val text = QuestTextApi.parse(
            """{"name":"Search chests","objectives":{"q_obj0":{"description":null,"count":5}}}"""
        )!!

        assertNull(text.stageLine())
        assertFalse(entry("chest", text = text).sentence().contains("Stage"))
    }

    @Test
    fun a_last_stage_is_named_the_same_way() {
        val text = QuestTextApi.parse(
            """{"name":"Search Golden Chests","objectives":{"q_obj0":
               {"description":null,"count":7,"displayStage":3,"displayMaxStage":3}}}"""
        )!!

        assertEquals("Stage 3.", text.stageLine())
    }

    // 19. The word "character" in a quest's text is not a Battle Pass mark.
    @Test
    fun a_quest_that_merely_mentions_a_character_is_not_a_battle_pass_quest() {
        val text = QuestTextApi.parse(
            """{"name":"Defeat a character in the storm",
               "description":"Defeat a character in the storm",
               "objectives":{"q_obj0":{"description":"Defeat a character","count":1}}}"""
        )!!

        val category = QuestCategories.of(null, null, "Quest:quest_wild_01", text)

        assertFalse("a word in the text made it a Battle Pass quest", category == QuestCategory.BATTLE_PASS)
        assertEquals(QuestCategory.OTHER, category)
    }

    @Test
    fun a_real_battle_pass_quest_keeps_its_group() {
        val category = QuestCategories.of(
            null,
            null,
            "Quest:quest_s44_bp_br_c1_04",
            QuestTextApi.parse("""{"name":"Search chests"}""")
        )

        assertEquals(QuestCategory.BATTLE_PASS, category)
    }

    // 7. An old read carries its age.
    @Test
    fun an_old_read_says_when_it_was_read() {
        assertEquals("Read less than a minute ago.", QuestFilters.readAgeText(now, now - 10_000L))
        assertEquals("Read 1 minute ago.", QuestFilters.readAgeText(now, now - 60_000L))
        assertEquals("Read 4 minutes ago.", QuestFilters.readAgeText(now, now - 4 * 60_000L))
        assertEquals("Read 2 hours ago.", QuestFilters.readAgeText(now, now - 2 * 3_600_000L))
        assertEquals("", QuestFilters.readAgeText(now, 0L))
    }
}
