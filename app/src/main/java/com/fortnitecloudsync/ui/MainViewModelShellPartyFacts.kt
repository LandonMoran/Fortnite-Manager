package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.Fill
import com.fortnitecloudsync.data.FillSwitch
import com.fortnitecloudsync.data.PartyStatusLine
import com.fortnitecloudsync.eosparties.PartyState

/**
 * Said by the mode shortcut when no mode has been picked on this install. No code
 * is kept, so nothing can be sent and the app does not choose one itself.
 */
internal const val NO_MODE_KEPT =
    "No mode is saved yet. Pick one from Fortnite's mode list once, then the shortcut works."

/**
 * The Fill value a team change is sent with.
 *
 * His answer comes first, then the live party, then the value he chose to save.
 * A change with no Fill at all is not sent: the party PATCH would reset the
 * setting with a guessed value.
 */
internal object FillForChange {

    const val MISSING =
        "Fill is not known for this party, so nothing was sent. Turn Fill on or off on Home first."

    /** Said when no Home Fill switch is visible and the Change flow reopens the Fill question. */
    const val ASK = "Fill is not known for this party. Choose Fill on or off."

    /** Said when Fill was kept in the Fill question while the Home switch is hidden. */
    const val CHOOSE =
        "Fill is not known for this party, so nothing was sent. Choose Fill on or off in this question."

    fun of(chosen: Fill?, live: Fill?, saved: Boolean?): Fill? =
        chosen ?: live ?: saved?.let { if (it) Fill.ON else Fill.OFF }
}

/** True only when Home draws its Fill switch for this state. */
internal fun fillControlVisible(state: AppState): Boolean =
    state.partyId.isNotBlank() &&
        (state.partyTeam.isNullOrBlank() || FillSwitch.visible(state.partyTeam))

/** The live party facts Home reads: the playlist, the team size and Fill. */
data class LivePartyFacts(val playlist: String, val team: String, val fill: Fill?)

/** Reads the three facts from the party record, and nothing from a saved value. */
object PartyFactsReader {

    fun of(state: PartyState?, accountId: String): LivePartyFacts? {
        val party = state?.party ?: return null
        val code = PartyStatusLine.playlistCode(party, accountId) ?: return null
        val named = PartyStatusLine.describe(code) ?: return null
        val teamKey = PartyStatusLine.teamFor(party, code)
        val team = teamKey?.let {
            if (it.equals("stack", ignoreCase = true) || it.equals("sixstack", ignoreCase = true)) {
                "Six Stack"
            } else {
                PartyWords.teamWord(it)
            }
        }.orEmpty()
        return LivePartyFacts(
            playlist = named.first,
            team = team,
            fill = fillOf(state, accountId)
        )
    }

    /** The live Fill even when the playlist or mode cannot be read. */
    fun fillOf(state: PartyState?, accountId: String): Fill? {
        val party = state?.party?.takeIf { it.id.isNotBlank() } ?: return null
        return PartyStatusLine.fillSetting(party, accountId)?.let { if (it) Fill.ON else Fill.OFF }
    }
}
