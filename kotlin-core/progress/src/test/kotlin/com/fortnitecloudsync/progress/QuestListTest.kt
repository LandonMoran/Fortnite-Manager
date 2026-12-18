package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Locale

// The live quest text for quest_s44_bp_br_c1_04, 2026-12-12.
private fun textC1() = QuestTextApi.parse(
    """
    {"name":"Quest_S44_BP_BR_C1_04","description":"Damage opponents beyond 50 meters",
     "objectives":{"quest_s44_bp_br_c1_04_obj0":{"count":2000}},
     "tags":["QuestCategory.BR.S44.BattlePass.MarkedBullet.Drop.02"]}
    """
)!!

private fun text(
    name: String,
    description: String,
    objectiveId: String,
    count: Int,
    tags: List<String> = emptyList()
) = QuestText(
    name = name,
    description = description,
    objectives = mapOf(objectiveId to QuestObjective(objectiveId, "", count)),
    tags = tags,
    subtype = "None"
)

private fun quest(
    templateId: String,
    state: String = "Active",
    completions: Map<String, Int> = emptyMap(),
    bucket: String? = null,
    expiry: String? = null,
    bundleGuid: String? = null
) = QuestProgress(
    templateId = templateId,
    itemId = "guid-" + templateId,
    state = state,
    completions = completions,
    bundleGuid = bundleGuid,
    bucket = bucket,
    expiry = expiry
)

private val NOW = Instant.parse("2026-12-12T12:00:00Z").toEpochMilli()

/*
 * Six real-shaped rows:
 *  - the live C1 quest at 1,358 of 2,000 and 10,000 XP
 *  - a weekly at 3 of 5, which resets in 20 hours
 *  - a story step, not started
 *  - a Reload mastery quest at 4 of 10, resetting in 40 hours
 *  - a Blitz daily at 1 of 3, resetting in 6 hours
 *  - a Surf City quest, not started, with no XP
 *  - a quest whose text names no target
 *  - a claimed quest
 */
private fun entries(): List<QuestEntry> {
    val c1Text = textC1()
    val c1 = QuestEntry(
        quest = quest(
            "Quest:quest_s44_bp_br_c1_04",
            completions = mapOf("quest_s44_bp_br_c1_04_obj0" to 1358)
        ),
        text = c1Text,
        xp = 10_000,
        category = QuestCategories.of(null, null, "Quest:quest_s44_bp_br_c1_04", c1Text),
        place = QuestPlaces.of(null, null, "Quest:quest_s44_bp_br_c1_04", c1Text)
    )

    val weeklyText = text(
        "Weekly, eliminate", "Eliminate opponents", "quest_s44_weekly_w02_q03_obj0", 5,
        listOf("QuestCategory.BR.S44.Weekly")
    )
    val weekly = QuestEntry(
        quest = quest(
            "Quest:quest_s44_weekly_w02_q03",
            completions = mapOf("quest_s44_weekly_w02_q03_obj0" to 3),
            expiry = "2026-12-13T08:00:00.000Z"
        ),
        text = weeklyText,
        xp = 5_000,
        category = QuestCategories.of(null, null, "Quest:quest_s44_weekly_w02_q03", weeklyText),
        place = QuestPlaces.of(null, null, "Quest:quest_s44_weekly_w02_q03", weeklyText)
    )

    val storyText = text("Talk to Aria", "Talk to Aria", "quest_s44_story_drop_01_q05_obj0", 1)
    val story = QuestEntry(
        quest = quest("Quest:quest_s44_story_drop_01_q05"),
        text = storyText,
        xp = null,
        category = QuestCategories.of(null, null, "Quest:quest_s44_story_drop_01_q05", storyText),
        place = QuestPlaces.of(null, null, "Quest:quest_s44_story_drop_01_q05", storyText)
    )

    val reloadText = text(
        "Place top 10 in Reload", "Place top 10 in Reload",
        "quest_s44_reload_map_mastery_q01_obj0", 10
    )
    val reload = QuestEntry(
        quest = quest(
            "Quest:quest_s44_reload_map_mastery_q01",
            completions = mapOf("quest_s44_reload_map_mastery_q01_obj0" to 4),
            expiry = "2026-12-14T04:00:00.000Z"
        ),
        text = reloadText,
        xp = 20_000,
        category = QuestCategories.of(null, null, "Quest:quest_s44_reload_map_mastery_q01", reloadText),
        place = QuestPlaces.of(null, null, "Quest:quest_s44_reload_map_mastery_q01", reloadText)
    )

    val blitzText = text(
        "Open chests", "Open chests in Blitz", "quest_s44_blitz_q01_obj0", 3,
        listOf("QuestCategory.BR.S44.Daily")
    )
    val blitz = QuestEntry(
        quest = quest(
            "Quest:quest_s44_blitz_q01",
            completions = mapOf("quest_s44_blitz_q01_obj0" to 1),
            bucket = "Evergreen_BR_S44_Daily",
            expiry = "2026-12-12T18:00:00.000Z"
        ),
        text = blitzText,
        xp = 1_500,
        category = QuestCategories.of("Evergreen_BR_S44_Daily", null, "Quest:quest_s44_blitz_q01", blitzText),
        place = QuestPlaces.of("Evergreen_BR_S44_Daily", null, "Quest:quest_s44_blitz_q01", blitzText)
    )

    val islandText = text(
        "Visit Surf City", "Visit Surf City", "quest_surf_city_q01_obj0", 1
    )
    val island = QuestEntry(
        quest = quest("Quest:quest_surf_city_q01"),
        text = islandText,
        xp = null,
        category = QuestCategories.of(null, null, "Quest:quest_surf_city_q01", islandText),
        place = QuestPlaces.of(null, null, "Quest:quest_surf_city_q01", islandText)
    )

    // A quest whose text carries no objective and no description: no target.
    val unknownText = QuestText("Unknown Quest", "", emptyMap(), emptyList(), "None")
    val unknown = QuestEntry(
        quest = quest("Quest:quest_unknown_target"),
        text = unknownText,
        xp = null,
        category = QuestCategory.OTHER,
        place = QuestPlace.OTHER
    )

    val claimedText = text("Search chests", "Search chests", "quest_s44_bp_br_c1_06_obj0", 3)
    val claimed = QuestEntry(
        quest = quest(
            "Quest:quest_s44_bp_br_c1_06",
            state = "Claimed",
            completions = mapOf("quest_s44_bp_br_c1_06_obj0" to 3)
        ),
        text = claimedText,
        xp = 10_000,
        category = QuestCategories.of(null, null, "Quest:quest_s44_bp_br_c1_06", claimedText),
        place = QuestPlaces.of(null, null, "Quest:quest_s44_bp_br_c1_06", claimedText)
    )

    return listOf(c1, weekly, story, reload, blitz, island, unknown, claimed)
}

private fun ids(rows: List<QuestGroupRows>): List<String> =
    rows.flatMap { group -> group.rows.map { it.templateId } }

class QuestListTest {

    // --- The seven filters, their order and their one control ---------------

    @Test
    fun the_seven_filters_read_out_in_his_order_and_the_default_is_closest_to_done() {
        assertEquals(
            listOf(
                "Closest to done",
                "Most XP first",
                "By group",
                "Only started",
                "Not started",
                "Where you play",
                "Resets soon"
            ),
            QuestFilter.labels()
        )
        assertEquals(7, QuestFilter.values().size)
        assertEquals(QuestFilter.CLOSEST_TO_DONE, QuestFilter.default)
        assertEquals(QuestFilter.CLOSEST_TO_DONE, QuestFilter.of(null))
        assertEquals(QuestFilter.RESETS_SOON, QuestFilter.of("RESETS_SOON"))
        assertEquals(QuestFilter.BY_GROUP, QuestFilter.ofSpoken("By group"))
    }

    @Test
    fun closest_to_done_sorts_by_the_share_filled_and_puts_no_target_last() {
        val rows = QuestFilters.sections(entries(), QuestFilter.CLOSEST_TO_DONE, NOW)

        assertEquals(1, rows.size)
        assertEquals("", rows.single().name)

        // The share, highest first; a done quest after the ones he can finish;
        // a quest with no target last. No row is dropped.
        val order = ids(rows)
        assertEquals(entries().size, order.size)
        assertEquals("Quest:quest_s44_bp_br_c1_04", order[0]) // 1,358 of 2,000, 68 percent
        assertEquals("Quest:quest_s44_weekly_w02_q03", order[1]) // 3 of 5, 60 percent
        assertEquals("Quest:quest_s44_reload_map_mastery_q01", order[2]) // 4 of 10, 40 percent
        assertEquals("Quest:quest_s44_blitz_q01", order[3]) // 1 of 3, 33 percent
        assertEquals("Quest:quest_s44_bp_br_c1_06", order[order.size - 2]) // claimed, done
        assertEquals("Quest:quest_unknown_target", order.last()) // no target, no progress
    }

    @Test
    fun one_row_says_the_count_then_the_xp() {
        val rows = QuestFilters.sections(entries(), QuestFilter.CLOSEST_TO_DONE, NOW)
        val sentence = rows.first().rows.first().sentence

        assertEquals(
            "Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP.",
            sentence
        )
    }

    @Test
    fun a_finished_quest_keeps_its_fraction_says_completed_then_its_xp() {
        val done = entries().first { it.templateId == "Quest:quest_s44_bp_br_c1_06" }
        val sentence = done.sentence()

        // A done quest keeps its 5 of 5, and the word comes after the fraction.
        assertEquals("Search chests. 3 of 3. Completed. 10,000 XP.", sentence)
        assertFalse(sentence, sentence.contains("claim", ignoreCase = true))

        // A quest at its target that the profile still calls Active is complete too.
        val atTarget = QuestEntry(
            quest = quest(
                "Quest:quest_at_target",
                completions = mapOf("quest_at_target_obj0" to 5)
            ),
            text = text("Eliminate opponents", "Eliminate opponents", "quest_at_target_obj0", 5),
            xp = 5_000,
            category = QuestCategory.OTHER,
            place = QuestPlace.OTHER
        )
        assertEquals("Eliminate opponents. 5 of 5. Completed. 5,000 XP.", atTarget.sentence())
        assertTrue(atTarget.complete)
    }

    @Test
    fun no_row_of_any_filter_says_claimed_done_percent_or_xp_paid() {
        QuestFilter.values().forEach { filter ->
            QuestFilters.sections(entries(), filter, NOW)
                .flatMap { it.rows }
                .forEach { row ->
                    val words = row.sentence
                    assertFalse(filter.spoken, words.contains("claim", ignoreCase = true))
                    assertFalse(filter.spoken, words.contains("done", ignoreCase = true))
                    assertFalse(filter.spoken, words.contains("percent", ignoreCase = true))
                    assertFalse(filter.spoken, words.contains("XP paid", ignoreCase = true))
                }
        }
    }

    @Test
    fun the_four_of_five_example_reads_exactly_as_he_wrote_it() {
        assertEquals("4 of 5", QuestTarget(4, 5).line())
    }

    @Test
    fun most_xp_first_puts_the_biggest_reward_on_top_and_the_rows_without_xp_last() {
        val rows = QuestFilters.sections(entries(), QuestFilter.MOST_XP_FIRST, NOW)
        val order = ids(rows)

        assertEquals("Quest:quest_s44_reload_map_mastery_q01", order[0]) // 20,000
        assertEquals("Quest:quest_s44_bp_br_c1_04", order[1]) // 10,000
        assertEquals("Quest:quest_s44_bp_br_c1_06", order[2]) // 10,000, claimed
        assertEquals("Quest:quest_s44_weekly_w02_q03", order[3]) // 5,000
        assertEquals("Quest:quest_s44_blitz_q01", order[4]) // 1,500
        assertEquals("Quest:quest_unknown_target", order.last()) // no XP, no target
        // No row was dropped.
        assertEquals(entries().size, order.size)
    }

    @Test
    fun by_group_only_draws_the_groups_that_hold_a_quest_in_this_order() {
        val rows = QuestFilters.sections(entries(), QuestFilter.BY_GROUP, NOW)

        assertEquals(
            listOf("Battle Pass", "Story", "Reload map mastery", "Weekly", "Other"),
            rows.map { it.name }
        )
        // Every quest is in exactly one group.
        assertEquals(entries().size, rows.sumOf { it.rows.size })
        assertEquals(rows.sumOf { it.rows.size }, ids(rows).distinct().size)
    }

    @Test
    fun the_group_names_read_as_he_chose_them() {
        assertEquals(
            listOf(
                "Battle Pass", "Story", "Map Mastery", "Reload map mastery",
                "Weekly", "Creative weekly", "Mobile app", "Sprite and mastery",
                "Events", "Other"
            ),
            QuestCategory.values().map { it.label }
        )
    }

    @Test
    fun a_group_is_read_from_the_tags_the_bucket_and_the_template() {
        fun category(id: String, bucket: String? = null, tags: List<String> = emptyList()) =
            QuestCategories.of(bucket, null, "Quest:$id", QuestText("", "", emptyMap(), tags, "None"))

        assertEquals(QuestCategory.BATTLE_PASS, category("quest_s44_bp_br_c1_04"))
        assertEquals(QuestCategory.STORY, category("quest_s44_story_01"))
        assertEquals(QuestCategory.MAP_MASTERY, category("quest_s44_mapmastery_01"))
        assertEquals(QuestCategory.RELOAD_MASTERY, category("quest_s44_reload_map_mastery_01"))
        assertEquals(QuestCategory.WEEKLY, category("quest_s44_weekly_01"))
        assertEquals(QuestCategory.CREATIVE_WEEKLY, category("quest_weeklycreative_v1_q02"))
        assertEquals(QuestCategory.MOBILE_APP, category("quest_mobileapp_01"))
        assertEquals(QuestCategory.SPRITE, category("quest_sprite_01"))
        assertEquals(QuestCategory.EVENTS, category("quest_s44_ff_ev_01"))
        assertEquals(QuestCategory.OTHER, category("quest_s44_other_01"))
        // The live tag carries the group even when the id does not.
        assertEquals(
            QuestCategory.BATTLE_PASS,
            category("quest_x", tags = listOf("QuestCategory.BR.S44.BattlePass.MarkedBullet.Drop.02"))
        )
        // A daily quest is not a weekly quest.
        assertEquals(QuestCategory.OTHER, category("quest_daily_noncombat_31", "Evergreen_BR_S43_NonCombat"))
    }

    @Test
    fun only_started_keeps_the_rows_above_zero_and_below_the_target() {
        val rows = QuestFilters.sections(entries(), QuestFilter.ONLY_STARTED, NOW)
        val order = ids(rows)

        assertEquals(4, order.size)
        assertTrue(order.contains("Quest:quest_s44_bp_br_c1_04"))
        assertTrue(order.contains("Quest:quest_s44_weekly_w02_q03"))
        assertTrue(order.contains("Quest:quest_s44_reload_map_mastery_q01"))
        assertTrue(order.contains("Quest:quest_s44_blitz_q01"))
        assertFalse("a claimed quest is not started", order.contains("Quest:quest_s44_bp_br_c1_06"))
        assertFalse("a zero quest is not started", order.contains("Quest:quest_s44_story_drop_01_q05"))
    }

    @Test
    fun not_started_keeps_the_zero_rows_and_never_the_claimed() {
        val rows = QuestFilters.sections(entries(), QuestFilter.NOT_STARTED, NOW)
        val order = ids(rows)

        assertEquals(3, order.size)
        assertTrue(order.contains("Quest:quest_s44_story_drop_01_q05"))
        assertTrue(order.contains("Quest:quest_surf_city_q01"))
        assertTrue(order.contains("Quest:quest_unknown_target"))
        assertFalse(order.contains("Quest:quest_s44_bp_br_c1_04"))
        assertFalse(order.contains("Quest:quest_s44_bp_br_c1_06"))
    }

    @Test
    fun where_you_play_names_the_place_and_the_island_from_the_data() {
        val rows = QuestFilters.sections(entries(), QuestFilter.WHERE_YOU_PLAY, NOW)

        assertEquals(listOf("Battle Royale", "Reload", "Blitz", "Surf City", "Other places"),
            rows.map { it.name })
        assertTrue(ids(rows).contains("Quest:quest_s44_blitz_q01"))
        assertTrue(ids(rows).contains("Quest:quest_surf_city_q01"))
        assertTrue(ids(rows).contains("Quest:quest_s44_reload_map_mastery_q01"))
    }

    @Test
    fun resets_soon_keeps_the_weekly_and_the_daily_inside_two_days_soonest_first() {
        val rows = QuestFilters.sections(entries(), QuestFilter.RESETS_SOON, NOW)
        val order = ids(rows)

        assertEquals(
            listOf("Quest:quest_s44_blitz_q01", "Quest:quest_s44_weekly_w02_q03"),
            order
        )
        assertFalse("a mastery quest is neither weekly nor daily",
            order.contains("Quest:quest_s44_reload_map_mastery_q01"))
    }

    @Test
    fun an_empty_result_says_what_the_filter_shows() {
        // Every quest is done, so Only started has nothing to show.
        val done = entries().map { entry ->
            entry.copy(quest = entry.quest.copy(state = "Claimed"))
        }
        assertEquals(emptyList<QuestGroupRows>(), QuestFilters.sections(done, QuestFilter.ONLY_STARTED, NOW))
        assertEquals("No quests match Only started.", QuestFilters.resultLine(QuestFilter.ONLY_STARTED, 0))
        assertEquals(
            "No weekly or daily quests are due within two days, by this app's own rule.",
            QuestFilters.resultLine(QuestFilter.RESETS_SOON, 0)
        )

        // Nothing at all is still an empty list, not a crash.
        assertEquals(emptyList<QuestGroupRows>(), QuestFilters.sections(emptyList(), QuestFilter.CLOSEST_TO_DONE, NOW))
        assertEquals("Closest to done. 298 quests.", QuestFilters.resultLine(QuestFilter.CLOSEST_TO_DONE, 298))
        assertEquals("298 quests.", QuestFilters.totalLine(298))
    }

    @Test
    fun a_reset_one_minute_away_says_one_minute_not_one_minutes() {
        assertEquals(
            "The first resets in 1 minute.",
            QuestFilters.resetInText(NOW + 60_000L, NOW)
        )
        assertEquals(
            "The first resets in 2 minutes.",
            QuestFilters.resetInText(NOW + 120_000L, NOW)
        )
    }

    @Test
    fun a_quest_with_no_target_says_no_fraction_and_no_guess() {
        val entry = entries().first { it.templateId == "Quest:quest_unknown_target" }
        val sentence = entry.sentence()

        assertNull(entry.target())
        // The quest text, and nothing that could be mistaken for a count.
        assertEquals("Unknown Quest.", sentence)
        assertFalse(sentence, sentence.contains(" of "))
        assertEquals("Other", entry.category.label)
    }

    @Test
    fun a_quest_with_no_xp_says_nothing_about_xp() {
        val entry = entries().first { it.templateId == "Quest:quest_s44_story_drop_01_q05" }
        val sentence = entry.sentence()

        assertNull(entry.xp)
        assertEquals("Talk to Aria. 0 of 1.", sentence)
        assertFalse(sentence, sentence.contains("XP"))
        assertFalse(sentence, sentence.contains("claim", ignoreCase = true))
    }

    @Test
    fun a_step_is_done_or_not_done_and_never_adds_its_raw_value() {
        val step = quest(
            "Quest:quest_step",
            completions = mapOf("quest_step_obj0" to 5)
        )
        val words = text("Step", "Step", "quest_step_obj0", 1)

        assertEquals(QuestTarget(1, 1), step.targetOf(words))
    }

    @Test
    fun the_age_line_says_how_old_the_numbers_are_and_that_an_old_list_is_old() {
        assertEquals("", QuestFilters.ageText(NOW, 0L))
        assertEquals("Updated less than a minute ago.", QuestFilters.ageText(NOW, NOW - 30_000L))
        assertEquals("Updated 1 minute ago.", QuestFilters.ageText(NOW, NOW - 60_000L))
        assertEquals(
            "This list is old. Updated 3 minutes ago.",
            QuestFilters.ageText(NOW, NOW - 180_000L)
        )
        assertEquals(
            "This list is old. Updated 1 hour ago.",
            QuestFilters.ageText(NOW, NOW - 3_600_000L)
        )
    }

    // --- The real reply shape with all 298 active quests --------------------

    @Test
    fun the_real_reply_with_298_active_quests_keeps_every_quest_in_every_filter() {
        val progress = AthenaProgress.parse(liveProfile(298))!!
        assertEquals(298, progress.quests.size)
        assertTrue("all 298 are open", progress.quests.all { it.state == "Active" })

        val c1 = textC1()
        val entries = QuestCatalogue.entries(
            progress,
            texts = { id ->
                if (id.equals("Quest:quest_s44_bp_br_c1_04", ignoreCase = true)) c1 else null
            },
            xp = mapOf("quest_s44_bp_br_c1_04" to 10_000),
            // This test is the profile, the filters and the rows. The one quest
            // with text here is the row it reads; the drop rule has its own test.
            dropWithoutText = false
        )
        assertEquals(298, entries.size)

        val row = QuestFilters.sections(entries, QuestFilter.CLOSEST_TO_DONE, NOW)
            .flatMap { it.rows }
            .first { it.templateId == "Quest:quest_s44_bp_br_c1_04" }
        assertEquals(
            "Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP.",
            row.sentence
        )

        // No filter adds a row, and the two complete views keep all 298.
        QuestFilter.values().forEach { filter ->
            val rows = QuestFilters.sections(entries, filter, NOW)
            assertTrue(filter.spoken, rows.sumOf { it.rows.size } <= 298)
            assertEquals(filter.spoken, rows.sumOf { it.rows.size }, ids(rows).distinct().size)
        }
        assertEquals(298, QuestFilters.sections(entries, QuestFilter.CLOSEST_TO_DONE, NOW)
            .sumOf { it.rows.size })
        assertEquals(298, QuestFilters.sections(entries, QuestFilter.BY_GROUP, NOW)
            .sumOf { it.rows.size })

        // No spoken row carries a template name or an underscore.
        QuestFilters.sections(entries, QuestFilter.BY_GROUP, NOW)
            .flatMap { it.rows }
            .forEach { spoken ->
                assertFalse(spoken.sentence, spoken.sentence.contains("_"))
                assertFalse(spoken.sentence, spoken.sentence.contains("quest_", ignoreCase = true))
                assertFalse(spoken.sentence, spoken.sentence.contains("claim", ignoreCase = true))
            }
    }
}

/** A QueryProfile answer on athena in the reply's own shape, with 298 active quests. */
private fun liveProfile(count: Int): String {
    val templates = listOf(
        "Quest:quest_s44_story_",
        "Quest:quest_s44_mapmastery_",
        "Quest:quest_s44_reload_mastery_",
        "Quest:quest_s44_weekly_",
        "Quest:quest_weeklycreative_",
        "Quest:quest_mobileapp_",
        "Quest:quest_s44_sprite_",
        "Quest:quest_s44_ff_ev_",
        "Quest:quest_s44_other_"
    )
    val items = StringBuilder()
    items.append(
        "\"01a24d3a-6898-7d95-85dc-c0b304decec7\":{" +
            "\"templateId\":\"Quest:quest_s44_bp_br_c1_04\",\"itemId\":\"q-live-1\"," +
            "\"attributes\":{\"quest_state\":\"Active\"," +
            "\"completion_quest_s44_bp_br_c1_04_obj0\":1358}}"
    )
    for (i in 2..count) {
        val template = templates[(i - 2) % templates.size] + String.format(Locale.US, "%03d", i)
        val name = template.removePrefix("Quest:")
        items.append(",")
        items.append("\"00000000-0000-0000-0000-")
            .append(String.format(Locale.US, "%012d", i)).append("\":{")
        items.append("\"templateId\":\"").append(template).append("\",")
        items.append("\"itemId\":\"q-live-").append(i).append("\",")
        items.append("\"attributes\":{\"quest_state\":\"Active\",")
        items.append("\"completion_").append(name).append("_obj0\":").append(i % 7)
        items.append("}}")
    }
    return "{\"profileChanges\":[{\"profile\":{\"stats\":{\"attributes\":{" +
        "\"level\":21,\"xp\":65471,\"book_level\":21,\"book_xp\":65471," +
        "\"accountLevel\":6026,\"season_num\":44,\"tracked_quests\":[]" +
        "}},\"items\":{" + items + "}}}]}"
}
