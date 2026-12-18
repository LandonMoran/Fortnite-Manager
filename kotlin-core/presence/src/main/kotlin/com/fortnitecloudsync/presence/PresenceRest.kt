package com.fortnitecloudsync.presence

import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyTransport

/**
 * The presence read that answers 200, and nothing invented.
 *
 * ```
 * GET https://presence-public-service-prod.ol.epicgames.com
 *     /presence/api/v1/_/{accountId}/presence?circle=self&circle=friends
 * Authorization: Bearer <presence token from PresenceAuth>
 * ```
 *
 * The answer is an array of circles. The `self` circle holds his own presence: its
 * first `presences[]` entry, then the `perNs[]` entry whose `ns` is Fortnite's
 * deployment. Only that entry is read. The `friends` circle holds other players
 * and is never read for a number.
 *
 * It is a read: the module never sends PATCH or DELETE to this service, and it
 * never sends a party, storefront or profile call with this token.
 */
class PresenceRest(
    private val transport: PartyTransport,
    private val baseUrl: String = EpicPresence.PRESENCE_BASE_URL,
    private val namespace: String = EpicPresence.PRESENCE_NAMESPACE,
    private val deploymentId: String = EpicPresence.FORTNITE_DEPLOYMENT_ID
) {

    /** One REST answer: the status, the body, and the self record when there is one. */
    data class Answer(
        val status: Int,
        val body: String,
        val record: PresenceRecord?
    ) {
        /** True when the service answered with presence, not with a refusal. */
        val isUsable: Boolean get() = status in 200..299
    }

    fun url(accountId: String): String =
        baseUrl.trimEnd('/') + "/presence/api/v1/" + namespace + "/" + accountId +
            "/presence?" + EpicPresence.PRESENCE_CIRCLES

    /** The request, byte for byte. A test compares it with the proven shape. */
    fun request(accessToken: String, accountId: String): PartyRequest = PartyRequest(
        method = "GET",
        url = url(accountId),
        headers = mapOf("Authorization" to "Bearer $accessToken"),
        body = null
    )

    fun read(accessToken: String, accountId: String): Answer {
        if (accessToken.isBlank()) throw PresenceException.noSignIn("read presence")
        val response = try {
            transport.send(request(accessToken, accountId))
        } catch (e: Exception) {
            throw PresenceException.connection("reading presence")
        }
        return Answer(
            status = response.status,
            body = response.body,
            record = selfRecord(response.body, accountId)
        )
    }

    /**
     * His own record out of an answer, and never anyone else's.
     *
     * The `self` circle is the answer, and inside it the record must name his
     * account id exactly. The first entry used to be taken when no id matched,
     * which could hand a friend's record (and a friend's players-left count) to
     * the app as his. A record with no id is taken only when the `self` circle
     * holds exactly one record and no other entry names an account, so position
     * alone cannot pick a friend. Anything else answers null: the count is then
     * said as not known, never as a friend's.
     */
    fun selfRecord(body: String, accountId: String): PresenceRecord? {
        val root = try {
            Json.parse(body)
        } catch (e: Exception) {
            return null
        }
        val circles = when (root) {
            is List<*> -> root
            is Map<*, *> -> listOf(root)
            else -> return null
        }
        val entries = circles.map { Json.mapOrNull(it) ?: return null }
        val self = entries.firstOrNull { Json.text(it["circle"]) == "self" }
            ?: return null
        val presenceEntries = if (self.containsKey("presences")) {
            val list = Json.listOrNull(self["presences"]) ?: return null
            list.map { Json.mapOrNull(it) ?: return null }
        } else {
            emptyList()
        }
        val presences = presenceEntries.map { PresenceUpdate.parsePresence(it, deploymentId) }
        val named = presences.filter { it.accountId.isNotBlank() }
        // His own record, matched by account id exactly. No other id will do.
        named.firstOrNull { it.accountId == accountId }?.let { return it }
        // A record with no id can only be his when it is the only record there.
        val unnamed = presences.filter { it.accountId.isBlank() }
        if (named.isEmpty() && unnamed.size == 1) return unnamed.first().copy(accountId = accountId)
        return null
    }
}
