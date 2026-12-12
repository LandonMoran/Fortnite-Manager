package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabStateTest {

    @Test
    fun there_are_exactly_seven_tabs_in_the_order_he_asked_for() {
        assertEquals(
            listOf(
                "Settings", "Locker", "Shop", "Progress",
                "Battle Pass", "Party", "Presence"
            ),
            ShellTabs.all.map { it.label }
        )
        assertEquals(7, ShellTabs.all.size)
    }

    @Test
    fun the_quests_are_not_a_tab_of_their_own() {
        assertTrue(ShellTabs.all.none { it.label == "Quests" })
    }

    @Test
    fun every_tab_has_a_plain_spoken_name_with_no_word_tab_in_it() {
        // The tab control already carries the role "tab", so a name that ended in
        // "tab" was read as "Settings tab, tab".
        ShellTabs.all.forEach { tab ->
            assertEquals(tab.label, tab.spoken)
            assertTrue(tab.spoken, !tab.spoken.contains("tab", ignoreCase = true))
        }
        assertEquals("Presence", ShellTab.PRESENCE.spoken)
        assertEquals("Battle Pass", ShellTab.BATTLE_PASS.spoken)
    }

    @Test
    fun locker_shop_progress_and_the_pass_are_their_own_tabs() {
        assertEquals(ShellTab.LOCKER.ordinal + 1, ShellTab.SHOP.ordinal)
        assertEquals(ShellTab.SHOP.ordinal + 1, ShellTab.PROGRESS.ordinal)
        assertEquals(ShellTab.PROGRESS.ordinal + 1, ShellTab.BATTLE_PASS.ordinal)
        assertEquals(ShellTab.BATTLE_PASS.ordinal + 1, ShellTab.PARTY.ordinal)
        assertEquals(ShellTab.PARTY.ordinal + 1, ShellTab.PRESENCE.ordinal)
    }

    @Test
    fun the_app_opens_on_settings() {
        assertEquals(ShellTab.SETTINGS, ShellTabs.default)
        assertEquals(ShellTab.SETTINGS, ShellState().tab)
    }

    @Test
    fun every_tab_can_be_opened() {
        var state = ShellState()
        for (tab in ShellTabs.all) {
            state = state.open(tab)
            assertEquals(tab, state.tab)
        }
    }

    @Test
    fun picking_a_mode_asks_for_a_team_size() {
        val state = ShellState().choose("zero-build")
        assertEquals("zero-build", state.choosingModeKey)
        assertEquals("Zero Build", state.choosingMode?.name)
        assertNull(state.stopChoosing().choosingMode)
    }

    @Test
    fun opening_a_tab_closes_the_team_size_question() {
        val state = ShellState().choose("blitz").open(ShellTab.PARTY)
        assertNull(state.choosingModeKey)
        assertEquals(ShellTab.PARTY, state.tab)
    }

    @Test
    fun opening_a_tab_never_says_the_name_the_control_already_said() {
        // Selecting a tab announces it once: the control says the name, and the
        // app adds only the state. No tab sentence starts with the tab's name.
        ShellTabs.all.forEach { tab ->
            val line = TabSpeech.opening(tab)
            assertTrue(line, !line.startsWith(tab.label))
            assertTrue(line, !line.contains(" tab", ignoreCase = true))
        }
        assertEquals("", TabSpeech.opening(ShellTab.BATTLE_PASS))
        assertEquals("", TabSpeech.opening(ShellTab.SETTINGS))
    }

    @Test
    fun one_tab_selection_is_one_utterance() {
        val line = TabSpeech.announcement(
            tab = ShellTab.PARTY,
            partyPlayers = 3,
            isLeader = true,
            statusLine = "Zero Build, solo, no fill. Party of three. You are the leader."
        )
        assertEquals(
            "3 players. You are the leader. " +
                "Zero Build, solo, no fill. Party of three. You are the leader.",
            line
        )
        // A tab with nothing to add and no status line says nothing at all.
        assertEquals("", TabSpeech.announcement(ShellTab.SETTINGS))
    }

    @Test
    fun the_locker_tab_says_its_counts_only_after_they_are_read() {
        assertEquals("Not read yet.", TabSpeech.opening(ShellTab.LOCKER))

        val read = LockerUiState(
            loaded = true,
            slots = listOf(
                LockerSlotLine("skins", "Skins", "Peely"),
                LockerSlotLine("backbling", "Back blings", "nothing")
            ),
            presets = listOf(LockerPresetLine(0, "Main")),
            archivedCount = 4
        )
        assertEquals(
            "2 slots, 1 preset, 4 archived items.",
            TabSpeech.opening(ShellTab.LOCKER, locker = read)
        )
    }

    @Test
    fun the_shop_tab_says_the_count_and_the_part_that_was_read() {
        assertEquals("Not read yet.", TabSpeech.opening(ShellTab.SHOP))

        val read = ShopUiState(
            loaded = true,
            part = ShopPart.DAILY,
            lines = listOf(
                ShopLine("a", "Skin", "800", 800, false),
                ShopLine("b", "Pickaxe", "1,200", 1200, true)
            )
        )
        assertEquals(
            "2 offers in the Daily part.",
            TabSpeech.opening(ShellTab.SHOP, shop = read)
        )
    }

    @Test
    fun the_party_tab_says_how_many_players_or_that_there_is_no_party() {
        assertEquals("Not read yet.", TabSpeech.opening(ShellTab.PARTY))
        assertEquals("No party.", TabSpeech.opening(ShellTab.PARTY, partyPlayers = 0))
        assertEquals("1 player.", TabSpeech.opening(ShellTab.PARTY, partyPlayers = 1))
        assertEquals("2 players.", TabSpeech.opening(ShellTab.PARTY, partyPlayers = 2))
    }

    @Test
    fun no_tab_sentence_uses_a_sight_word() {
        val lines = ShellTabs.all.map { tab -> TabSpeech.opening(tab) } +
            listOf(
                TabSpeech.opening(ShellTab.LOCKER, locker = LockerUiState(loaded = true)),
                TabSpeech.opening(ShellTab.SHOP, shop = ShopUiState(loaded = true)),
                TabSpeech.opening(ShellTab.PARTY, partyPlayers = 3)
            )
        val banned = listOf("see", "look", "view", "tap", "click", "icon", "colour", "color")
        for (line in lines) {
            for (word in banned) {
                assertTrue(
                    "\"$line\" contains \"$word\"",
                    !Regex("\\b${Regex.escape(word)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)
                )
            }
        }
    }

    @Test
    fun the_presence_tab_speaks_the_count_first() {
        val reading = PresenceUiState(
            playersLeft = 47,
            checked = true,
            sentence = "47 players left",
            mode = "Reload",
            inMatch = true
        )
        assertEquals(
            "47 players left. Reload. In a match.",
            TabSpeech.presence(reading)
        )
    }

    @Test
    fun the_presence_tab_invents_nothing_without_a_number() {
        val reading = PresenceUiState(checked = true, mode = "Reload", inMatch = true)
        assertEquals("Epic sent no number. Reload.", TabSpeech.presence(reading))
        assertEquals("No reading yet.", TabSpeech.presence(null))
        assertEquals("No reading yet.", TabSpeech.presence(PresenceUiState()))
    }
}
