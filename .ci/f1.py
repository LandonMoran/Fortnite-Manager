"""1.0.37, part C1: the sentence tests and the reading rules."""

from pathlib import Path


def sub(path, old, new):
    p = Path(path)
    text = p.read_text(encoding="utf-8")
    count = text.count(old)
    assert count == 1, f"{path}: expected 1 match, found {count}"
    p.write_text(text.replace(old, new), encoding="utf-8")


SX = "kotlin-core/progress/src/test/kotlin/com/fortnitecloudsync/progress/SeasonXpTest.kt"

sub(
    SX,
    """    @Test
    fun the_quest_sentence_carries_the_xp_after_the_progress() {
        assertEquals(
            "Damage opponents beyond 50 meters. 1,351 of 2,000 done, 68 percent. " +
                "10,000 XP.",""",
    """    @Test
    fun the_quest_sentence_carries_the_xp_after_the_count() {
        assertEquals(
            "Damage opponents beyond 50 meters. 1,351 of 2,000. 10,000 XP.",""",
)

sub(
    SX,
    """    fun a_quest_without_xp_keeps_its_progress_sentence() {
        assertEquals(
            "Win a match. 0 of 1 done, 0 percent.",""",
    """    fun a_quest_without_xp_keeps_its_count() {
        assertEquals(
            "Win a match. 0 of 1.",""",
)

sub(
    SX,
    """        // A finished quest says Done, whatever number the profile still holds.
        assertEquals(
            "Win a match. Done.",
            QuestSentence.of("Win a match", QuestTarget(1, 1), null, claimed = true)
        )
        assertEquals(
            "Win a match. Done.",
            QuestSentence.of("Win a match", null, null, claimed = true)
        )
    }""",
    """        // A finished quest keeps its fraction and says Completed.
        assertEquals(
            "Win a match. 1 of 1. Completed.",
            QuestSentence.of("Win a match", QuestTarget(1, 1), null, claimed = true)
        )
        assertEquals(
            "Win a match. Completed.",
            QuestSentence.of("Win a match", null, null, claimed = true)
        )
    }""",
)

sub(
    SX,
    """        val sentences = listOf(
            QuestSentence.of("Win a match", QuestTarget(0, 1), 10_000, claimed = false),
            QuestSentence.of("Win a match", QuestTarget(1, 1), 10_000, claimed = true),
            QuestSentence.of("Win a match", QuestTarget(1, 1), 10_000, claimed = true, xpPaid = true)
        )""",
    """        val sentences = listOf(
            QuestSentence.of("Win a match", QuestTarget(0, 1), 10_000, claimed = false),
            QuestSentence.of("Win a match", QuestTarget(1, 1), 10_000, claimed = true),
            QuestSentence.of("Win a match", null, 10_000, claimed = true)
        )""",
)

sub(
    SX,
    """    fun paid_xp_is_said_in_one_short_sentence_after_the_amount() {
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
    """    fun a_finished_quest_says_completed_before_the_xp() {
        assertEquals(
            "Win a match. 1 of 1. Completed. 10,000 XP.",
            QuestSentence.of("Win a match", QuestTarget(1, 1), 10_000, claimed = true)
        )
        // A quest still open has no Completed, and keeps the XP after the count.
        assertEquals(
            "Win a match. 0 of 1. 10,000 XP.",
            QuestSentence.of("Win a match", QuestTarget(0, 1), 10_000, claimed = false)
        )
        // No target and no claimed mark: the text and the XP only.
        assertEquals(
            "Win a match. 10,000 XP.",
            QuestSentence.of("Win a match", null, 10_000, claimed = false)
        )
    }""",
)

TB = "app/src/test/java/com/fortnitecloudsync/ui/TalkBackRulesTest.kt"

sub(
    TB,
    """    fun a_quest_row_is_one_sentence_with_its_count_and_percent() {
        val row = QuestRowLine(
            "Quest_S44_BP_BR_C1_04",
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. " +
                "10,000 XP."
        )
        assertTrue(row.sentence, row.sentence.contains("1,358 of 2,000 done, 68 percent"))
        assertFalse(row.sentence, row.sentence.contains("  "))
        assertFalse(row.sentence, row.sentence.contains("Quest_S44"))
        assertFalse(row.sentence, row.sentence.contains("_"))
        // Epic pays quest XP on completion, so no quest row has a claim step.
        assertFalse(row.sentence, row.sentence.contains("claim", ignoreCase = true))
    }""",
    """    fun a_quest_row_is_one_sentence_with_its_count_and_xp() {
        val row = QuestRowLine(
            "Quest_S44_BP_BR_C1_04",
            "Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP."
        )
        assertTrue(row.sentence, row.sentence.contains("1,358 of 2,000. 10,000 XP"))
        assertFalse(row.sentence, row.sentence.contains("  "))
        assertFalse(row.sentence, row.sentence.contains("Quest_S44"))
        assertFalse(row.sentence, row.sentence.contains("_"))
        // Epic pays quest XP on completion, so no quest row has a claim step.
        assertFalse(row.sentence, row.sentence.contains("claim", ignoreCase = true))
        // The count is a plain fraction, with no word and no percent.
        assertFalse(row.sentence, row.sentence.contains("done", ignoreCase = true))
        assertFalse(row.sentence, row.sentence.contains("percent"))
    }""",
)

sub(
    TB,
    """    fun progress_is_two_numbers_a_percent_and_a_finished_quest_says_done() {
        val open = QuestRowLine(
            "q",
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. 10,000 XP."
        ).sentence
        assertTrue(open.contains("1,358 of 2,000 done, 68 percent"))
        assertTrue(open.contains("10,000 XP"))
        assertFalse(open.contains("quest_", ignoreCase = true))

        val done = QuestRowLine(
            "q",
            "Damage opponents beyond 50 meters. Done. 10,000 XP. XP paid."
        ).sentence
        assertTrue(done.contains("Damage opponents beyond 50 meters. Done."))
        assertTrue(done.contains("10,000 XP. XP paid."))
        assertFalse(done.contains("claim", ignoreCase = true))
    }

    // The words claimed and not claimed stay on a reward row, never a quest row.
    @Test
    fun a_quest_row_never_says_claimed() {
        val rows = listOf(
            "Damage opponents beyond 50 meters. 1,358 of 2,000 done, 68 percent. 10,000 XP.",
            "Search chests. Done. 10,000 XP. XP paid.",
            "Win a match. Done.",
            "Talk to Aria. Progress not available."
        )
        rows.forEach { line ->
            assertFalse(line, line.contains("claim", ignoreCase = true))
        }
        // A reward row still says its own state, because a tier reward is claimed.
        assertTrue(rewardSentence(reward()).endsWith("not claimed."))
    }""",
    """    fun progress_is_a_plain_fraction_and_a_done_quest_says_completed() {
        val open = QuestRowLine(
            "q",
            "Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP."
        ).sentence
        assertTrue(open.contains("1,358 of 2,000. 10,000 XP"))
        assertFalse(open.contains("quest_", ignoreCase = true))

        // The order he asked for: the text, the count, Completed, then the XP.
        val done = QuestRowLine(
            "q",
            "Eliminate opponents in a single match. 5 of 5. Completed. 10,000 XP."
        ).sentence
        val count = done.indexOf("5 of 5")
        val completed = done.indexOf("Completed")
        val xp = done.indexOf("10,000 XP")
        assertTrue(done, count in 0 until completed)
        assertTrue(done, completed < xp)
        assertFalse(done.contains("percent"))
    }

    // The words claimed and not claimed stay on a reward row, never a quest row.
    @Test
    fun a_quest_row_never_says_claimed_done_or_percent() {
        val rows = listOf(
            "Damage opponents beyond 50 meters. 1,358 of 2,000. 10,000 XP.",
            "Eliminate opponents in a single match. 5 of 5. Completed. 10,000 XP.",
            "Win a match. 1 of 1. Completed.",
            "Talk to Aria. 10,000 XP.",
            "Talk to Aria."
        )
        rows.forEach { line ->
            assertFalse(line, line.contains("claim", ignoreCase = true))
            assertFalse(line, line.contains("done", ignoreCase = true))
            assertFalse(line, line.contains("percent", ignoreCase = true))
            assertFalse(line, line.contains("XP paid", ignoreCase = true))
        }
        // A reward row still says its own state, because a tier reward is claimed.
        assertTrue(rewardSentence(reward()).endsWith("not claimed."))
    }""",
)
