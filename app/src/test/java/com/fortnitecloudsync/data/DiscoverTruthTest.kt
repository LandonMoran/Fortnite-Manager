package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.ModeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Discover rows say only what the reply holds. A missing count is not "no one
 * playing", and a row with no title does not read its mnemonic out.
 */
class DiscoverTruthTest {

    private fun row(players: Int?) = DiscoverRow(
        code = "playlist_forbiddenfruitnobuildbrsolo",
        title = "Blitz Royale",
        playersNow = players,
        teamSize = 1
    )

    @Test
    fun a_missing_player_count_says_it_is_not_known() {
        assertNull("a missing count must not become a number", DiscoverRow.playersSpoken(null))
        assertEquals("Blitz Royale. The player count is not known.", row(null).spoken)
        assertFalse(row(null).spoken.contains("no one playing"))
    }

    @Test
    fun a_zero_count_from_the_reply_is_still_a_real_zero() {
        assertEquals("no one playing now", DiscoverRow.playersSpoken(0))
        assertEquals("Blitz Royale, no one playing now", row(0).spoken)
    }

    @Test
    fun a_row_with_no_title_never_reads_its_mnemonic_and_borrows_no_name() {
        // A reply that named nothing leaves the row without a name at all.
        val unknown = DiscoverList.titleOf("playlist_unknownthing_solo", null)
        assertEquals(DiscoverList.UNNAMED_ROW, unknown)
        assertFalse("the mnemonic was read out: $unknown", unknown.contains("unknownthing"))
        assertFalse("a file name was read out: $unknown", unknown.contains('_'))

        // The app holds no mode table, so even a code with a well-known mode gets
        // no name the reply did not send.
        val knownCode = DiscoverList.titleOf("playlist_forbiddenfruitnobuildbrsolo", null)
        assertEquals(DiscoverList.UNNAMED_ROW, knownCode)
        assertFalse("the app filled in a name: $knownCode", knownCode.contains("Blitz"))
    }

    @Test
    fun a_real_title_is_kept() {
        val record = ModeResult(code = "c", title = "Blitz Royale")
        assertEquals("Blitz Royale", DiscoverList.titleOf("playlist_forbiddenfruitnobuildbrsolo", record))
    }

    @Test
    fun an_island_with_no_title_is_still_an_island() {
        assertEquals("Creative island", DiscoverList.ISLAND_NAME)
        assertEquals("Creative island", DiscoverList.titleOf("7865-8305-9184", null))
    }
}
