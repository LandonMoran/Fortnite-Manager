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
            // The spoken sentence also names the HTTP status and Epic's errorCode.
            val sentence = if (response.status == 401 || response.status == 403) {
                PartyException.PARTY_UNAVAILABLE
            } else {
                null
            }
            throw PartyException.forRead("reading your party", response, sentence)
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
            throw PartyException.forRead("reading the party", response, sentence)
        }
        // A 200 whose body is not JSON is a failed read, not a party that is gone.
        // Returning null here said `the party has closed` for an unreadable page.
        val root = try {
            Json.mapOrNull(Json.parse(response.body))
        } catch (e: Exception) {
            null
        } ?: throw PartyException.forRead(
            operation = "reading the party",
            response = response,
            message = PartyException.PARTY_READ_FAILED
        )
        return PartyStateParser.parsePartyRecord(root["current"] ?: root)
    }
}
