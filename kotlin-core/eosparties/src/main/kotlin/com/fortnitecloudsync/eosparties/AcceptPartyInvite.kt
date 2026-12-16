package com.fortnitecloudsync.eosparties

// Accepting an invite, step for step as FA11y does it (epic_eos.py,
// EpicParties.accept_invite):
//
// 1. Read the invited party. 404 means the invite expired.
// 2. Read my own state, and take my running game's connection from my party.
// 3. If my party has no such connection, read my party record again and look there.
// 4. No connection at all: the game is not running, so say so.
// 5. Still in another party: leave it (404 is fine; already gone).
// 6. Join the invited party with my own connection, so the running game follows.
class AcceptPartyInvite(private val api: EosPartyApi) {

    fun accept(invite: PartyInvite, abort: () -> Boolean = { false }) {
        fun check() {
            if (abort()) {
                throw PartyException.fromMessage(
                    "joining the party",
                    null,
                    "The sign-in changed, so the party action stopped."
                )
            }
        }

        check()
        val reads = FetchPartyState(api)

        check()
        reads.party(invite.partyId)
            ?: throw PartyException.fromMessage("joining the party", 404, "That invite has expired.")

        check()
        val state = reads.state()
        var connection = state.party?.let { PartyStateParser.gameConnection(it.members, api.selfId()) }
        if (connection == null && state.party != null) {
            check()
            connection = reads.party(state.party.id)
                ?.let { PartyStateParser.gameConnection(it.members, api.selfId()) }
        }
        if (connection == null) {
            throw PartyException.fromMessage("joining the party", null, "Start Fortnite to join a party.")
        }

        check()
        val current = state.party
        if (current != null && current.id != invite.partyId) {
            check()
            KickPartyMember(api).leave(current.id)
            check()
        }

        check()
        JoinPartyById(api).join(invite.partyId, connection)
    }
}
