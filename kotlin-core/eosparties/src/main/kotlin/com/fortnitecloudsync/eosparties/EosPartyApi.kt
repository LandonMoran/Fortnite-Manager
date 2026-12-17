package com.fortnitecloudsync.eosparties

import com.fortnitecloud.http.Redactor
import com.fortnitecloud.http.TokenRepair
import java.util.UUID

// One place that knows the party service address, the auth header and the JSON
// shape of an error. The feature classes below only know their own route.
//
// Address and routes follow the reference implementation, FA11y
// (lib/utilities/epic_eos.py): https://api.epicgames.dev/epic/party/internal
// plus /v2/... . See docs/EOS_PARTIES.md for the evidence behind every path.
class EosPartyApi(
    private val transport: PartyTransport,
    private val accessToken: () -> String?,
    private val selfAccountId: String,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val newCorrelationId: () -> String = { UUID.randomUUID().toString() },
    private val userAgent: String = DEFAULT_USER_AGENT,
    /**
     * Asked once when the service refuses the party token with 401. It mints a
     * fresh party token, and the call is sent one more time. A 403 is the service
     * refusing the action itself, which a fresh token cannot mend, so a 403 never
     * costs a second send. Null means the caller cannot mint one, so the refusal
     * is reported as it is.
     */
    private val renewToken: (() -> String?)? = null,
    /** The status log. One line per refusal, with the step, the status and Epic's code. */
    private val log: (String) -> Unit = {}
) {

    // Sends the call and returns whatever the service answered, without judging
    // the status. The reads need this: a 404 from a party call is an answer
    // ("no party"), not a failure.
    //
    // A 401 means the party token is not accepted any more: the saved party
    // tokens are thrown away once, one fresh token is minted, and the same call is
    // sent one more time. A 403 means the service refused this action, so the
    // call is not sent again: a second send of an action that was refused is a
    // second action, and for an invite or a join it is a second invite or join.
    // There is no loop: at most one fresh token and one retry per call.
    fun raw(
        method: String,
        path: String,
        body: String? = null,
        operation: String
    ): PartyResponse {
        val token = accessToken()
        if (token.isNullOrBlank()) {
            throw PartyException.fromMessage(
                operation = operation,
                status = null,
                message = notSignedIn(operation)
            )
        }

        val response = TokenRepair.onceResponse(
            statusOf = { it.status },
            oldToken = token,
            renew = { runCatching { renewToken?.invoke() }.getOrNull() },
            call = { attempt -> send(attempt, method, path, body, operation) },
            onRenewed = { first ->
                log(
                    "Party call: $operation (${Redactor.redactUrl("$method $path")}) was refused " +
                        "(HTTP ${first.status})" + epicCode(first) +
                        ". Trying once more with a fresh party token."
                )
            }
        )
        if (response.refused) {
            log(
                "Party call: $operation (${Redactor.redactUrl("$method $path")}) failed " +
                    "(HTTP ${response.status})" + epicCode(response) + "."
            )
        }
        return response
    }

    private fun send(
        token: String,
        method: String,
        path: String,
        body: String?,
        operation: String
    ): PartyResponse {
        val request = PartyRequest(
            method = method,
            url = baseUrl + path,
            headers = buildMap {
                put("Authorization", "Bearer $token")
                put("Accept", "application/json")
                // The EOS services log this header on every call. It is safe to
                // add and it makes their support logs match ours.
                put("X-Epic-Correlation-ID", newCorrelationId())
                put("User-Agent", userAgent)
                if (body != null) put("Content-Type", "application/json")
            },
            body = body
        )

        return try {
            transport.send(request)
        } catch (e: Exception) {
            throw PartyException.fromMessage(
                operation = operation,
                status = null,
                message = connectionFailed(operation)
            )
        }
    }

    /** One complete sentence for a missing sign-in, named for the action it stopped. */
    private fun notSignedIn(operation: String): String = when (operation) {
        "reading your party" -> "You are not signed in, so I cannot read your party."
        "reading the party" -> "You are not signed in, so I cannot read the party."
        "the party invite" -> "You are not signed in, so I cannot send the party invite."
        "declining the party invite" -> "You are not signed in, so I cannot decline the party invite."
        "joining the party" -> "You are not signed in, so I cannot join the party."
        "staying in the party" -> "You are not signed in, so I cannot stay in the party."
        "removing the party member" -> "You are not signed in, so I cannot remove the party member."
        "promoting the party member" -> "You are not signed in, so I cannot promote the party member."
        "the request to join" -> "You are not signed in, so I cannot send the request to join."
        "declining the request to join" ->
            "You are not signed in, so I cannot decline the request to join."
        else -> "You are not signed in, so I cannot do that."
    }

    /** One complete sentence for a connection that failed during a party action. */
    private fun connectionFailed(operation: String): String = when (operation) {
        "reading your party" -> "The connection failed while reading your party. Check your connection."
        "reading the party" -> "The connection failed while reading the party. Check your connection."
        "the party invite" -> "The connection failed while sending the party invite. Check your connection."
        "declining the party invite" ->
            "The connection failed while declining the party invite. Check your connection."
        "joining the party" -> "The connection failed while joining the party. Check your connection."
        "staying in the party" -> "The connection failed while staying in the party. Check your connection."
        "removing the party member" ->
            "The connection failed while removing the party member. Check your connection."
        "promoting the party member" ->
            "The connection failed while promoting the party member. Check your connection."
        "the request to join" ->
            "The connection failed while sending the request to join. Check your connection."
        "declining the request to join" ->
            "The connection failed while declining the request to join. Check your connection."
        else -> "The connection failed. Check your connection."
    }

    private fun epicCode(response: PartyResponse): String {
        val code = PartyException.epicErrorCode(response.body)
        return if (code.isNullOrBlank()) "" else " [$code]"
    }

    // Sends the call and treats any status outside 2xx as a failure, except the
    // ones the caller lists in `accept` (409 for an invite that already exists,
    // 404 for a membership that is already gone). `notFound` replaces the 404
    // sentence when the service's answer has a more useful meaning.
    fun request(
        method: String,
        path: String,
        body: String? = null,
        operation: String,
        accept: Set<Int> = emptySet(),
        notFound: String? = null
    ): PartyResponse {
        val response = raw(method, path, body, operation)
        if (response.isSuccess || response.status in accept) return response
        val failure = PartyException.fromResponse(operation, response)
        throw if (response.status == 404 && notFound != null) {
            PartyException.fromMessage(operation, response.status, notFound)
        } else {
            failure
        }
    }

    fun selfId(): String = selfAccountId

    private val PartyResponse.refused: Boolean
        get() = status == 401 || status == 403

    /** Only a 401 is a token that one fresh party token can mend. A 403 is not. */
    private val PartyResponse.tokenExpired: Boolean
        get() = status == 401

    companion object {
        const val DEFAULT_BASE_URL = "https://api.epicgames.dev/epic/party/internal/v2"

        // Fortnite's EOS deployment. The token exchange and every join body use it.
        const val FORTNITE_DEPLOYMENT_ID = "62a9473a2dca46b29ccf17577fcf42d7"

        const val DEFAULT_USER_AGENT = EpicUserAgent.VALUE
    }
}

// The module builds its JSON bodies with Json.write, and encodes path segments
// with this helper. Both are small and fixed, so a JSON library would be weight
// we do not need.
internal object PartyJson {

    fun string(value: String): String = Json.write(value)

    // utf8 percent-encoding for path segments and query values.
    fun encode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
