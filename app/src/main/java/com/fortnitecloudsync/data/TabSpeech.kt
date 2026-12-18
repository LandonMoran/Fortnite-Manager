package com.fortnitecloudsync.data

import com.fortnitecloudsync.sprites.SpritesText

/**
 * The one line said when a tab opens: the tab's own name first, then the state it
 * holds, then the status line when he asked for it.
 *
 * He cannot see the tab bar, so the name is said here as well as on the tab
 * control: that is what tells him which screen he is on.
 *
 * A count is said only when it was read. Nothing here invents a number: a tab
 * whose data has not arrived says so, and the count comes later.
 */
object TabSpeech {

    /**
     * The one utterance for a tab that just opened. Never empty: the tab's name is
     * always said, so no tab is a silent screen.
     */
    fun announcement(
        tab: ShellTab,
        presence: PresenceUiState? = null,
        locker: LockerUiState? = null,
        shop: ShopUiState? = null,
        /** How many players are in the party, or null when the party was not read or its size is unknown. */
        partyPlayers: Int? = null,
        /** True when the party record has an id, false when it has none, null before a read. */
        partyHasId: Boolean? = null,
        /** True when he leads the party, false when not, null when not read. */
        isLeader: Boolean? = null,
        /** His own Sprites, or null before they are read. */
        sprites: OwnedSpritesUiState? = null,
        /** The status line, when the app setting asks for it. Otherwise null. */
        statusLine: String? = null,
        /** The mode the live party names, for the tabs that depend on it. */
        mode: PlayMode = PlayMode.BATTLE_ROYALE
    ): String {
        val state = state(tab, presence, locker, shop, partyPlayers, isLeader, sprites, mode, partyHasId)
        return listOf(tab.spoken + ".", state, statusLine.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }

    /** The same line, for a caller that only needs the state under the name. */
    fun opening(
        tab: ShellTab,
        presence: PresenceUiState? = null,
        locker: LockerUiState? = null,
        shop: ShopUiState? = null,
        partyPlayers: Int? = null,
        partyHasId: Boolean? = null,
        isLeader: Boolean? = null,
        sprites: OwnedSpritesUiState? = null,
        mode: PlayMode = PlayMode.BATTLE_ROYALE
    ): String = announcement(
        tab = tab,
        presence = presence,
        locker = locker,
        shop = shop,
        partyPlayers = partyPlayers,
        partyHasId = partyHasId,
        isLeader = isLeader,
        sprites = sprites,
        mode = mode
    )

    /**
     * Why a tab cannot be used right now, in one full sentence, or null when it can.
     *
     * Sprites is the one tab that depends on the mode. It is not in the bar outside
     * Battle Royale and Reload, so the router asks this before it opens it: a tab he
     * cannot use says why and never opens to an empty screen.
     */
    fun unusable(tab: ShellTab, mode: PlayMode): String? = when {
        tab == ShellTab.SPRITES && !mode.hasSprites ->
            "Sprites. Sprites are only in Battle Royale and Reload, and this mode has none."
        else -> null
    }

    /** The tab's own state, with no tab name in it. Empty when there is none. */
    fun state(
        tab: ShellTab,
        presence: PresenceUiState? = null,
        locker: LockerUiState? = null,
        shop: ShopUiState? = null,
        partyPlayers: Int? = null,
        isLeader: Boolean? = null,
        sprites: OwnedSpritesUiState? = null,
        mode: PlayMode = PlayMode.BATTLE_ROYALE,
        partyHasId: Boolean? = null
    ): String = when (tab) {
        // These four have no count of their own. Their first heading says what
        // they hold, so the tab adds nothing.
        ShellTab.SETTINGS -> ""
        ShellTab.HOME -> ""
        ShellTab.QUESTS -> ""
        ShellTab.BATTLE_PASS -> ""
        ShellTab.SPRITES -> spritesSpeech(sprites)
        ShellTab.LOCKER -> lockerSpeech(locker)
        ShellTab.SHOP -> shopSpeech(shop)
        ShellTab.PARTY -> partySpeech(partyPlayers, isLeader, partyHasId)
    }

    /**
     * The Sprites tab: the count the screen says under its heading, and nothing
     * before the read. Every Sprite he owns is on the screen, in groups by Chapter
     * and Season, so this line is `2 Sprites in 1 group.` and never a season's
     * share of them. The season's free list under them needs no line of its own:
     * its heading says it.
     */
    private fun spritesSpeech(state: OwnedSpritesUiState?): String {
        if (state == null || !state.loaded) return "Not read yet."
        if (state.totalCount == 0) return "No Sprites yet."
        return SpritesText.allCount(state.totalCount, state.groupCount)
    }

    /** The party: how many players, then whether he leads it. */
    fun partySpeech(
        partyPlayers: Int?,
        isLeader: Boolean?,
        partyHasId: Boolean? = null
    ): String = when {
        partyPlayers == null && partyHasId == true -> "Party found; size not known."
        partyPlayers == null && partyHasId == false -> "No party."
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
        // A failed read is said as a failure, never as `Not in a match`: the
        // match was not read, so the app does not know whether there is one.
        state.failure?.let { return it }
        // A playlist the app does not know says the mode is not known, never
        // `Unknown mode`, which names no mode at all.
        val mode = state.mode?.takeIf { it.isNotBlank() } ?: "Mode, not known"
        // His own record with no count is a lobby, or a match Epic sent no number
        // for. Both are readings, and neither is said as a failed read.
        val count = state.playersLeft
            ?: return state.sentence?.takeIf { it.isNotBlank() }
                ?: "Epic sent no number. $mode."
        val place = if (state.inMatch) "In a match." else "Not in a match."
        val left = if (count == 1) "1 player left" else "$count players left"
        return "$left. $mode. $place"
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
