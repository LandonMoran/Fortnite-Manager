package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.SurfaceEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun a_player_count_is_said_in_plain_words_and_a_missing_one_is_not_zero() {
        // A count the reply never carried is not a zero: it is not known.
        assertNull("a missing count is not a number", DiscoverRow.playersSpoken(null))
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
    fun a_category_link_is_not_a_row() {
        val entries = listOf(
            entry("Featured", "Featured", "reference_surface_category_br", -1),
            entry("1v1", "1v1", "reference_panel_1v1", -1),
            entry("Featured", "Featured", "7865-8305-9184", 11_116)
        )

        val rows = DiscoverList.panels(entries).single().rows

        assertEquals(listOf("7865-8305-9184"), rows.map { it.code })
    }

    @Test
    fun a_negative_count_is_not_a_row() {
        val entries = listOf(
            entry("Featured", "Featured", "playlist_hidden", -1),
            entry("Featured", "Featured", "playlist_shown", 0)
        )

        val rows = DiscoverList.panels(entries).single().rows

        assertEquals(listOf("playlist_shown"), rows.map { it.code })
    }

    @Test
    fun a_blank_code_is_not_a_row() {
        val entries = listOf(
            entry("Featured", "Featured", "   ", 10),
            entry("Featured", "Featured", "playlist_shown", 10)
        )

        assertEquals(
            listOf("playlist_shown"),
            DiscoverList.panels(entries).single().rows.map { it.code }
        )
    }

    @Test
    fun a_title_comes_from_the_reply_and_a_row_without_one_says_so() {
        val entries = listOf(
            entry("Playlist", "Playlists", "playlist_named", 10),
            entry("Playlist", "Playlists", "playlist_nobuildbr_solo", 20),
            entry("Playlist", "Playlists", "playlist_mystery_mode", 30)
        )
        val records = mapOf("playlist_named" to record("playlist_named", "Reload Rally"))

        val rows = DiscoverList.panels(entries, records).single().rows

        assertEquals("Reload Rally", rows[0].title)
        // No name came for this code, so the app does not put a known mode's name
        // on it: a name he hears is never one this app made up.
        assertEquals(DiscoverList.UNNAMED_ROW, rows[1].title)
        assertEquals(DiscoverList.UNNAMED_ROW, rows[2].title)
        assertFalse("a mnemonic was read out", rows[2].title.contains("mystery", ignoreCase = true))
        for (row in rows) {
            assertFalse("a row must not read a raw code: ${row.spoken}", row.spoken.contains("playlist_"))
        }
    }

    @Test
    fun an_island_name_comes_from_the_record() {
        val entries = listOf(entry("Featured", "Featured", "7865-8305-9184", 11_116))
        val records = mapOf("7865-8305-9184" to record("7865-8305-9184", "Star Wars Droid Tycoon"))

        val row = DiscoverList.panels(entries, records).single().rows.single()

        assertEquals("Star Wars Droid Tycoon", row.title)
        assertEquals(
            "Star Wars Droid Tycoon, 11.1 thousand players playing now",
            row.spoken
        )
    }

    @Test
    fun an_island_without_a_title_is_not_read_as_a_code() {
        val row = DiscoverList.panels(
            listOf(entry("Featured", "Featured", "7865-8305-9184", 500))
        ).single().rows.single()

        assertEquals("Creative island", row.title)
        assertFalse("no raw code: ${row.spoken}", row.spoken.contains("7865"))
    }

    @Test
    fun an_island_row_offers_to_start_it() {
        val row = DiscoverList.panels(
            listOf(entry("Featured", "Featured", "7865-8305-9184", 11_116))
        ).single().rows.single()

        assertTrue(row.isIsland)
        assertEquals(
            "Creative island, 11.1 thousand players playing now. " +
                "Choose this island to start it.",
            DiscoverList.rowSpoken(row)
        )
    }

    @Test
    fun a_playlist_row_offers_the_switch() {
        val row = DiscoverList.panels(
            listOf(entry("Playlist", "Playlists", "playlist_blitz", 12_000)),
            mapOf("playlist_blitz" to record("playlist_blitz", "Blitz Royale"))
        ).single().rows.single()

        assertFalse(row.isIsland)
        assertEquals(
            "Blitz Royale, 12 thousand players playing now. Choose this mode to switch to it.",
            DiscoverList.rowSpoken(row)
        )
    }

    @Test
    fun a_row_that_names_no_team_size_says_the_saved_size_is_used() {
        val row = DiscoverList.panels(
            listOf(entry("Playlist", "Playlists", "playlist_blitz", 12_000)),
            mapOf("playlist_blitz" to record("playlist_blitz", "Blitz Royale"))
        ).single().rows.single()

        assertNull("the row names no size", row.teamKey)
        assertEquals(
            "Blitz Royale, 12 thousand players playing now. Choose this mode to switch to it. " +
                "The row does not name a team size, so this app starts it with your saved " +
                "size, Duos.",
            DiscoverList.rowSpoken(row, savedTeam = "duo")
        )

        // A row that names its own size never hears these words.
        val solo = DiscoverList.panels(
            listOf(entry("Playlist", "Playlists", "playlist_other", 900)),
            mapOf("playlist_other" to record("playlist_other", "Other Mode", team = 1))
        ).single().rows.single()
        assertFalse(
            "a row with its own size was told about the saved one",
            DiscoverList.rowSpoken(solo, savedTeam = "duo").contains("does not name")
        )
    }

    @Test
    fun a_tap_on_a_playlist_launches_its_code_and_team() {
        val entries = listOf(entry("Playlist", "Playlists", "playlist_blitz", 12_000))
        val records = mapOf("playlist_blitz" to record("playlist_blitz", "Blitz Royale", team = 4))
        val row = DiscoverList.panels(entries, records).single().rows.single()

        val tap = DiscoverList.tap(row)

        assertTrue(tap is DiscoverTap.Launch)
        assertEquals("playlist_blitz", (tap as DiscoverTap.Launch).code)
        assertEquals("squad", tap.teamKey)
        assertFalse("a playlist is not an island", tap.island)
    }

    @Test
    fun a_tap_on_an_island_sends_its_code_as_an_island() {
        val row = DiscoverList.panels(
            listOf(entry("Featured", "Featured", "7865-8305-9184", 11_116))
        ).single().rows.single()

        val tap = DiscoverList.tap(row) as DiscoverTap.Launch

        assertEquals("7865-8305-9184", tap.code)
        assertTrue("an island is started with the island words", tap.island)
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
    fun the_failed_sentence_is_one_plain_line_that_offers_the_read_again() {
        val line = DiscoverList.FAILED_SENTENCE

        assertTrue("says the live list could not be loaded", line.contains("could not be loaded"))
        assertTrue("says what he can do next: $line", line.contains(DiscoverList.TRY_AGAIN))
        assertFalse("no status code: $line", line.contains("HTTP"))
        assertFalse("no raw code: $line", line.contains("playlist_"))
        assertFalse("no promise of an app list: $line", line.contains("own modes"))
    }

    @Test
    fun the_island_sentence_offers_the_launch() {
        val line = DiscoverList.ISLAND_SENTENCE

        assertEquals("Choose this island to start it.", line)
        assertFalse("no old refusal: $line", line.contains("cannot"))
    }

    @Test
    fun a_failed_read_draws_no_row_at_all() {
        // No reply, no row, and nothing of the app's own to put in its place.
        val after = afterFailedRefresh(emptyList())
        assertTrue(after.panels.isEmpty())
        assertEquals(DiscoverList.FAILED_SENTENCE, after.note)
    }
}
