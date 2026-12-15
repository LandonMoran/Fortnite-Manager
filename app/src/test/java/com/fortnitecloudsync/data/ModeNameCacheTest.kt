package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Mode names survive a restart, so a party's playlist code can be named before
 * the Mode tab is opened.
 */
class ModeNameCacheTest {

    @Test
    fun names_saved_are_read_back_after_a_restart() {
        val file = File.createTempFile("mode-names", ".txt")
        try {
            ModeNameCache.attach(file)
            ModeNames.reset()
            ModeNameCache.save(mapOf("playlist_nobuildbr_solo" to "Zero Build", "playlist_defaultsolo" to "Battle Royale"))

            // A restart: the memory is empty, only the file is left.
            ModeNameCache.reset()
            ModeNameCache.attach(file)
            ModeNames.reset()
            ModeNames.restoreSaved()

            assertEquals("Zero Build", ModeNames.title("playlist_nobuildbr_solo"))
            assertEquals("Battle Royale", ModeNames.title("playlist_defaultsolo"))
        } finally {
            ModeNameCache.reset()
            ModeNames.reset()
            file.delete()
        }
    }

    @Test
    fun no_file_restores_nothing_and_does_not_crash() {
        ModeNameCache.attach(File("/tmp/does-not-exist-mode-names.txt"))
        ModeNames.reset()
        ModeNames.restoreSaved()
        assertTrue(ModeNames.held().isEmpty())
        ModeNameCache.reset()
    }
}
