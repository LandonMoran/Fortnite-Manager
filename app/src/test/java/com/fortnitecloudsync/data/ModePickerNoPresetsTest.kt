package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.SurfaceEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The mode picker holds no mode of its own.
 *
 * He asked for this in his own words: "it has a preset list of modes when it
 * shouldn't have any presets". Every row he hears is one Fortnite's Discover reply
 * sent, and a reply that brings no row brings no list at all.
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
        // Battle Royale is the one exception, and it lives in its own table in
        // DiscoverList.kt: Epic merged it into one entry and does not send it in the
        // Discover reply, so the app has to hold its eight pair codes. Every other
        // file here holds no code of its own.
        val files = listOf(
            "com/fortnitecloudsync/data/DiscoverFeed.kt",
            "com/fortnitecloudsync/data/ModeSwitch.kt",
            "com/fortnitecloudsync/data/ShellTabs.kt",
            "com/fortnitecloudsync/ui/ModeDiscoverList.kt",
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
    fun the_battle_royale_codes_live_in_one_file_and_nowhere_else() {
        val pairCodes = BattleRoyale.pairs.map { it.code }
        assertEquals("one code for each Battle Royale pair", 7, pairCodes.size)

        val others = mainSources().filter { it.name != "DiscoverList.kt" }
        for (file in others) {
            val text = file.readText()
            for (code in pairCodes) {
                assertFalse("${file.name} holds the code $code", text.contains(code))
            }
        }

        // The one file that holds them names every pair once.
        val table = File("src/main/java/com/fortnitecloudsync/data/DiscoverList.kt").readText()
        for (code in pairCodes) {
            val literal = Regex("\"" + Regex.escape(code) + "\"")
            assertEquals(
                "DiscoverList.kt names $code once",
                1,
                literal.findAll(table).count()
            )
        }
    }

    @Test
    fun a_row_with_no_name_from_epic_says_it_has_no_name() {
        // `playlist_nobuildbr_solo` is Zero Build in the real game. No reply named
        // it here, so the row must not borrow that name from anywhere.
        val entries = listOf(
            SurfaceEntry("Playlist", "Playlists", "playlist_nobuildbr_solo", 900)
        )

        val row = DiscoverList.panels(entries).single().rows.single()

        assertEquals(DiscoverList.UNNAMED_ROW, row.title)
        assertFalse("the app filled in a name", row.spoken.contains("Zero Build"))
    }

    @Test
    fun an_empty_reply_draws_no_row_and_a_failed_one_speaks() {
        assertTrue(DiscoverList.panels(emptyList()).isEmpty())

        val failed = afterFailedRefresh(emptyList())
        assertTrue("a failed read drew a row", failed.panels.isEmpty())
        assertEquals(DiscoverList.FAILED_SENTENCE, failed.note)
        assertTrue(failed.note, failed.note.contains(DiscoverList.TRY_AGAIN))

        val kept = listOf(
            DiscoverPanel("Playlists", listOf(DiscoverRow("playlist_x", "Listed", 10)))
        )
        val afterKept = afterFailedRefresh(kept)
        assertEquals(kept, afterKept.panels)
        assertEquals(DiscoverList.REFRESH_FAILED_SENTENCE, afterKept.note)
    }
}
