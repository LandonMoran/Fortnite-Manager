package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A failed Discover refresh must not throw the good list away. The old code set
 * the panels to an empty list, so the list he was reading vanished and the
 * sentence promised the app's own modes.
 */
class DiscoverRefreshTest {

    private fun row(code: String) = DiscoverRow(code = code, title = "Zero Build", playersNow = 12)

    @Test
    fun a_failed_refresh_keeps_the_list_from_before() {
        val kept = listOf(DiscoverPanel("Battle Royale", listOf(row("playlist_nobuildbr_solo"))))
        val after = afterFailedRefresh(kept)
        assertEquals(kept, after.panels)
        assertTrue("the old list was dropped", after.panels.isNotEmpty())
    }

    @Test
    fun a_failed_refresh_with_a_list_does_not_promise_the_apps_own_modes() {
        val kept = listOf(DiscoverPanel("Battle Royale", listOf(row("playlist_nobuildbr_solo"))))
        val after = afterFailedRefresh(kept)
        assertEquals(DiscoverList.REFRESH_FAILED_SENTENCE, after.note)
        assertFalse(
            "a kept list is still called the app's own modes",
            after.note.contains("own modes")
        )
        assertTrue("the sentence does not say the list stays", after.note.contains("stays"))
    }

    @Test
    fun a_failed_refresh_with_no_list_shows_no_row_and_offers_try_again() {
        val after = afterFailedRefresh(emptyList())
        assertTrue("the app has no list to fall back to", after.panels.isEmpty())
        assertEquals(DiscoverList.FAILED_SENTENCE, after.note)
        assertTrue(after.note.contains(DiscoverList.TRY_AGAIN))
    }
}
