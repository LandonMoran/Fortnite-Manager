package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The owner's wording rule, as it stands for Infinite Season 1.
 *
 * The app may say how much XP is left, but only from the one checked helper
 * (`LevelXp`) and only when the profile proves it. A made-up remainder is still
 * banned, and so is a next-level number on any other line.
 */
class WordingRuleTest {

    // Words a guess would use, and which no line may carry.
    private val banned = listOf("XP to go", "remaining XP")

    @Test
    fun no_source_says_a_made_up_remainder() {
        val root = File("../..").canonicalFile
        assertTrue("the repository root was not found", root.isDirectory)

        val hits = ArrayList<String>()
        for (dir in sourceRoots(root)) {
            if (!dir.exists()) continue
            dir.walkTopDown()
                .filter { it.isFile && it.name.endsWith(".kt") }
                .filter { it.name != "WordingRuleTest.kt" }
                .forEach { file ->
                    val text = file.readText()
                    for (phrase in banned) {
                        if (text.contains(phrase)) hits.add("${file.path}: $phrase")
                    }
                }
        }

        assertEquals("banned wording found: $hits", emptyList<String>(), hits)
    }

    @Test
    fun the_one_next_level_line_says_the_checked_number_and_the_rule_once() {
        val line = LevelXp.line(level = 22, xp = 40602, seasonNumber = 44)

        assertEquals(
            "39,398 XP to level 23. A level costs 80,000 XP this season. That is this app's own reference figure, not Epic's.",
            line
        )
        // Three short sentences in one node, and the cost is said once.
        assertEquals(3, line.count { it == '.' })
        assertEquals(1, line.split("80,000").size - 1)
    }

    @Test
    fun a_line_with_no_number_is_blank_rather_than_a_guess() {
        assertEquals("", LevelXp.line(level = null, xp = 40602, seasonNumber = 44))
        assertEquals("", LevelXp.line(level = 22, xp = null, seasonNumber = 44))
        assertEquals("", LevelXp.line(level = 22, xp = 40602, seasonNumber = 43))
        assertEquals(LevelXpText.UNKNOWN, LevelXp.line(level = 22, xp = 80000, seasonNumber = 44))
    }

    @Test
    fun the_other_progress_lines_carry_no_next_level_number() {
        val lines = listOf(
            ProgressText.level(20),
            ProgressText.xp(19175),
            ProgressText.accountLevel(6026),
            ProgressText.season(44),
            ProgressText.wins(7),
            ProgressText.progress(3, 5)
        )
        for (line in lines) {
            assertFalse("$line carries a next-level number", line.contains("to level"))
            assertFalse("$line carries the cost", line.contains("80,000"))
        }
        // And the one thing the screen does say is the raw XP, not a total.
        assertEquals("19,175 XP", ProgressText.xp(19175))
    }

    private fun sourceRoots(root: File): List<File> = listOf(
        File(root, "app/src"),
        File(root, "kotlin-core/settings-core/src"),
        File(root, "kotlin-core/epic-auth/src"),
        File(root, "kotlin-core/cloudsync/src"),
        File(root, "kotlin-core/eosparties/src"),
        File(root, "kotlin-core/partysocial/src"),
        File(root, "kotlin-core/discovery/src"),
        File(root, "kotlin-core/locker/src"),
        File(root, "kotlin-core/shop/src"),
        File(root, "kotlin-core/progress/src")
    )
}
