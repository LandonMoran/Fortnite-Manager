package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.IslandPrivacy

/**
 * The words of the Creative island screen.
 *
 * The app reads islands from fortnite.gg and starts one with its island code.
 * A creator-set Public or Private island is shown as fixed text. On a Party
 * choice island, Fortnite uses the privacy set in the game. The app cannot
 * change it: live tests on 2026-12-21 showed that a Creative launch writes its
 * own member selection privacy and ignores party privacy keys.
 */
object CreativeMode {
    const val NAME = "Creative"
    const val DETAIL = "Search islands and island codes"
    const val ENTRY_SPOKEN = "Creative. Opens island search and island code lookup."
    const val HEADING = "Creative islands"
    const val BACK_SPOKEN = "Back to modes."
    const val SEARCH_LABEL = "Search Creative islands by name"
    const val SEARCH_BUTTON = "Search islands"
    const val CODE_LABEL = "Island code"
    const val CODE_PLACEHOLDER = "1234-5678-9012"
    const val LOOKUP_BUTTON = "Look up island code"
    const val RESULTS_HEADING = "Search results"
    const val SEARCH_BUSY = "Reading Creative islands from fortnite.gg."
    const val LOOKUP_BUSY = "Looking up the island code."
    const val PRIVACY_BUSY = "Reading the island's privacy."
    const val PRIVACY_HEADING = "Island privacy"
    const val PRIVACY_WAITING =
        "Wait for the island's privacy to finish loading. Nothing was sent."
    const val START_BUTTON = "Start island"

    const val EMPTY_QUERY = "Type an island name to search fortnite.gg."
    const val NO_MATCH = "No island has that code. Check the 12 digits and try again."
    const val NO_ISLAND_CHOSEN = "Choose a Creative island first."

    /** The privacy value and what it means, as text on the screen. */
    fun privacyDetail(privacy: IslandPrivacy): String = when (privacy) {
        IslandPrivacy.PUBLIC ->
            "Anyone can join this island. The island's creator set it to Public."
        IslandPrivacy.PRIVATE ->
            "Only your party can join this island. The island's creator set it to Private."
        IslandPrivacy.PARTY_CHOICE ->
            "Fortnite uses the privacy set in your game. The app cannot change it. " +
                "Set Privacy in Fortnite before you start the island."
        IslandPrivacy.UNKNOWN ->
            "The island's privacy was not read. The island starts with Fortnite's default."
    }

    /** One sentence for TalkBack. */
    fun privacySpoken(privacy: IslandPrivacy): String = when (privacy) {
        IslandPrivacy.UNKNOWN ->
            "Island privacy was not read. The island starts with Fortnite's default."
        IslandPrivacy.PARTY_CHOICE ->
            "Party choice. Fortnite uses the privacy set in your game. " +
                "The app cannot change it."
        else -> "${privacy.label}. ${privacyDetail(privacy)}"
    }

    /** The Start button's description. */
    fun startSpoken(title: String, privacy: IslandPrivacy): String =
        if (privacy == IslandPrivacy.PARTY_CHOICE) {
            "Start $title. Fortnite uses the privacy set in the game."
        } else {
            "Start $title. Opens it in Fortnite."
        }
}
