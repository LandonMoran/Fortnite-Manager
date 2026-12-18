package com.fortnitecloudsync.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabStateTest {

    @Test
    fun the_bar_holds_seven_tabs_in_the_order_he_asked_for() {
        assertEquals(
            listOf("Home", "Quests", "Battle Pass", "Locker", "Party", "Settings", "Sprites"),
            ShellTabs.bar(PlayMode.BATTLE_ROYALE).map { it.label }
        )
    }

    @Test
    fun there_is_no_presence_tab_and_no_shop_tab_in_the_bar() {
        assertTrue(ShellTabs.all.none { it.label == "Presence" })
        assertTrue(ShellTabs.bar(PlayMode.RELOAD).none { it == ShellTab.SHOP })
        // The Shop screen is not deleted: Home carries one row that opens it.
        assertTrue(ShellTabs.all.contains(ShellTab.SHOP))
    }

    @Test
    fun the_shop_keeps_home_selected_in_the_bar() {
        assertEquals(ShellTab.HOME, ShellTabs.barSelection(ShellTab.SHOP))
        assertEquals(ShellTab.HOME, ShellTabs.barSelection(ShellTab.HOME))
        ShellTabs.all.filter { it != ShellTab.SHOP }.forEach { tab ->
            assertEquals(tab, ShellTabs.barSelection(tab))
        }
        assertTrue(ShellTabs.bar(PlayMode.OTHER).contains(ShellTabs.barSelection(ShellTab.SHOP)))
        val shell = java.io.File("src/main/java/com/fortnitecloudsync/ui/ShellScreen.kt").readText()
        assertTrue(shell.contains("val selectedTab = ShellTabs.barSelection(state.shell.tab)"))
        assertTrue(shell.contains("selectedTabIndex = tabs.indexOf(selectedTab)"))
        assertTrue(shell.contains("selected = selectedTab == tab"))
    }

    @Test
    fun the_quests_are_a_tab_of_their_own() {
        assertEquals(ShellTab.QUESTS.label, "Quests")
    }

    @Test
    fun sprites_is_in_the_bar_only_in_battle_royale_and_reload() {
        assertTrue(ShellTabs.bar(PlayMode.BATTLE_ROYALE).contains(ShellTab.SPRITES))
        assertTrue(ShellTabs.bar(PlayMode.RELOAD).contains(ShellTab.SPRITES))
        assertTrue(!ShellTabs.bar(PlayMode.OTHER).contains(ShellTab.SPRITES))
        assertEquals(6, ShellTabs.bar(PlayMode.OTHER).size)
    }

    @Test
    fun every_tab_is_named_by_its_plain_label_for_talkback() {
        ShellTabs.all.forEach { tab -> assertEquals(tab.label, tab.spoken) }
        assertEquals("Home", ShellTab.HOME.spoken)
        assertEquals("Quests", ShellTab.QUESTS.spoken)
        assertEquals("Battle Pass", ShellTab.BATTLE_PASS.spoken)
        assertEquals("Sprites", ShellTab.SPRITES.spoken)
    }

    @Test
    fun the_app_opens_on_home() {
        assertEquals(ShellTab.HOME, ShellTabs.default)
        assertEquals(ShellTab.HOME, ShellState().tab)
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
    fun picking_a_row_asks_for_its_own_team_size() {
        val row = SearchRow("playlist_nobuildbr_squad", "Zero Build", teamSize = 4)
        val state = ShellState().choose(ChangeTarget.row(row))
        assertEquals("playlist_nobuildbr_squad", state.choosingCode)
        assertEquals("Zero Build", state.choosingTarget?.name)
        assertEquals(4, state.choosingTarget?.teams?.size)
        assertNull(state.stopChoosing().choosingCode)
    }

    @Test
    fun opening_a_tab_closes_the_team_size_question() {
        val row = SearchRow("playlist_blitz", "Blitz Royale", teamSize = 1)
        val state = ShellState().choose(ChangeTarget.row(row)).open(ShellTab.PARTY)
        assertNull(state.choosingCode)
        assertEquals(ShellTab.PARTY, state.tab)
    }

    @Test
    fun every_tab_line_says_its_own_name_first_and_only_once() {
        // He cannot see the tab bar, so the name is said when the tab opens.
        ShellTabs.all.forEach { tab ->
            val line = TabSpeech.opening(tab)
            assertTrue(line, line.startsWith(tab.spoken + "."))
            assertTrue(
                "the name is said once: $line",
                Regex(Regex.escape(tab.spoken), RegexOption.IGNORE_CASE).findAll(line).count() == 1
            )
            assertTrue(line, !line.contains(" tab"))
        }
        assertEquals("Settings.", TabSpeech.opening(ShellTab.SETTINGS))
        assertEquals("Battle Pass.", TabSpeech.opening(ShellTab.BATTLE_PASS))
        assertEquals("Home.", TabSpeech.opening(ShellTab.HOME))
        assertEquals("Quests.", TabSpeech.opening(ShellTab.QUESTS))
    }

    @Test
    fun the_sprites_tab_says_its_count_only_after_they_are_read() {
        assertEquals("Sprites. Not read yet.", TabSpeech.opening(ShellTab.SPRITES))

        // The one view: every Sprite he owns, in its Chapter and Season group.
        val read = OwnedSpritesUiState(
            loaded = true,
            heading = "Your Sprites, grouped by Chapter and Season.",
            countLine = "2 Sprites in 1 group.",
            groups = listOf(
                OwnedSpriteGroupLine(
                    "Chapter 7 Season 3, 2 Sprites",
                    listOf(
                        OwnedSpriteLine("Spitfire_Variation_A", "Fire Sprite, level 1 of 5, not mastered."),
                        OwnedSpriteLine("Water_Variant_Base", "Water Sprite, level 1 of 5, not mastered.")
                    )
                )
            ),
            totalCount = 2,
            groupCount = 1
        )
        assertEquals("Sprites. 2 Sprites in 1 group.", TabSpeech.opening(ShellTab.SPRITES, sprites = read))
        assertEquals(
            "Sprites. No Sprites yet.",
            TabSpeech.opening(ShellTab.SPRITES, sprites = OwnedSpritesUiState(loaded = true))
        )
        assertEquals(
            "Sprites. 1 Sprite in 1 group.",
            TabSpeech.opening(
                ShellTab.SPRITES,
                sprites = OwnedSpritesUiState(loaded = true, totalCount = 1, groupCount = 1)
            )
        )
    }

    @Test
    fun the_sprites_tab_counts_every_sprite_and_every_group() {
        val all = OwnedSpritesUiState(
            loaded = true,
            countLine = "3 Sprites in 2 groups.",
            heading = "Your Sprites, grouped by Chapter and Season.",
            totalCount = 3,
            groupCount = 2
        )
        assertEquals("Sprites. 3 Sprites in 2 groups.", TabSpeech.opening(ShellTab.SPRITES, sprites = all))
        assertEquals(
            "Sprites. No Sprites yet.",
            TabSpeech.opening(ShellTab.SPRITES, sprites = all.copy(totalCount = 0, groupCount = 0))
        )
    }

    @Test
    fun the_locker_tab_says_its_counts_only_after_they_are_read() {
        assertEquals("Locker. Not read yet.", TabSpeech.opening(ShellTab.LOCKER))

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
            "Locker. 2 slots, 1 preset, 4 archived items.",
            TabSpeech.opening(ShellTab.LOCKER, locker = read)
        )
    }

    @Test
    fun the_shop_tab_says_the_count_and_the_part_that_was_read() {
        assertEquals("Shop. Not read yet.", TabSpeech.opening(ShellTab.SHOP))

        val read = ShopUiState(
            loaded = true,
            part = ShopPart.DAILY,
            lines = listOf(
                ShopLine("a", "Skin", "800", 800, false),
                ShopLine("b", "Pickaxe", "1,200", 1200, true)
            )
        )
        assertEquals(
            "Shop. 2 offers in the Daily part.",
            TabSpeech.opening(ShellTab.SHOP, shop = read)
        )
    }

    @Test
    fun the_party_tab_says_how_many_players_or_that_there_is_no_party() {
        assertEquals("Party. Not read yet.", TabSpeech.opening(ShellTab.PARTY))
        assertEquals("Party. No party.", TabSpeech.opening(ShellTab.PARTY, partyPlayers = 0))
        assertEquals("Party. 1 player.", TabSpeech.opening(ShellTab.PARTY, partyPlayers = 1))
        assertEquals("Party. 2 players.", TabSpeech.opening(ShellTab.PARTY, partyPlayers = 2))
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
    fun the_presence_tab_says_one_player_left_in_the_singular() {
        val reading = PresenceUiState(
            playersLeft = 1,
            checked = true,
            sentence = "1 player left",
            mode = "Reload",
            inMatch = true
        )
        assertEquals("1 player left. Reload. In a match.", TabSpeech.presence(reading))
    }

    @Test
    fun the_presence_tab_invents_nothing_without_a_number() {
        val reading = PresenceUiState(checked = true, mode = "Reload", inMatch = true)
        assertEquals("Epic sent no number. Reload.", TabSpeech.presence(reading))
        assertEquals("No reading yet.", TabSpeech.presence(null))
        assertEquals("No reading yet.", TabSpeech.presence(PresenceUiState()))
    }
}
