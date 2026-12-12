package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyState

/**
 * The three words a change speaks first, read from the party record.
 *
 * A record that does not name a mode falls back to his usual mode, so the
 * sentence is never empty. The team size comes from the link code when the code
 * names one, and from the party size when it does not (plain Battle Royale).
 */
object PartyNowReader {

    fun of(
        state: PartyState?,
        usual: UsualMode,
        accountId: String,
        joinability: Joinability? = null
    ): PartyNow {
        val party = state?.party
        val code = party?.let { PartyStatusLine.playlistCode(it, accountId) }
        val named = code?.let { PartyStatusLine.describe(it) }
        val fill = party?.let { PartyStatusLine.fillSetting(it, accountId) }
        return PartyNow(
            modeName = named?.first ?: usual.modeName,
            teamWord = named?.second ?: usual.teamWord,
            fill = when (fill) {
                true -> Fill.ON
                false -> Fill.OFF
                null -> if (usual.fill) Fill.ON else Fill.OFF
            },
            joinability = joinability
        )
    }
}
