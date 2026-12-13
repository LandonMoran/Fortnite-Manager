"""1.0.36, part B: the filter and sentence tests in the progress module."""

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
    """        assertEquals(
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. " +
                "10,000 XP. Not claimed.",
            sentence
        )
    }""",
    """        assertEquals(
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
)

sub(
    QT,
    """        assertTrue(sentence, sentence.contains("0 of 1 done, 0 percent"))
        assertTrue(sentence, sentence.contains("Not claimed"))""",
    """        assertTrue(sentence, sentence.contains("0 of 1 done, 0 percent"))
        assertFalse(sentence, sentence.contains("claim", ignoreCase = true))""",
)

sub(
    QT,
    """        assertEquals(
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. " +
                "10,000 XP. Not claimed.",
            row.sentence
        )""",
    """        assertEquals(
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. " +
                "10,000 XP.",
            row.sentence
        )""",
)

sub(
    QT,
    """                assertFalse(spoken.sentence, spoken.sentence.contains("quest_", ignoreCase = true))""",
    """                assertFalse(spoken.sentence, spoken.sentence.contains("quest_", ignoreCase = true))
                assertFalse(spoken.sentence, spoken.sentence.contains("claim", ignoreCase = true))""",
)

SX = "kotlin-core/progress/src/test/kotlin/com/fortnitecloudsync/progress/SeasonXpTest.kt"

sub(
    SX,
    """    @Test
    fun the_quest_sentence_carries_the_xp_before_its_state() {
        assertEquals(
            "Damage opponents beyond 50 meters. 1,351 of 2,000 done, 68 percent. " +
                "10,000 XP. Not claimed.",""",
    """    @Test
    fun the_quest_sentence_carries_the_xp_after_the_progress() {
        assertEquals(
            "Damage opponents beyond 50 meters. 1,351 of 2,000 done, 68 percent. " +
                "10,000 XP.",""",
)

sub(
    SX,
    """    @Test
    fun a_quest_without_xp_keeps_its_old_sentence() {
        assertEquals(
            "Win a match. 0 of 1 done, 0 percent. Not claimed.",""",
    """    @Test
    fun a_quest_without_xp_keeps_its_progress_sentence() {
        assertEquals(
            "Win a match. 0 of 1 done, 0 percent.",""",
)

sub(
    SX,
    """        // A claimed quest says the target is reached, whether or not a number is known.
        assertEquals(
            "Win a match. 1 of 1 done, 100 percent. Claimed.",
            QuestSentence.of("Win a match", QuestTarget(0, 1), null, claimed = true)
        )
        assertEquals(
            "Win a match. Done. Claimed.",
            QuestSentence.of("Win a match", null, null, claimed = true)
        )
    }""",
    """        // A finished quest says Done, whatever number the profile still holds.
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
    }""",
)
