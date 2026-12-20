package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.IslandPrivacy

/**
 * The words of the Creative island screen.
 *
 * The app reads islands from fortnite.gg and starts one with its island code.
 * A Party choice island offers Public and Private: the app writes the choice
 * to the party key `Default:PreferredPrivacy_s`, reads the party back, and
 * then sends the island launch link. A creator-set Public or Private island is
 * shown as fixed text.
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
            "Choose Public or Private. The app sets this in your party before launch."
        IslandPrivacy.UNKNOWN ->
            "The island's privacy was not read. The island starts with Fortnite's default."
    }

    /** One sentence for TalkBack, including the selected choice on a Party choice island. */
    fun privacySpoken(
        privacy: IslandPrivacy,
        choice: IslandLaunchPrivacy = IslandLaunchPrivacy.PUBLIC
    ): String = when (privacy) {
        IslandPrivacy.UNKNOWN ->
            "Island privacy was not read. The island starts with Fortnite's default."
        IslandPrivacy.PARTY_CHOICE -> {
            val other = if (choice == IslandLaunchPrivacy.PUBLIC) {
                "Choose Private for only your party."
            } else {
                "Choose Public for anyone to join."
            }
            "Party choice. ${choice.label} is selected. $other"
        }
        else -> "${privacy.label}. ${privacyDetail(privacy)}"
    }

    /** Said after Public or Private is chosen, before anything is sent. */
    fun privacyChoiceSpoken(choice: IslandLaunchPrivacy): String =
        "Island privacy will be ${choice.label}. ${choice.detail}"

    /** The spoken label of one choice button, with its selected state. */
    fun privacyButtonSpoken(choice: IslandLaunchPrivacy, selected: Boolean): String =
        "${choice.label}. ${choice.detail} " +
            if (selected) "Selected." else "Not selected. Choose ${choice.label}."

    /** The Start button's description, naming the chosen privacy when there is one. */
    fun startSpoken(
        title: String,
        privacy: IslandPrivacy,
        choice: IslandLaunchPrivacy
    ): String =
        if (privacy == IslandPrivacy.PARTY_CHOICE) {
            "Start $title as ${choice.label}. Opens it in Fortnite."
        } else {
            "Start $title. Opens it in Fortnite."
        }
}
