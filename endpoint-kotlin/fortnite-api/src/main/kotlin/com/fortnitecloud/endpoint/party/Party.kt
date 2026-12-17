package com.fortnitecloud.endpoint.party

import com.fortnitecloud.endpoint.http.MalformedResponseException
import com.fortnitecloud.endpoint.http.longOrNull
import com.fortnitecloud.endpoint.http.stringOrNull
import com.google.gson.JsonObject

/**
 * A Fortnite party.
 *
 * `meta` and `config` are kept as raw JSON objects because Epic adds keys without
 * notice. Meta values are JSON documents encoded as strings. Use [PartyMeta] to
 * read or write them.
 */
class Party internal constructor(
    val id: String,
    val revision: Long,
    val config: JsonObject,
    val meta: JsonObject,
    val members: List<PartyMember>,
    val raw: JsonObject,
) {

    /** The member with [accountId], or null. */
    fun member(accountId: String): PartyMember? =
        members.firstOrNull { it.accountId.equals(accountId, ignoreCase = true) }

    /** The current captain, if the party has one. */
    val captain: PartyMember?
        get() = members.firstOrNull { it.role.equals("CAPTAIN", ignoreCase = true) }

    override fun toString(): String = "Party(id=$id, revision=$revision, members=${members.size})"

    internal companion object {
        fun fromJson(json: JsonObject): Party {
            val idElement = json.get("id")
            if (idElement == null || !idElement.isJsonPrimitive || !idElement.asJsonPrimitive.isString) {
                throw MalformedResponseException("The party response has no id.")
            }
            val id = idElement.asString
            if (id.isBlank()) {
                throw MalformedResponseException("The party response has a blank id.")
            }
            val membersElement = json.get("members")
            if (membersElement != null && !membersElement.isJsonArray) {
                throw MalformedResponseException("The party response has a malformed members list.")
            }
            val members = membersElement?.asJsonArray?.map { element ->
                if (!element.isJsonObject) {
                    throw MalformedResponseException("The party response has a malformed member.")
                }
                memberFromJson(element.asJsonObject)
                    ?: throw MalformedResponseException("The party response has a member with no account id.")
            }.orEmpty()
            val configElement = json.get("config")
            if (configElement != null && !configElement.isJsonObject) {
                throw MalformedResponseException("The party response has a malformed config.")
            }
            val metaElement = json.get("meta")
            if (metaElement != null && !metaElement.isJsonObject) {
                throw MalformedResponseException("The party response has a malformed meta object.")
            }
            return Party(
                id = id,
                revision = revisionOf(json, "party response"),
                config = configElement?.asJsonObject ?: JsonObject(),
                meta = metaElement?.asJsonObject ?: JsonObject(),
                members = members,
                raw = json,
            )
        }

        private fun revisionOf(json: JsonObject, what: String): Long {
            val element = json.get("revision") ?: return 0L
            if (!element.isJsonPrimitive || !element.asJsonPrimitive.isNumber) {
                throw MalformedResponseException("The $what has a malformed revision.")
            }
            return json.longOrNull("revision")
                ?: throw MalformedResponseException("The $what has a malformed revision.")
        }

        private fun memberFromJson(json: JsonObject): PartyMember? {
            val accountId = json.stringOrNull("account_id")
                ?: json.stringOrNull("accountId")
                ?: return null
            val connectionsElement = json.get("connections")
            if (connectionsElement != null && !connectionsElement.isJsonArray) {
                throw MalformedResponseException("The party response has a malformed connections list.")
            }
            val connections = connectionsElement?.asJsonArray?.map { element ->
                if (!element.isJsonObject) {
                    throw MalformedResponseException("The party response has a malformed connection.")
                }
                element.asJsonObject
            }.orEmpty()
            val metaElement = json.get("meta")
            if (metaElement != null && !metaElement.isJsonObject) {
                throw MalformedResponseException("The party response has a malformed member meta.")
            }
            return PartyMember(
                accountId = accountId,
                revision = revisionOf(json, "party response member"),
                meta = metaElement?.asJsonObject ?: JsonObject(),
                connections = connections,
                role = json.stringOrNull("role"),
                joinedAt = json.stringOrNull("joined_at"),
                updatedAt = json.stringOrNull("updated_at"),
            )
        }
    }
}

/** One member of a party. [revision] is the member's own revision. */
class PartyMember internal constructor(
    val accountId: String,
    val revision: Long,
    val meta: JsonObject,
    val connections: List<JsonObject>,
    val role: String?,
    val joinedAt: String?,
    val updatedAt: String?,
) {

    /**
     * True when the member has at least one live connection.
     *
     * Epic lists a connection only while the client holds it. A real connection
     * carries `id`, `connected_at`, `updated_at` and `revision`, and has no
     * `connected` boolean. An entry with an explicit `connected: false` is still
     * honoured for old replies.
     */
    val isConnected: Boolean
        get() = connections.any { connection ->
            val id = connection.stringOrNull("id")
            val explicitlyOff = connection.get("connected")?.let { value ->
                value.isJsonPrimitive && value.asJsonPrimitive.isBoolean && !value.asBoolean
            } == true
            !id.isNullOrBlank() && !explicitlyOff
        }

    override fun toString(): String =
        "PartyMember(accountId=$accountId, revision=$revision, role=${role ?: "unknown"})"
}

/**
 * Reads the party list response of `GET /party/api/v1/Fortnite/user/{accountId}`.
 *
 * The live service sends `{"current": [ ... ], "pending": [], ...}`. A single party
 * object is also accepted, because the party endpoints use that shape.
 */
internal fun parseCurrentParty(json: JsonObject): Party? {
    val current = json.get("current")
    if (current != null) {
        if (current.isJsonNull) return null
        if (current.isJsonArray) {
            val array = current.asJsonArray
            if (array.size() == 0) return null
            val first = array[0]
            if (!first.isJsonObject) {
                throw MalformedResponseException("The party response has a malformed current party.")
            }
            return Party.fromJson(first.asJsonObject)
        }
        if (current.isJsonObject) return Party.fromJson(current.asJsonObject)
        throw MalformedResponseException("The party response has a malformed current field.")
    }
    if (json.has("id")) return Party.fromJson(json)
    throw MalformedResponseException("The party response has neither current nor id.")
}
