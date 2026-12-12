package com.fortnitecloudsync.data

import com.fortnitecloudsync.sprites.SpritesText

/**
 * The one line said when a tab opens: the state that tab holds, and the status line
 * when he asked for it.
 *
 * It does not say the tab's name. The tab control already says its plain name, its
 * role and whether it is selected when he picks it, so a sentence that began with
 * the name said the name twice. The new screen's first heading names the screen
 * again for anyone who wants it.
 *
 * A count is said only when it was read. Nothing here invents a number: a tab
 * whose data has not arrived says so, and the count comes later.
 */
object TabSpeech {

    /**
     * The one utterance for a tab that just opened. Empty when the tab has nothing
     * to add and no status line was asked for, so nothing is said at all.
     */
    fun announcement(
        tab: ShellTab,
        presence: PresenceUiState? = null,
        locker: LockerUiState? = null,
        shop: ShopUiState? = null,
        /** How many players are in the party, or null when the party was not read. */
        partyPlayers: Int? = null,
        /** True when he leads the party, false when not, null when not read. */
        isLeader: Boolean? = null,
        /** His own Sprites, or null before they are read. */
        sprites: OwnedSpritesUiState? = null,
        /** The status line, when the app setting asks for it. Otherwise null. */
        statusLine: String? = null
    ): String {
        val state = state(tab, presence, locker, shop, partyPlayers, isLeader, sprites)
        return listOf(state, statusLine.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }

    /**
     * The line said when a tab opens. Same as [state]: it holds no tab name, so
     * the tab is not said twice.
     */
    fun opening(
        tab: ShellTab,
        presence: PresenceUiState? = null,
        locker: LockerUiState? = null,
        shop: ShopUiState? = null,
        partyPlayers: Int? = null,
        isLeader: Boolean? = null,
        sprites: OwnedSpritesUiState? = null
    ): String = state(tab, presence, locker, shop, partyPlayers, isLeader, sprites)

    /** The tab's own state, with no tab name in it. Empty when there is none. */
    fun state(
        tab: ShellTab,
        presence: PresenceUiState? = null,
        locker: LockerUiState? = null,
        shop: ShopUiState? = null,
        partyPlayers: Int? = null,
        isLeader: Boolean? = null,
        sprites: OwnedSpritesUiState? = null
    ): String = when (tab) {
        // These three have no count of their own. Their first heading says what
        // they hold, so the tab adds nothing.
        ShellTab.SETTINGS -> ""
        ShellTab.PROGRESS -> ""
        ShellTab.BATTLE_PASS -> ""
        ShellTab.SPRITES -> spritesSpeech(sprites)
        ShellTab.LOCKER -> lockerSpeech(locker)
        ShellTab.SHOP -> shopSpeech(shop)
        ShellTab.PARTY -> partySpeech(partyPlayers, isLeader)
        ShellTab.PRESENCE -> presence(presence)
    }

    /**
     * The Sprites tab: the count the screen says under its heading, and nothing
     * before the read. This season it is `0 of the season's 10.`; with every
     * season on screen it is `2 Sprites in 1 group.` The heading itself names the
     * season, so this line never says it a second time. The season's free list
     * under them needs no line of its own: its heading says it.
     */
    private fun spritesSpeech(state: OwnedSpritesUiState?): String {
        if (state == null || !state.loaded) return "Not read yet."
        if (state.showAll) {
            if (state.totalCount == 0) return "No Sprites yet."
            return SpritesText.allCount(state.totalCount, state.groupCount)
        }
        if (state.countLine.isNotBlank()) return state.countLine
        return when (state.lines.size) {
            0 -> "No Sprites yet."
            1 -> "1 Sprite."
            else -> "${state.lines.size} Sprites."
        }
    }

    /** The party: how many players, then whether he leads it. */
    fun partySpeech(partyPlayers: Int?, isLeader: Boolean?): String = when {
        partyPlayers == null -> "Not read yet."
        partyPlayers <= 0 -> "No party."
        partyPlayers == 1 -> "1 player." + leader(isLeader)
        else -> "$partyPlayers players." + leader(isLeader)
    }

    private fun leader(isLeader: Boolean?): String = when (isLeader) {
        true -> " You are the leader."
        false -> " You are not the leader."
        null -> ""
    }

    /** The Presence tab's own state: the count first, then the mode and the match. */
    fun presence(state: PresenceUiState?): String {
        if (state == null || !state.checked) return "No reading yet."
        val count = state.playersLeft
            ?: return "Epic sent no number. ${state.mode}."
        val place = if (state.inMatch) "In a match." else "Not in a match."
        return "$count players left. ${state.mode}. $place"
    }

    /** The Locker tab: how many slots and presets were read, never more than that. */
    private fun lockerSpeech(state: LockerUiState?): String {
        if (state == null || !state.loaded) return "Not read yet."
        val parts = ArrayList<String>()
        parts.add(if (state.slots.size == 1) "1 slot" else "${state.slots.size} slots")
        if (state.presets.size == 1) parts.add("1 preset")
        if (state.presets.size > 1) parts.add("${state.presets.size} presets")
        if (state.archivedCount == 1) parts.add("1 archived item")
        if (state.archivedCount > 1) parts.add("${state.archivedCount} archived items")
        return parts.joinToString(", ") + "."
    }

    /** The Shop tab: how many entries the open part holds. */
    private fun shopSpeech(state: ShopUiState?): String {
        if (state == null || !state.loaded) return "Not read yet."
        if (state.part == ShopPart.PURCHASES) {
            val count = state.purchases.size
            return when (count) {
                0 -> "No purchases read."
                1 -> "1 purchase."
                else -> "$count purchases."
            }
        }
        val count = state.lines.size
        val part = state.part.label
        return when (count) {
            0 -> "No offers read in the $part part."
            1 -> "1 offer in the $part part."
            else -> "$count offers in the $part part."
        }
    }
}
