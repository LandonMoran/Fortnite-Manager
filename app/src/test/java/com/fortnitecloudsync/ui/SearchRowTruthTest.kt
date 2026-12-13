package com.fortnitecloudsync.ui

import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloudsync.data.DiscoverList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A search result that arrives with no title is not named from its code: a
 * mnemonic is a code, not words a person reads. The row says it has no name.
 */
class SearchRowTruthTest {

    @Test
    fun a_search_result_with_no_title_is_not_named_from_its_code() {
        val row = discoverSearchRow(ModeResult(code = "playlist_unknownthing_nobuildbrsolo", title = ""))

        assertEquals(DiscoverList.UNNAMED_ROW, row.title)
        assertEquals("playlist_unknownthing_nobuildbrsolo", row.code)
        assertFalse("the mnemonic was read out: ${row.spoken}", row.spoken.contains("unknownthing"))
        assertFalse("a file name was read out: ${row.spoken}", row.spoken.contains('_'))
    }

    @Test
    fun a_title_of_spaces_is_no_title_either() {
        val row = discoverSearchRow(ModeResult(code = "playlist_unknownthing_solo", title = "   "))

        assertEquals(DiscoverList.UNNAMED_ROW, row.title)
    }

    @Test
    fun a_real_title_is_kept_with_its_count_and_team_size() {
        val row = discoverSearchRow(
            ModeResult(
                code = "playlist_forbiddenfruitnobuildbrsolo",
                title = "Blitz Royale",
                teamSize = 1,
                playersNow = 12_345
            )
        )

        assertEquals("Blitz Royale", row.title)
        assertEquals(1, row.teamSize)
        assertTrue(row.spoken.startsWith("Blitz Royale"))
    }
}
