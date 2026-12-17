package com.fortnitecloud.discovery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SpeakableTest {
    @Test
    fun `the reference line reads as one sentence`() {
        val result = ModeResult(
            code = "playlist_forbiddenfruitnobuildbrsolo",
            title = "Blitz Royale",
            teamSize = 1,
            maxPlayers = 32,
            playersNow = 4000,
        )

        assertEquals("Blitz Royale, solo, 32 players, 4 thousand playing now", result.speakable)
    }

    @Test
    fun `a code without a player count says only what it knows`() {
        val result = ModeResult(code = "experience_reload", title = "Reload")

        assertEquals("Reload", result.speakable)
    }

    @Test
    fun `team sizes read as words`() {
        assertEquals("M, solo", ModeResult("a", "M", teamSize = 1).speakable)
        assertEquals("M, duo", ModeResult("a", "M", teamSize = 2).speakable)
        assertEquals("M, trio", ModeResult("a", "M", teamSize = 3).speakable)
        assertEquals("M, squad", ModeResult("a", "M", teamSize = 4).speakable)
        assertEquals("M, 6 players per team", ModeResult("a", "M", teamSize = 6).speakable)
    }

    @Test
    fun `player counts round to one short number`() {
        assertEquals("M, 1 playing now", ModeResult("a", "M", playersNow = 1).speakable)
        assertEquals("M, 842 playing now", ModeResult("a", "M", playersNow = 842).speakable)
        assertEquals("M, 8.7 thousand playing now", ModeResult("a", "M", playersNow = 8720).speakable)
        assertEquals("M, 155.8 thousand playing now", ModeResult("a", "M", playersNow = 155_805).speakable)
        assertEquals("M, 1.2 million playing now", ModeResult("a", "M", playersNow = 1_234_567).speakable)
    }

    @Test
    fun `an empty mode says no one is playing`() {
        assertEquals("M, no one playing now", ModeResult("a", "M", playersNow = 0).speakable)
    }

    @Test
    fun `a blank title gets a plain name and no leading comma`() {
        assertEquals(
            "Unnamed mode, solo, 4 players",
            ModeResult("a", "", teamSize = 1, maxPlayers = 4).speakable,
        )
        assertEquals(
            "Unnamed mode, duo",
            ModeResult("a", "   ", teamSize = 2).speakable,
        )
    }
}
