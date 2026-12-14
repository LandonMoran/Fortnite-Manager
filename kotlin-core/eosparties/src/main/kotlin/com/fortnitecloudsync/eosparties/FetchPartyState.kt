package com.fortnitecloudsync.eosparties

// The two reads every party action starts from, as FA11y does them:
//
//   GET {base}/users/{me}        the current party, invites to me, requests to join me
//   GET {base}/parties/{partyId} one party record
//
// A 404 is not an error here. On the user call it means "no party"; on the
// party call it means the party is gone (an expired invite).
class FetchPartyState(private val api: EosPartyApi) {

    fun state(): PartyState {
        val response = api.raw("GET", "/users/" + api.selfId(), operation = "reading your party")
        if (response.status == 404) return PartyState.NONE
        if (!response.isSuccess) {
            // A refused link keeps its own sentence: the token path retried once
            // already. Every other status takes the table's sentence, so a busy
            // service (429) and a broken one (5xx) are never both "not answering".
            val sentence = if (response.status == 401 || response.status == 403) {
                PartyException.PARTY_UNAVAILABLE
            } else {
                null
            }
            throw PartyException.fromMessage("reading your party", response.status, sentence)
        }
        return PartyStateParser.parseState(response.body)
    }

    fun party(partyId: String): PartyInfo? {
        val response = api.raw("GET", "/parties/" + partyId, operation = "reading the party")
        if (response.status == 404) return null
        if (!response.isSuccess) {
            val sentence = if (response.status == 401 || response.status == 403) {
                PartyException.PARTY_UNAVAILABLE
            } else {
                null
            }
            throw PartyException.fromMessage("reading the party", response.status, sentence)
        }
        val root = Json.mapOrNull(Json.parse(response.body)) ?: return null
        return PartyStateParser.parsePartyRecord(root["current"] ?: root)
    }
}
