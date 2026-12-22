package com.fortnitecloudsync.data

/**
 * The words of the Creative island screen.
 *
 * The app reads islands from fortnite.gg and starts one with its island code.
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
    const val START_BUTTON = "Start island"

    const val EMPTY_QUERY = "Type an island name to search fortnite.gg."
    const val NO_MATCH = "No island has that code. Check the 12 digits and try again."
    const val NO_ISLAND_CHOSEN = "Choose a Creative island first."

    /** The Start button's description. */
    fun startSpoken(title: String): String = "Start $title. Opens it in Fortnite."
}
