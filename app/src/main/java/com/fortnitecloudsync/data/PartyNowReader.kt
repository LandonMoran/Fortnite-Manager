package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyState

/**
 * The three words a change speaks first, read from the party record.
 *
 * Nothing is filled in from a saved value. A party that does not name a mode
 * leaves [PartyNow.modeName] empty, and the sentence says so; a party that does
 * not say whether fill is on leaves [PartyNow.fill] null, and the sentence says
 * that too. A saved mode is only ever called saved, and it is never spoken as the
 * party he is in now.
 *
 * The team size comes from the link code when the code names one, and from the
 * party size when it does not (plain Battle Royale).
 */
object PartyNowReader {

    @Suppress("UNUSED_PARAMETER")
    fun of(
        state: PartyState?,
        usual: UsualMode,
        accountId: String,
        joinability: Joinability? = null
    ): PartyNow {
        // `usual` is kept for the callers, and is never read here: a saved mode is
        // not the live party, and saying it was would be a lie he cannot check.
        val party = state?.party
        val code = party?.let { PartyStatusLine.playlistCode(it, accountId) }
        val named = code?.let { PartyStatusLine.describe(it) }
        val fill = party?.let { PartyStatusLine.fillSetting(it, accountId) }
        // The team size comes from the code when the code ends with one, then
        // from the party size. A party that names no mode names no team either.
        val team = if (named == null) {
            ""
        } else {
            val key = PartyStatusLine.teamFromCode(code)
                ?: named.second
                ?: party.memberIds.size.takeIf { it > 0 }
                    ?.let { PartyStatusLine.teamFromSize(it) }
                ?: PartyStatusLine.partySize(party)?.let { PartyStatusLine.teamFromSize(it) }
            key?.let { TeamSize.byKey(it) }?.let { BattleRoyale.teamWord(it) }.orEmpty()
        }
        return PartyNow(
            modeName = named?.first.orEmpty(),
            teamWord = team,
            fill = when (fill) {
                true -> Fill.ON
                false -> Fill.OFF
                null -> null
            },
            joinability = joinability
        )
    }
}
