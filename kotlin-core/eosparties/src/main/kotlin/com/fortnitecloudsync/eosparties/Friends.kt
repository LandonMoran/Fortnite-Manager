package com.fortnitecloudsync.eosparties

import java.util.UUID

// One friend, as the invite screen speaks them: the account id the party invite
// needs, and the name to say.
data class Friend(val accountId: String, val displayName: String)

// One person who asked to be a friend. The friends summary carries these under
// "incomingRequests"; accept and decline are the two writes below.
data class FriendRequest(val accountId: String, val displayName: String = "")

// The friend list, and the two answers to a friend request, from Epic's friends
// service:
//
//   GET    {base}/friends/api/v1/{accountId}/summary
//   POST   {base}/friends/api/v1/{me}/friends/{friendId}
//   DELETE {base}/friends/api/v1/{me}/friends/{friendId}
//
// POST adds a friend, and accepts the incoming request when one is waiting
// (fortnitepy `friends_add_or_accept`, Epic FriendsService `Friend/Add.md`).
// DELETE declines an incoming request, cancels an outgoing one, or removes a
// friend (fortnitepy `friends_remove_or_decline`, `Friend/Remove.md`). The friend
// is the last path segment; the caller is the middle one.
//
// The token is the app's plain Epic sign-in token (`eg1`), the one every working
// friends client sends. The party (EAS) token is refused by this service; see
// docs/EOS_PARTIES.md.
//
// The answer holds every friend under "friends". A friend is skipped when it has
// no account id, and when it sits in the BLOCKED group, because an invite to that
// account is refused by the service anyway.
//
// The friends service is not the party service, so this class sends its own
// request. It copies EosPartyApi's headers exactly: one Bearer token, one Accept,
// one correlation id and the one user agent every Epic call in the app uses. A
// write carries no body, so it also carries no Content-Type.
class Friends(
    private val transport: PartyTransport,
    private val accessToken: () -> String?,
    private val accountId: String,
    private val friendsBaseUrl: String = DEFAULT_FRIENDS_BASE_URL,
    private val newCorrelationId: () -> String = { UUID.randomUUID().toString() },
    private val userAgent: String = EpicUserAgent.VALUE
) {

    /** Every friend of this account. */
    fun all(): List<Friend> {
        val root = readSummary() ?: return emptyList()

        return Json.listOrNull(root["friends"]).orEmpty().mapNotNull { item ->
            val record = Json.mapOrNull(item) ?: return@mapNotNull null
            val id = Json.text(record["accountId"]).orEmpty()
            if (id.isBlank()) return@mapNotNull null
            if (blocked(record)) return@mapNotNull null
            val name = Json.text(record["displayName"])
                ?: Json.text(record["alias"])
                ?: ""
            Friend(id, name)
        }
    }

    /**
     * The people who asked to be this account's friend, from the same summary read.
     * One call answers both lists, so [requests] sends the same request as [all].
     */
    fun requests(): List<FriendRequest> {
        val root = readSummary() ?: return emptyList()

        return Json.listOrNull(root["incomingRequests"]).orEmpty().mapNotNull { item ->
            val record = Json.mapOrNull(item) ?: return@mapNotNull null
            val id = Json.text(record["accountId"]).orEmpty()
            if (id.isBlank()) return@mapNotNull null
            val name = Json.text(record["displayName"])
                ?: Json.text(record["alias"])
                ?: ""
            FriendRequest(id, name)
        }
    }

    /**
     * Accept one friend request. The service answers 200 or 204; a 404 means the
     * request is gone, which is a sentence for the caller, not a retry.
     */
    fun accept(request: FriendRequest): PartyResponse =
        answer(request.accountId, "POST", ACCEPTING)

    /**
     * Decline one friend request. A 404 means there is no request left, which is
     * the same end state as a decline, so it is returned rather than thrown.
     */
    fun decline(request: FriendRequest): PartyResponse =
        answer(request.accountId, "DELETE", DECLINING)

    /** One read of the friends summary, or null when the body is not an object. */
    private fun readSummary(): Map<String, Any?>? {
        val token = tokenOrThrow(READING)

        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = summaryUrl(),
                    headers = headers(token),
                    body = null
                )
            )
        } catch (e: Exception) {
            throw PartyException.fromMessage(
                operation = READING,
                status = null,
                message = "The connection failed during $READING. Check your connection."
            )
        }

        if (!response.isSuccess) {
            throw PartyException.fromResponse(READING, response, readSentence(response.status))
        }

        return try {
            Json.mapOrNull(Json.parse(response.body))
        } catch (e: Exception) {
            null
        }
    }

    /** The write behind accept and decline: one call, no body. */
    private fun answer(friendAccountId: String, method: String, operation: String): PartyResponse {
        if (friendAccountId.isBlank()) {
            throw PartyException.fromMessage(
                operation = operation,
                status = null,
                message = "I do not know which player that is."
            )
        }
        val token = tokenOrThrow(operation)

        val response = try {
            transport.send(
                PartyRequest(
                    method = method,
                    url = friendUrl(friendAccountId),
                    headers = headers(token),
                    body = null
                )
            )
        } catch (e: Exception) {
            throw PartyException.fromMessage(
                operation = operation,
                status = null,
                message = "The connection failed during $operation. Check your connection."
            )
        }

        if (response.isSuccess) return response
        // A decline of a request that is already gone reaches the same end state.
        if (response.status == 404 && method == "DELETE") return response
        throw PartyException.fromResponse(operation, response, sentence(response.status))
    }

    private fun tokenOrThrow(operation: String): String {
        val token = accessToken()
        if (token.isNullOrBlank()) {
            throw PartyException.fromMessage(
                operation = operation,
                status = null,
                message = "You are not signed in, so I cannot do $operation."
            )
        }
        return token
    }

    private fun headers(token: String): Map<String, String> = mapOf(
        "Authorization" to "Bearer $token",
        "Accept" to "application/json",
        "X-Epic-Correlation-ID" to newCorrelationId(),
        "User-Agent" to userAgent
    )

    private fun summaryUrl(): String =
        friendsBaseUrl.trimEnd('/') + "/friends/api/v1/" +
            PartyJson.encode(accountId) + "/summary"

    private fun friendUrl(friendAccountId: String): String =
        friendsBaseUrl.trimEnd('/') + "/friends/api/v1/" +
            PartyJson.encode(accountId) + "/friends/" +
            PartyJson.encode(friendAccountId)

    /** A failed read says the list could not be read, not that a request failed. */
    private fun readSentence(status: Int): String = when (status) {
        401, 403 -> "Epic refused the friend list. Sign in again."
        404 -> "Epic could not find your friend list."
        429 -> "Epic is busy. Try again in a moment."
        in 500..599 -> "Epic had a problem with the friend list. Try again in a moment."
        else -> "The friend list could not be read. Epic sent code $status."
    }

    /**
     * The friends service is not the party service, so its refusals say friends.
     * One short sentence each, because every one of them is spoken.
     */
    private fun sentence(status: Int): String = when (status) {
        400 -> "Epic did not accept the friend request. Check the name and try again."
        401, 403 -> "Epic refused the friend request. Sign in again."
        404 -> "That friend request is gone. Read your friend requests again."
        409 -> "You are already friends with that player."
        429 -> "Epic is busy. Try again in a moment."
        in 500..599 -> "Epic had a problem with the friend request. Try again in a moment."
        else -> "Epic refused the friend request. It sent code $status."
    }

    /**
     * The friends whose name holds [query], in name order, at most ten. A blank
     * query asks for nothing, so it makes no call.
     */
    fun search(query: String): List<Friend> {
        val wanted = query.trim()
        if (wanted.isEmpty()) return emptyList()
        return all()
            .filter { it.displayName.contains(wanted, ignoreCase = true) }
            .sortedBy { it.displayName.lowercase() }
            .take(MAX_RESULTS)
    }

    private fun blocked(record: Map<String, Any?>): Boolean =
        Json.listOrNull(record["groups"]).orEmpty()
            .mapNotNull { Json.text(it) }
            .any { it.equals("BLOCKED", ignoreCase = true) }

    companion object {
        const val DEFAULT_FRIENDS_BASE_URL = "https://friends-public-service-prod06.ol.epicgames.com"

        /** Enough to read out, few enough to tap without scrolling for long. */
        const val MAX_RESULTS = 10

        private const val READING = "reading your friends"
        private const val ACCEPTING = "accepting the friend request"
        private const val DECLINING = "declining the friend request"
    }
}
