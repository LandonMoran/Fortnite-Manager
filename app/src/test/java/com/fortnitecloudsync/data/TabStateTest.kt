package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabStateTest {

    @Test
    fun there_are_exactly_eight_tabs_in_the_order_he_asked_for() {
        assertEquals(
            listOf(
                "Settings", "Locker", "Shop", "Progress",
                "Battle Pass", "Sprites", "Party", "Presence"
            ),
            ShellTabs.all.map { it.label }
        )
        assertEquals(8, ShellTabs.all.size)
    }

    @Test
    fun the_quests_are_not_a_tab_of_their_own() {
        assertTrue(ShellTabs.all.none { it.label == "Quests" })
    }

    @Test
    fun every_tab_is_named_by_its_plain_label_for_talkback() {
        ShellTabs.all.forEach { tab -> assertEquals(tab.label, tab.spoken) }
        assertEquals("Presence", ShellTab.PRESENCE.spoken)
        assertEquals("Battle Pass", ShellTab.BATTLE_PASS.spoken)
        assertEquals("Sprites", ShellTab.SPRITES.spoken)
    }

    @Test
    fun locker_shop_progress_and_the_pass_are_their_own_tabs() {
        assertEquals(ShellTab.LOCKER.ordinal + 1, ShellTab.SHOP.ordinal)
        assertEquals(ShellTab.SHOP.ordinal + 1, ShellTab.PROGRESS.ordinal)
        assertEquals(ShellTab.PROGRESS.ordinal + 1, ShellTab.BATTLE_PASS.ordinal)
        assertEquals(ShellTab.BATTLE_PASS.ordinal + 1, ShellTab.SPRITES.ordinal)
        assertEquals(ShellTab.SPRITES.ordinal + 1, ShellTab.PARTY.ordinal)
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
    fun no_tab_line_says_the_tab_name_again() {
        ShellTabs.all.forEach { tab ->
            val line = TabSpeech.opening(tab)
            assertTrue(line, !line.contains(" tab"))
        }
        assertEquals("", TabSpeech.opening(ShellTab.SETTINGS))
        assertEquals("", TabSpeech.opening(ShellTab.BATTLE_PASS))
    }

    @Test
    fun the_sprites_tab_says_its_count_only_after_they_are_read() {
        assertEquals("Not read yet.", TabSpeech.opening(ShellTab.SPRITES))

        // The season view on open: the count line the screen says under its heading.
        val read = OwnedSpritesUiState(
            loaded = true,
            heading = "Your Sprites, Infinite Season 1.",
            countLine = "0 of the season's 10.",
            lines = emptyList(),
            otherLine = "You own 2 Sprites from other seasons.",
            totalCount = 2,
            groupCount = 1
        )
        assertEquals("0 of the season's 10.", TabSpeech.opening(ShellTab.SPRITES, sprites = read))
        assertEquals(
            "No Sprites yet.",
            TabSpeech.opening(ShellTab.SPRITES, sprites = OwnedSpritesUiState(loaded = true))
        )
        assertEquals(
            "1 Sprite.",
            TabSpeech.opening(
                ShellTab.SPRITES,
                sprites = OwnedSpritesUiState(
                    loaded = true,
                    lines = listOf(OwnedSpriteLine("Nox", "Nox, level 1 of 5, not mastered."))
                )
            )
        )
    }

    @Test
    fun the_sprites_tab_says_the_group_count_in_the_all_view() {
        val all = OwnedSpritesUiState(
            loaded = true,
            showAll = true,
            countLine = "2 Sprites in 1 group.",
            heading = "Your Sprites, all seasons.",
            totalCount = 2,
            groupCount = 1
        )
        assertEquals("2 Sprites in 1 group.", TabSpeech.opening(ShellTab.SPRITES, sprites = all))
        assertEquals(
            "No Sprites yet.",
            TabSpeech.opening(ShellTab.SPRITES, sprites = all.copy(totalCount = 0, groupCount = 0))
        )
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
