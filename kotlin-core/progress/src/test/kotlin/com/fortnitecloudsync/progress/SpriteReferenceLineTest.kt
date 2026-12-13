package com.fortnitecloudsync.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The note above the season's list talks about his own Sprites only when they are
 * on the screen. After a failed read it must not point at a list that is not there.
 */
class SpriteReferenceLineTest {

    @Test
    fun the_note_mentions_his_own_sprites_only_when_they_are_shown() {
        assertEquals(SpritesText.UNREADABLE, SpritesText.referenceLine(ownShown = true))
        assertEquals(SpritesText.SEASON_ONLY, SpritesText.referenceLine(ownShown = false))
    }

    @Test
    fun the_note_never_claims_his_list_is_not_his() {
        for (line in listOf(SpritesText.UNREADABLE, SpritesText.SEASON_ONLY)) {
            assertFalse("the note said the list is not his: $line", line.contains("not yours"))
            assertFalse("the note said the list is not his: $line", line.contains("not your"))
        }
    }

    @Test
    fun the_note_without_his_sprites_says_nothing_about_them() {
        assertFalse(SpritesText.SEASON_ONLY.contains("above"))
    }
}
