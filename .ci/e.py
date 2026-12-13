"""1.0.37, part B: the filter and sentence tests in the progress module."""

from pathlib import Path


def sub(path, old, new):
    p = Path(path)
    text = p.read_text(encoding="utf-8")
    count = text.count(old)
    assert count == 1, f"{path}: expected 1 match, found {count}"
    p.write_text(text.replace(old, new), encoding="utf-8")


QT = "kotlin-core/progress/src/test/kotlin/com/fortnitecloudsync/progress/QuestListTest.kt"

sub(
    QT,
    """    @Test
    fun one_row_says_the_count_the_percent_and_the_xp() {
        val rows = QuestFilters.sections(entries(), QuestFilter.CLOSEST_TO_DONE, NOW)
        val sentence = rows.first().rows.first().sentence

        assertEquals(
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. " +
                "10,000 XP.",
            sentence
        )
    }

    @Test
    fun a_finished_quest_says_done_and_its_xp_and_never_claimed() {
        val done = entries().first { it.templateId == "Quest:quest_s44_bp_br_c1_06" }
        val sentence = done.sentence()

        // The profile marks a finished quest Claimed, and Epic pays the XP then.
        assertEquals("Search chests. Done. 10,000 XP. XP paid.", sentence)
        assertFalse(sentence, sentence.contains("claim", ignoreCase = true))

        // A quest at its target that the profile still calls Active is done, and
        // the app does not yet say the XP is paid.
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
        assertEquals("Eliminate opponents. Done. 5,000 XP.", atTarget.sentence())
        assertFalse(atTarget.xpPaid)
    }

    @Test
    fun no_row_of_any_filter_says_claimed() {
        QuestFilter.values().forEach { filter ->
            QuestFilters.sections(entries(), filter, NOW)
                .flatMap { it.rows }
                .forEach { row ->
                    assertFalse(row.sentence, row.sentence.contains("claim", ignoreCase = true))
                }
        }
    }""",
    """    @Test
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
    }""",
)

sub(
    QT,
    """        assertEquals("4 of 5 done, 80 percent", QuestTarget(4, 5).line())""",
    """        assertEquals("4 of 5", QuestTarget(4, 5).line())""",
)

sub(
    QT,
    """    @Test
    fun a_quest_with_no_target_says_progress_is_not_available_and_never_a_percent() {
        val entry = entries().first { it.templateId == "Quest:quest_unknown_target" }
        val sentence = entry.sentence()

        assertNull(entry.target())
        assertTrue(sentence, sentence.contains("Progress not available"))
        assertFalse(sentence, sentence.contains("percent"))
        assertEquals("Other", entry.category.label)
    }

    @Test
    fun a_quest_with_no_xp_says_nothing_about_xp() {
        val entry = entries().first { it.templateId == "Quest:quest_s44_story_drop_01_q05" }
        val sentence = entry.sentence()

        assertNull(entry.xp)
        assertFalse(sentence, sentence.contains("XP"))
        assertTrue(sentence, sentence.contains("0 of 1 done, 0 percent"))
        assertFalse(sentence, sentence.contains("claim", ignoreCase = true))
    }""",
    """    @Test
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
    }""",
)

sub(
    QT,
    """        assertEquals(
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. " +
                "10,000 XP.",
            row.sentence
        )""",
    """        assertEquals(
            "Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP.",
            row.sentence
        )""",
)
