package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.EpicModes
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.SurfaceEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun entry(panel: String, display: String, code: String, ccu: Int?) =
    SurfaceEntry(panelName = panel, panelDisplayName = display, code = code, playersNow = ccu)

private fun record(code: String, title: String, team: Int = 0) =
    ModeResult(code = code, title = title, teamSize = team)

class DiscoverListTest {

    @Test
    fun the_panels_keep_epics_order_and_headings() {
        val entries = listOf(
            entry("Playlist", "Playlists", "playlist_b", 500),
            entry("Playlist", "Playlists", "playlist_a", 900),
            entry("New", "New this week", "playlist_c", 300)
        )
        val panels = DiscoverList.panels(entries)

        assertEquals(listOf("Playlists", "New this week"), panels.map { it.heading })
        assertEquals(
            listOf("playlist_b", "playlist_a"),
            panels.first().rows.map { it.code }
        )
        assertEquals(listOf("playlist_c"), panels.last().rows.map { it.code })
    }

    @Test
    fun a_row_reads_as_the_name_then_the_players() {
        val entries = listOf(entry("Playlist", "Playlists", "playlist_blitz", 12_000))
        val records = mapOf("playlist_blitz" to record("playlist_blitz", "Blitz Royale", team = 1))

        val row = DiscoverList.panels(entries, records).single().rows.single()

        assertEquals("Blitz Royale, 12 thousand players playing now", row.spoken)
        assertEquals("solo", row.teamKey)
    }

    @Test
    fun a_player_count_is_said_in_plain_words() {
        assertEquals("no one playing now", DiscoverRow.playersSpoken(null))
        assertEquals("no one playing now", DiscoverRow.playersSpoken(0))
        assertEquals("1 player playing now", DiscoverRow.playersSpoken(1))
        assertEquals("999 players playing now", DiscoverRow.playersSpoken(999))
        assertEquals("12 thousand players playing now", DiscoverRow.playersSpoken(12_000))
        assertEquals("12.4 thousand players playing now", DiscoverRow.playersSpoken(12_400))
        assertEquals("2 million players playing now", DiscoverRow.playersSpoken(2_000_000))
        assertEquals("1.2 million players playing now", DiscoverRow.playersSpoken(1_200_000))
        assertEquals("1.3 million players playing now", DiscoverRow.playersSpoken(1_250_000))
    }

    @Test
    fun a_title_comes_from_the_record_then_the_known_mode_then_the_code() {
        val entries = listOf(
            entry("Playlist", "Playlists", "playlist_named", 10),
            entry("Playlist", "Playlists", EpicModes.ZERO_BUILD_SOLO, 20),
            entry("Playlist", "Playlists", "playlist_mystery_mode", 30)
        )
        val records = mapOf("playlist_named" to record("playlist_named", "Reload Rally"))

        val rows = DiscoverList.panels(entries, records).single().rows

        assertEquals("Reload Rally", rows[0].title)
        assertEquals("Zero Build", rows[1].title)
        assertEquals("Mystery Mode", rows[2].title)
        for (row in rows) {
            assertFalse("a row must not read a raw code: ${row.spoken}", row.spoken.contains("playlist_"))
        }
    }

    @Test
    fun a_code_twice_on_one_panel_is_shown_once() {
        val entries = listOf(
            entry("Playlist", "Playlists", "playlist_a", 100),
            entry("Playlist", "Playlists", "playlist_a", 100),
            entry("New", "New this week", "playlist_a", 100)
        )

        val panels = DiscoverList.panels(entries)

        assertEquals(1, panels.first().rows.size)
        assertEquals("the same code keeps its place on both panels", 1, panels.last().rows.size)
    }

    @Test
    fun a_missing_display_name_uses_the_panel_name_as_words() {
        val panels = DiscoverList.panels(
            listOf(entry("Playlist", "", "playlist_a", 5))
        )
        assertEquals("Playlist", panels.single().heading)
    }

    @Test
    fun the_fallback_sentence_is_one_plain_line() {
        val line = DiscoverList.FALLBACK_SENTENCE

        assertTrue("says the live list could not be loaded", line.contains("could not be loaded"))
        assertFalse("no status code: $line", line.contains("HTTP"))
        assertFalse("no raw code: $line", line.contains("playlist_"))
        assertEquals("one sentence", 2, line.count { it == '.' })
    }

    @Test
    fun the_fallback_list_is_the_apps_own_modes() {
        // The list the Mode screen shows when the live read fails.
        assertEquals(
            listOf("Battle Royale", "Zero Build", "Reload", "Blitz Royale"),
            ModeCatalog.modes.map { it.name }
        )
    }
}
