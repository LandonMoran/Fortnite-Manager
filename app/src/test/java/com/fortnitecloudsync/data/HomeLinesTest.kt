package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Home lines and the tab bar. These are the words a blind player hears, so
 * the order and the plain numbers are the whole point of the screen.
 */
class HomeLinesTest {

    private val connection = ConnectionLine.CONNECTED

    @Test
    fun the_five_lines_are_said_in_the_order_he_asked_for() {
        val lines = HomeLines.all(
            levelText = "Level 23 of 200",
            xpText = "39,398 XP",
            statusLine = "Mode, Zero Build Solos, fill. Party of 3. You are the leader.",
            connectionLine = connection,
            partyRead = true,
            inParty = true,
            partyCount = 3,
            leader = true
        )
        assertEquals(
            listOf(
                "Level 23.",
                "XP, 39,398.",
                "Mode, Zero Build Solos, fill.",
                "Connection, connected.",
                "Party, 3 players. You are the leader."
            ),
            lines
        )
    }

    @Test
    fun the_level_is_a_plain_number_with_no_cap() {
        assertEquals("Level 23.", HomeLines.level("Level 23 of 200"))
        assertEquals("Level 250.", HomeLines.level("250"))
        assertFalse(HomeLines.level("Level 23 of 200").contains("of"))
        assertEquals("The level is not read yet.", HomeLines.level(""))
    }

    /**
     * The level and the XP come from one read, and that read can be an hour old.
     * Home says the age in the Quests tab's own words, and a blank age adds
     * nothing.
     */
    @Test
    fun the_level_line_carries_how_old_the_read_is() {
        assertEquals(
            "Level 23. Updated 4 minutes ago.",
            HomeLines.level("Level 23 of 200", "Updated 4 minutes ago.")
        )
        assertEquals(
            "Level 23. This list is old. Updated 3 hours ago.",
            HomeLines.level("Level 23", "This list is old. Updated 3 hours ago.")
        )
        assertEquals("Level 23.", HomeLines.level("Level 23", ""))
        assertEquals(
            "The level is not read yet.",
            HomeLines.level("", "Updated 4 minutes ago.")
        )
    }

    /** One read, one age: the age rides on the level line and the XP stays plain. */
    @Test
    fun the_age_is_said_once_on_the_level_line() {
        val lines = HomeLines.all(
            levelText = "Level 23 of 200",
            xpText = "39,398 XP",
            statusLine = "",
            connectionLine = connection,
            partyRead = true,
            inParty = true,
            partyCount = 3,
            leader = true,
            ageText = "Updated 2 minutes ago."
        )
        assertEquals("Level 23. Updated 2 minutes ago.", lines[0])
        assertEquals("XP, 39,398.", lines[1])
        assertEquals("Party, 3 players. You are the leader.", lines[4])
    }

    @Test
    fun no_party_says_so_and_names_no_mode() {
        assertEquals("Mode, not in a party.", HomeLines.mode("", inParty = false, partyRead = true))
    }

    @Test
    fun home_party_line_says_not_in_a_party_when_there_is_no_party() {
        assertEquals("You are not in a party.", HomeLines.party(null, null, read = true, hasParty = false))
        val lines = HomeLines.all(
            levelText = "",
            xpText = "",
            statusLine = "Mode, not in a party.",
            connectionLine = connection,
            partyRead = true,
            inParty = false,
            partyCount = null,
            leader = null,
            hasParty = false
        )
        assertEquals("You are not in a party.", lines[4])
    }

    @Test
    fun home_party_line_keeps_unknown_size_and_zero_player_wording() {
        assertEquals("Party found; size not known.", HomeLines.party(null, null, read = true, hasParty = true))
        assertEquals("No players in the party.", HomeLines.party(0, null, read = true, hasParty = true))
    }

    @Test
    fun the_mode_line_comes_from_the_live_party_with_playlist_team_and_fill() {
        val live = "Mode, Zero Build Solos, fill. Party of 2. You are not the leader."
        assertEquals("Mode, Zero Build Solos, fill.", HomeLines.mode(live, inParty = true, partyRead = true))
        // A party that names no mode is never given a remembered one.
        assertEquals(
            "Mode, not known from the party.",
            HomeLines.mode("Party of 2.", inParty = true, partyRead = true)
        )
    }

    @Test
    fun a_value_that_was_not_read_says_so_and_is_never_a_guess() {
        val lines = HomeLines.all(
            levelText = "",
            xpText = "",
            statusLine = "",
            connectionLine = "",
            partyRead = false,
            inParty = false,
            partyCount = null,
            leader = null
        )
        assertEquals("The level is not read yet.", lines[0])
        assertEquals("The XP is not read yet.", lines[1])
        assertEquals("The mode is not read from the party yet.", lines[2])
        assertEquals(ConnectionLine.NOT_CONNECTED, lines[3])
        assertEquals("The party is not read yet.", lines[4])
    }

    @Test
    fun the_bar_is_the_seven_tabs_in_his_order() {
        assertEquals(
            listOf("Home", "Quests", "Battle Pass", "Locker", "Party", "Settings"),
            ShellTabs.bar(PlayMode.OTHER).map { it.label }
        )
        assertEquals(
            listOf("Home", "Quests", "Battle Pass", "Locker", "Party", "Settings", "Sprites"),
            ShellTabs.bar(PlayMode.BATTLE_ROYALE).map { it.label }
        )
        assertEquals(
            listOf("Home", "Quests", "Battle Pass", "Locker", "Party", "Settings", "Sprites"),
            ShellTabs.bar(PlayMode.RELOAD).map { it.label }
        )
        // No Presence tab, and the Shop is kept off the bar.
        assertTrue(ShellTabs.bar(PlayMode.BATTLE_ROYALE).none { it == ShellTab.SHOP })
        assertTrue(ShellTabs.all.none { it.label == "Presence" })
    }

    @Test
    fun the_mode_comes_from_the_reply_and_an_unknown_one_claims_nothing() {
        assertEquals(PlayMode.BATTLE_ROYALE, ShellTabs.modeOf("playlist_nobuildbr_solo"))
        assertEquals(PlayMode.RELOAD, ShellTabs.modeOf("experience_reload"))
        assertEquals(PlayMode.OTHER, ShellTabs.modeOf("creative_island_xyz"))
        assertEquals(PlayMode.OTHER, ShellTabs.modeOf(null, null))
    }

    @Test
    fun zero_build_words_stay_battle_royale_and_keep_sprites() {
        assertEquals(PlayMode.BATTLE_ROYALE, ShellTabs.modeOf("Zero Build"))
        assertEquals(
            PlayMode.BATTLE_ROYALE,
            ShellTabs.modeOf(null, "Mode, Zero Build Duos. Fill on. Party of two.")
        )
        assertEquals(PlayMode.BATTLE_ROYALE, ShellTabs.modeOf(null, "Zero Build Battle Royale"))
        assertTrue(ShellTabs.bar(ShellTabs.modeOf("Zero Build")).contains(ShellTab.SPRITES))
        assertEquals(PlayMode.RELOAD, ShellTabs.modeOf(null, "Zero Build Reload"))
        assertTrue(ShellTabs.bar(ShellTabs.modeOf(null, "Zero Build Reload")).contains(ShellTab.SPRITES))
    }

    @Test
    fun a_tab_he_cannot_use_says_why_in_one_sentence() {
        assertEquals(
            "Sprites. Sprites are only in Battle Royale and Reload, and this mode has none.",
            TabSpeech.unusable(ShellTab.SPRITES, PlayMode.OTHER)
        )
        assertEquals(null, TabSpeech.unusable(ShellTab.SPRITES, PlayMode.RELOAD))
        assertEquals(null, TabSpeech.unusable(ShellTab.HOME, PlayMode.OTHER))
    }

    @Test
    fun every_tab_announces_its_own_name_first() {
        assertEquals("Home.", TabSpeech.announcement(ShellTab.HOME))
        assertEquals("Settings.", TabSpeech.announcement(ShellTab.SETTINGS))
        assertTrue(
            TabSpeech.announcement(ShellTab.PARTY, partyPlayers = 2, isLeader = false)
                .startsWith("Party. 2 players. You are not the leader.")
        )
    }
}
