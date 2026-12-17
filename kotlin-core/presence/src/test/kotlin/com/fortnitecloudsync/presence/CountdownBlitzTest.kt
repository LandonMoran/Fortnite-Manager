package com.fortnitecloudsync.presence

import org.junit.Assert.assertEquals
import org.junit.Test

class CountdownBlitzTest {

    @Test
    fun live_blitz_codes_are_blitz_not_battle_royale() {
        assertEquals(
            MatchMode.BLITZ,
            MatchModes.fromPlaylist("playlist_forbiddenfruitnobuildbrsolo")
        )
        assertEquals(
            MatchMode.BLITZ,
            MatchModes.fromPlaylist("playlist_forbiddenfruitnobuildbrduo")
        )
        assertEquals(
            MatchMode.BLITZ,
            MatchModes.fromPlaylist("playlist_forbiddenfruitnobuildbrsquad")
        )
        assertEquals(MatchMode.BLITZ, MatchModes.fromPlaylist("Playlist_BlitzRoyale"))
        assertEquals(MatchMode.BATTLE_ROYALE, MatchModes.fromPlaylist("Playlist_NoBuildBR_Duo"))
    }
}
