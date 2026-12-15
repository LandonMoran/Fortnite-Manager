package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.ModeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The mode list holds no mode of its own.
 *
 * Every row he hears is one the live links read sent, and a reply that brings no
 * row brings no list at all.
 */
class ModePickerNoPresetsTest {

    private fun mainSources(): List<File> {
        val root = File("src/main/java")
        require(root.isDirectory) { "the app sources are not where the test expects them" }
        return root.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList()
    }

    @Test
    fun no_source_file_holds_a_mode_table() {
        val banned = listOf("object ModeCatalog", "object EpicModes", "ModeCatalog.", "EpicModes.")
        val found = mainSources().filter { file ->
            val text = file.readText()
            banned.any { text.contains(it) }
        }

        assertTrue("a built-in mode table is back in ${found.map { it.name }}", found.isEmpty())
    }

    @Test
    fun the_mode_list_files_hold_no_preset_code_or_mode_name() {
        val files = listOf(
            "com/fortnitecloudsync/data/ModeFeed.kt",
            "com/fortnitecloudsync/data/ModeSwitch.kt",
            "com/fortnitecloudsync/data/ShellTabs.kt",
            "com/fortnitecloudsync/ui/ModeListScreen.kt",
            "com/fortnitecloudsync/ui/ModeTabScreen.kt",
            "com/fortnitecloudsync/ui/HomeScreen.kt"
        )
        val presetCodes = listOf(
            "playlist_nobuildbr_",
            "playlist_default",
            "playlist_forbiddenfruitnobuildbr",
            "experience_br",
            "experience_reload"
        )
        for (name in files) {
            val text = File("src/main/java/$name").readText()
            for (code in presetCodes) {
                assertFalse("$name holds the preset code $code", text.contains(code))
            }
        }
    }

    @Test
    fun no_source_file_holds_a_battle_royale_playlist_code() {
        // The links call sends the playlists now, so no file may hold one. A typed
        // in code would keep a mode that Epic no longer sends on the list forever.
        val banned = listOf("playlist_default", "playlist_nobuildbr", "playlist_blastberry")
        val found = mainSources().filter { file ->
            val text = file.readText()
            banned.any { text.contains(it) }
        }

        assertTrue(
            "a Battle Royale playlist code is typed into ${found.map { it.name }}",
            found.isEmpty()
        )

        // With no live reply the app has no Battle Royale playlist at all.
        BattleRoyaleModes.reset()
        assertTrue(
            "the app held a playlist with no reply to back it",
            BattleRoyale.pairs.isEmpty()
        )
        assertTrue(BattleRoyale.teamsFor(BattleRoyaleMode.BUILD).isEmpty())
    }

    @Test
    fun a_search_result_with_no_name_from_epic_says_it_has_no_name() {
        val row = searchRow(
            ModeResult(code = "playlist_nobuildbr_solo", title = "")
        )

        assertEquals(UNNAMED_ROW, row.title)
        assertFalse("the app filled in a name", row.title.contains("Zero Build"))
    }

    @Test
    fun the_failed_sentences_are_one_plain_line_and_offer_the_read_again() {
        val line = ModeFeed.FAILED_SENTENCE

        assertTrue("says the live list could not be loaded", line.contains("could not be loaded"))
        assertTrue("says what he can do next: $line", line.contains(ModeFeed.TRY_AGAIN))
        assertFalse("no status code: $line", line.contains("HTTP"))
        assertFalse("no raw code: $line", line.contains("playlist_"))
        assertFalse("no promise of an app list: $line", line.contains("own modes"))

        val refresh = ModeFeed.REFRESH_FAILED_SENTENCE
        assertTrue("says the list from before stays: $refresh", refresh.contains("stays"))
        assertFalse("does not promise the app's own modes", refresh.contains("own modes"))
    }
}
