package com.fortnitecloudsync.data

/**
 * The one line said when a tab opens. It names the tab, then the state that tab
 * holds, so a blind user hears where they are and what is there before any button.
 *
 * A count is said only when it was read. Nothing here invents a number: a tab
 * whose data has not arrived says so, and the count comes later.
 */
object TabSpeech {

    fun opening(
        tab: ShellTab,
        presence: PresenceUiState? = null,
        locker: LockerUiState? = null,
        shop: ShopUiState? = null,
        /** How many players are in the party, or null when the party was not read. */
        partyPlayers: Int? = null
    ): String = when (tab) {
        ShellTab.SETTINGS -> "Settings tab."
        ShellTab.LOCKER -> lockerSpeech(locker)
        ShellTab.SHOP -> shopSpeech(shop)
        ShellTab.PROGRESS -> "Progress tab."
        ShellTab.BATTLE_PASS -> "Battle Pass tab."
        // The Sprites tab reads nothing from his account, so it says the season's
        // count and that the list is not his collection.
        ShellTab.SPRITES -> "Sprites tab. 10 Sprites this season. Not your collection."
        ShellTab.PARTY -> when {
            partyPlayers == null -> "Party tab. Not read yet."
            partyPlayers <= 0 -> "Party tab. No party."
            partyPlayers == 1 -> "Party tab. 1 player."
            else -> "Party tab. $partyPlayers players."
        }
        ShellTab.PRESENCE -> presence(presence)
    }

    /** The Presence tab's own state: the count first, then the mode and the match. */
    fun presence(state: PresenceUiState?): String {
        if (state == null || !state.checked) return "Presence tab. No reading yet."
        val count = state.playersLeft
            ?: return "Presence tab. Epic sent no number. ${state.mode}."
        val place = if (state.inMatch) "In a match" else "Not in a match"
        return "Presence tab. $count players left. ${state.mode}. $place."
    }

    /** The Locker tab: how many slots and presets were read, never more than that. */
    private fun lockerSpeech(state: LockerUiState?): String {
        if (state == null || !state.loaded) return "Locker tab. Not read yet."
        val parts = ArrayList<String>()
        parts.add(if (state.slots.size == 1) "1 slot" else "${state.slots.size} slots")
        if (state.presets.size == 1) parts.add("1 preset")
        if (state.presets.size > 1) parts.add("${state.presets.size} presets")
        if (state.archivedCount == 1) parts.add("1 archived item")
        if (state.archivedCount > 1) parts.add("${state.archivedCount} archived items")
        return "Locker tab. " + parts.joinToString(", ") + "."
    }

    /** The Shop tab: how many entries the open part holds. */
    private fun shopSpeech(state: ShopUiState?): String {
        if (state == null || !state.loaded) return "Shop tab. Not read yet."
        if (state.part == ShopPart.PURCHASES) {
            val count = state.purchases.size
            return when (count) {
                0 -> "Shop tab. No purchases read."
                1 -> "Shop tab. 1 purchase."
                else -> "Shop tab. $count purchases."
            }
        }
        val count = state.lines.size
        val part = state.part.label
        return when (count) {
            0 -> "Shop tab. No offers read in the $part part."
            1 -> "Shop tab. 1 offer in the $part part."
            else -> "Shop tab. $count offers in the $part part."
        }
    }
}
