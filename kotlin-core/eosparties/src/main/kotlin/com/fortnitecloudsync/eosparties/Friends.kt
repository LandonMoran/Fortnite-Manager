package com.fortnitecloudsync.eosparties

import java.util.Locale
import java.util.UUID

// One friend, as the invite screen speaks them: the account id the party invite
// needs, and the name to say.
data class Friend(
    val accountId: String,
    val displayName: String,
    /** `online`, `away` or `offline` when the list said so, else blank. */
    val presence: String = ""
)

// One person who asked to be a friend. The friends service lists these on its
// own route, "incoming"; accept and decline are the two writes below.
data class FriendRequest(val accountId: String, val displayName: String = "")

// The friend list, the friend requests, and the two answers to a request, from
// Epic's friends service:
//
//   GET    {base}/friends/api/v1/{accountId}/summary
//   GET    {base}/friends/api/v1/{accountId}/incoming
//   POST   {base}/friends/api/v1/{me}/friends/{friendId}
//   DELETE {base}/friends/api/v1/{me}/friends/{friendId}
//
// The summary holds the friends under "friends". The requests are a list of
// their own: today the service answers `200 []`, and each entry carries the
// account id, "created" and "favorite". The path `/incomingRequests` answers
// `404`; it is not a route. That was proved live on 2026-12-12.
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
// The friends service is not the party service, so this class sends its own
// request. It copies EosPartyApi's headers exactly: one Bearer token, one Accept,
// one correlation id and the one user agent every Epic call in the app uses. A
// write carries no body, so it also carries no Content-Type.
class Friends(
    private val transport: PartyTransport,
    private val accessToken: () -> String?,
    private val accountId: String,
    private val friendsBaseUrl: String = DEFAULT_FRIENDS_BASE_URL,
    /** Where a friend's name is read, when the friends answer carries no name. */
    private val accountBaseUrl: String = DEFAULT_ACCOUNT_BASE_URL,
    private val newCorrelationId: () -> String = { UUID.randomUUID().toString() },
    private val userAgent: String = EpicUserAgent.VALUE,
    /** One line per failed read, with the status and Epic's own code. */
    private val log: (String) -> Unit = {}
) {

    /** True when the last list read did not answer, so empty is not an answer. */
    var lastReadFailed = false
        private set

    /** Epic's HTTP status of the last failed list read, or null when none arrived. */
    var lastReadStatus: Int? = null
        private set

    /**
     * Every friend of this account, from the summary the game's client reads.
     *
     * The list route is the fallback. The summary also has to answer on the
     * Epic `eg1` token: the same URL answered 401 with the EOS party token.
     */
    fun all(): List<Friend> {
        lastReadFailed = false
        lastReadStatus = null
        // Resolve the token once for the whole operation, so a forcing provider
        // (freshEpicToken) is not called a second time for the name lookup.
        val token = accessToken()
        val root = try {
            readSummary(token)
        } catch (e: PartyException) {
            lastReadStatus = e.status
            val statusPart = if (e.status == null) "no answer" else "HTTP ${e.status}"
            log("Friends: reading your friends failed ($statusPart).")
            null
        }
        // Only a summary that carries the `friends` key is an answer. A 200
        // without that key is not "you have no friends": it is a reply this app
        // could not read, so the list route is tried instead.
        if (root != null && Json.listOrNull(root["friends"]) != null) {
            val friends = friendsIn(root["friends"])
            if (friends == null) {
                lastReadFailed = true
                lastReadStatus = null
                log("Friends: $READING failed. An entry was not readable.")
                return emptyList()
            }
            return named(friends, token)
        }
        val list = readFriendList(token)
        // Neither route gave a list. An unreadable answer is a failed read, never
        // an empty one: the tab says the read failed instead of `no friends`.
        if (list == null) lastReadFailed = true
        return named(list.orEmpty(), token)
    }

    /**
     * The same friends, with a name on every row that came back without one.
     *
     * The live friends answers carry the account id and nothing else, so every
     * row was said as a player without a name. The names come from the account
     * service in one call per batch of ids. A name read that fails leaves the row
     * as it was: a made-up name is worse than no name.
     */
    private fun named(list: List<Friend>, token: String?): List<Friend> {
        val missing = list.filter { it.displayName.isBlank() }.map { it.accountId }.distinct()
        if (missing.isEmpty()) return list
        val names = namesFor(missing, token)
        if (names.isEmpty()) return list
        return list.map { friend ->
            val found = names[friend.accountId]
            if (friend.displayName.isBlank() && !found.isNullOrBlank()) friend.copy(displayName = found) else friend
        }
    }

    /**
     * The display name of each account id, from one public account read per batch.
     *
     * A batch that does not answer is skipped and logged once: the friend is still
     * listed, with no name, and the next read tries again.
     */
    private fun namesFor(ids: List<String>, token: String?): Map<String, String> {
        if (token.isNullOrBlank()) return emptyMap()
        val names = mutableMapOf<String, String>()
        for (batch in ids.chunked(NAME_BATCH)) {
            val url = accountBaseUrl.trimEnd('/') + "/account/api/public/account?" +
                batch.joinToString("&") { "accountId=" + PartyJson.encode(it) }
            val response = try {
                transport.send(PartyRequest(method = "GET", url = url, headers = headers(token), body = null))
            } catch (e: Exception) {
                log("Friends: reading the friend names failed (no answer).")
                continue
            }
            if (!response.isSuccess) {
                log("Friends: reading the friend names failed (HTTP ${response.status}).")
                continue
            }
            val rows = try {
                Json.listOrNull(Json.parse(response.body))
            } catch (e: Exception) {
                null
            }
            if (rows == null) {
                log("Friends: reading the friend names failed. The answer was not a list.")
                continue
            }
            for (row in rows) {
                val record = Json.mapOrNull(row) ?: continue
                val id = Json.text(record["id"]) ?: Json.text(record["accountId"]) ?: continue
                val name = Json.text(record["displayName"]) ?: continue
                if (id.isNotBlank() && name.isNotBlank()) names[id] = name
            }
        }
        return names
    }

    /** The list route: a bare list, with presence when Epic sends it. */
    private fun readFriendList(token: String?): List<Friend>? {
        val bearer = tokenOrThrow(READING, token)
        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = friendsListUrl(),
                    headers = headers(bearer),
                    body = null
                )
            )
        } catch (e: Exception) {
            fail(READING, null, null)
            return null
        }
        if (!response.isSuccess) {
            fail(READING, response.status, PartyException.epicErrorCode(response.body))
            return null
        }
        val list = try {
            Json.listOrNull(Json.parse(response.body))
        } catch (e: Exception) {
            null
        }
        if (list == null) {
            // A 200 whose body is not a list is a failed read, not a list with no
            // friends in it. The caller says the read failed and tries again.
            lastReadFailed = true
            // This fallback answered 200, so any 401 from the summary is stale.
            lastReadStatus = null
            log("Friends: $READING failed. The answer was not a list.")
            return null
        }
        val friends = friendsIn(list)
        if (friends == null) {
            lastReadFailed = true
            lastReadStatus = null
            log("Friends: $READING failed. An entry was not readable.")
            return null
        }
        // This fallback answered with a list, so any error from the summary is stale.
        lastReadStatus = null
        return friends
    }

    /** The friends in a list answer, or null when any entry is malformed. */
    private fun friendsIn(items: Any?): List<Friend>? {
        val list = Json.listOrNull(items) ?: return null
        val out = ArrayList<Friend>(list.size)
        for (item in list) {
            val record = Json.mapOrNull(item) ?: return null
            val id = Json.text(record["accountId"]).orEmpty()
            if (id.isBlank()) return null
            when (blocked(record)) {
                null -> return null
                true -> continue
                false -> Unit
            }
            val name = Json.text(record["displayName"])
                ?: Json.text(record["alias"])
                ?: ""
            out.add(Friend(id, name, presence(record)))
        }
        return out
    }

    /** `online`, `away` or `offline`, only when the entry says one of them. */
    private fun presence(record: Map<String, Any?>): String {
        val raw = (Json.text(record["status"]) ?: Json.text(record["presence"])).orEmpty()
        return when (raw.trim().lowercase(Locale.US)) {
            "online" -> "online"
            "away" -> "away"
            "offline" -> "offline"
            else -> ""
        }
    }

    /** One log line: the step, the status and Epic's own code. */
    private fun fail(step: String, status: Int?, code: String?) {
        lastReadFailed = true
        lastReadStatus = status
        val statusPart = if (status == null) "no answer" else "HTTP $status"
        val codePart = if (code.isNullOrBlank()) "" else " [$code]"
        log("Friends: $step failed ($statusPart)$codePart.")
    }

    /**
     * The people who asked to be this account's friend, from the route that lists
     * them. An empty answer is a normal answer: `200 []` means no request waits.
     */
    fun requests(): List<FriendRequest> {
        val token = tokenOrThrow(READING_REQUESTS)

        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = incomingUrl(),
                    headers = headers(token),
                    body = null
                )
            )
        } catch (e: Exception) {
            throw PartyException.fromMessage(
                operation = READING_REQUESTS,
                status = null,
                message = REQUESTS_CONNECTION_FAILED
            )
        }

        if (!response.isSuccess) {
            throw PartyException.fromResponse(
                READING_REQUESTS,
                response,
                readSentence(response.status, "friend requests")
            )
        }

        // The answer is the list itself, not an object with a field inside.
        val list = try {
            Json.listOrNull(Json.parse(response.body))
        } catch (e: Exception) {
            null
        }
        if (list == null) {
            lastReadFailed = true
            log("Friends: $READING_REQUESTS failed. The answer was not a list.")
            throw PartyException.fromMessage(READING_REQUESTS, response.status, REQUESTS_UNREADABLE)
        }

        val mapped = ArrayList<FriendRequest>(list.size)
        for (item in list) {
            val record = Json.mapOrNull(item) ?: unreadableRequests(response.status)
            val id = Json.text(record["accountId"]).orEmpty()
            if (id.isBlank()) unreadableRequests(response.status)
            // The live entry carries no name; an alias is used when one is there.
            val name = Json.text(record["displayName"])
                ?: Json.text(record["alias"])
                ?: ""
            mapped.add(FriendRequest(id, name))
        }
        return namedRequests(mapped, token)
    }

    /** Any malformed request entry fails the whole read, never a partial list. */
    private fun unreadableRequests(status: Int): Nothing {
        lastReadFailed = true
        log("Friends: $READING_REQUESTS failed. An entry was not readable.")
        throw PartyException.fromMessage(READING_REQUESTS, status, REQUESTS_UNREADABLE)
    }

    /** Resolve missing request names through the same account lookup as friends. */
    private fun namedRequests(list: List<FriendRequest>, token: String?): List<FriendRequest> {
        val missing = list.filter { it.displayName.isBlank() }.map { it.accountId }.distinct()
        if (missing.isEmpty()) return list
        val names = namesFor(missing, token)
        if (names.isEmpty()) return list
        return list.map { request ->
            val found = names[request.accountId]
            if (request.displayName.isBlank() && !found.isNullOrBlank()) {
                request.copy(displayName = found)
            } else {
                request
            }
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
    private fun readSummary(token: String?): Map<String, Any?>? {
        val bearer = tokenOrThrow(READING, token)

        val response = try {
            transport.send(
                PartyRequest(
                    method = "GET",
                    url = summaryUrl(),
                    headers = headers(bearer),
                    body = null
                )
            )
        } catch (e: Exception) {
            throw PartyException.fromMessage(
                operation = READING,
                status = null,
                message = FRIENDS_CONNECTION_FAILED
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
                message = connectionFailed(operation)
            )
        }

        if (response.isSuccess) return response
        // A decline of a request that is already gone reaches the same end state.
        if (response.status == 404 && method == "DELETE") return response
        throw PartyException.fromResponse(operation, response, sentence(response.status))
    }

    private fun tokenOrThrow(operation: String, token: String? = accessToken()): String {
        if (token.isNullOrBlank()) {
            throw PartyException.fromMessage(
                operation = operation,
                status = null,
                message = notSignedIn(operation)
            )
        }
        return token
    }

    /** One grammatical sentence for a missing sign-in, named for the action it stopped. */
    private fun notSignedIn(operation: String): String = when (operation) {
        READING_REQUESTS -> "You are not signed in, so I cannot read your friend requests."
        ACCEPTING -> "You are not signed in, so I cannot accept the friend request."
        DECLINING -> "You are not signed in, so I cannot decline the friend request."
        else -> "You are not signed in, so I cannot read your friends."
    }

    /** One grammatical sentence for a connection that failed during a friend action. */
    private fun connectionFailed(operation: String): String = when (operation) {
        READING_REQUESTS -> REQUESTS_CONNECTION_FAILED
        ACCEPTING -> "The connection failed while accepting the friend request. Check your connection."
        DECLINING -> "The connection failed while declining the friend request. Check your connection."
        else -> FRIENDS_CONNECTION_FAILED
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

    private fun friendsListUrl(): String =
        friendsBaseUrl.trimEnd('/') + "/friends/api/v1/" +
            PartyJson.encode(accountId) + "/friends"

    private fun incomingUrl(): String =
        friendsBaseUrl.trimEnd('/') + "/friends/api/v1/" +
            PartyJson.encode(accountId) + "/incoming"

    private fun friendUrl(friendAccountId: String): String =
        friendsBaseUrl.trimEnd('/') + "/friends/api/v1/" +
            PartyJson.encode(accountId) + "/friends/" +
            PartyJson.encode(friendAccountId)

    /**
     * A failed read says plainly that the list did not load and that it will try
     * again. No sign-in line: the friends list uses the Epic token, which works.
     */
    private fun readSentence(status: Int, what: String = "friend list"): String =
        if (what == "friend requests") requestsReadSentence(status) else READ_FAILED

    /** A friend-request read that failed names requests and never promises a retry. */
    private fun requestsReadSentence(status: Int): String = when (status) {
        401 -> "Epic refused your friend requests. Sign in again."
        403 -> "Epic refused your friend requests. A new sign-in will not help."
        429 -> "Epic is busy. Try again in a moment."
        in 500..599 -> "Epic had a problem reading your friend requests. Try again in a moment."
        else -> "Epic refused your friend requests. It sent code $status."
    }

    /**
     * The friends service is not the party service, so its refusals say friends.
     * One short sentence each, because every one of them is spoken.
     */
    private fun sentence(status: Int): String = when (status) {
        400 -> "Epic did not accept the friend request. Check the name and try again."
        401 -> "Epic refused the friend request. Sign in again."
        403 -> "Epic refused the friend request. A new sign-in will not help."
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

    /** True when the entry is blocked, false when not, null when groups are malformed. */
    private fun blocked(record: Map<String, Any?>): Boolean? {
        if (!record.containsKey("groups")) return false
        val groups = Json.listOrNull(record["groups"]) ?: return null
        var found = false
        for (group in groups) {
            val name = Json.text(group) ?: return null
            if (name.equals("BLOCKED", ignoreCase = true)) found = true
        }
        return found
    }

    companion object {
        const val DEFAULT_FRIENDS_BASE_URL = "https://friends-public-service-prod06.ol.epicgames.com"

        /** The account service, where a friend's display name is read. */
        const val DEFAULT_ACCOUNT_BASE_URL = "https://account-public-service-prod03.ol.epicgames.com"

        /** Account ids per name read. Small enough for one short request. */
        private const val NAME_BATCH = 20

        /** Enough to read out, few enough to tap without scrolling for long. */
        const val MAX_RESULTS = 10

        /** Said when the friends list did not answer. The app tries again once. */
        const val READ_FAILED = "The friends list did not load. It will try again."

        /** Said when a friend-request answer is not the list it should be. */
        const val REQUESTS_UNREADABLE =
            "Epic sent an answer I could not read for your friend requests."

        private const val FRIENDS_CONNECTION_FAILED =
            "The connection failed while reading your friends. Check your connection."
        private const val REQUESTS_CONNECTION_FAILED =
            "The connection failed while reading your friend requests. Check your connection."
        private const val READING = "reading your friends"
        private const val READING_REQUESTS = "reading your friend requests"
        private const val ACCEPTING = "accepting the friend request"
        private const val DECLINING = "declining the friend request"
    }
}
