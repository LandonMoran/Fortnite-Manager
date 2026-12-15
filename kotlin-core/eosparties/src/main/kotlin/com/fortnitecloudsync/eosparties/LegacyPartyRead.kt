package com.fortnitecloudsync.eosparties

/**
 * The live party read, from the game-facing party service.
 *
 *   GET {base}/user/{me}
 *
 * Proved live on 2026-12-15: this call, with the Epic `eg1` token, answered the
 * real Xbox party (members, matchmaking record, fill, revision) while the EOS
 * internal v2 read answered a stale record with empty meta. The path is the
 * singular `user`, exactly as FA11y and the old client call it; the plural
 * `users` path answers 404 there.
 *
 * A 404 is not an error: it means the account is in no party.
 */
class LegacyPartyRead(
    private val transport: PartyTransport,
    private val accessToken: () -> String?,
    private val selfAccountId: String,
    private val baseUrl: String = TokenRoutes.LEGACY_PARTY_BASE_URL,
    private val userAgent: String = EpicUserAgent.VALUE,
    private val log: (String) -> Unit = {}
) {

    fun state(): PartyState {
        val token = accessToken()
        if (token.isNullOrBlank()) {
            throw PartyException.fromMessage(
                operation = "reading your party",
                status = null,
                message = "You are not signed in, so I cannot read your party."
            )
        }
        val url = baseUrl.trimEnd('/') + "/user/" + selfAccountId
        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = url,
                    headers = mapOf(
                        "Authorization" to "Bearer $token",
                        "Accept" to "application/json",
                        "User-Agent" to userAgent
                    ),
                    body = null
                )
            )
        } catch (e: Exception) {
            throw PartyException.fromMessage(
                operation = "reading your party",
                status = null,
                message = "The connection failed during reading your party. Check your connection."
            )
        }
        if (response.status == 404) return PartyState.NONE
        if (!response.isSuccess) {
            val code = PartyException.epicErrorCode(response.body)
            val codePart = if (code.isNullOrBlank()) "" else " [$code]"
            log("Party read: GET /user/$selfAccountId failed (HTTP ${response.status})$codePart.")
            val sentence = if (response.status == 401 || response.status == 403) {
                PartyException.PARTY_UNAVAILABLE
            } else null
            throw PartyException.forRead("reading your party", response, sentence)
        }
        return PartyStateParser.parseState(response.body)
    }
}
