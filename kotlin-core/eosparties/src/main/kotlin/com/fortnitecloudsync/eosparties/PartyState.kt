package com.fortnitecloudsync.eosparties

// The party record that GET /users/{accountId} returns, as FA11y reads it
// (lib/utilities/epic_eos.py, parse_party_state). A 404 on that call means the
// player is in no party.
data class PartyConnection(
    val id: String,
    val deploymentId: String,
    val meta: Map<String, Any?> = emptyMap()
)

data class PartyMember(
    val accountId: String,
    val displayName: String,
    val connections: List<PartyConnection>,
    val role: String = "",
    val meta: Map<String, Any?> = emptyMap(),
    /** Ready, from the member's own meta. Null when the record does not say. */
    val ready: Boolean? = null
)

data class PartyInfo(
    val id: String,
    val leaderId: String,
    val memberIds: List<String>,
    val chatConversationId: String,
    val members: List<PartyMember>,
    // The party's own meta: the playlist, the fill setting and the rest.
    val meta: Map<String, Any?> = emptyMap()
)

data class PartyInvite(
    val partyId: String,
    val inviterId: String,
    val inviterName: String = ""
)

data class PartyJoinRequest(
    val requesterId: String,
    val requesterName: String = ""
)

data class PartyState(
    val party: PartyInfo?,
    val invites: List<PartyInvite>,
    val joinRequests: List<PartyJoinRequest>
) {
    companion object {
        val NONE = PartyState(null, emptyList(), emptyList())
    }
}

// One reader for every party record. The service answers
// {"current":{...},"invites":[...],"join_requests":[...]}, and the party-by-id
// call wraps the same record under "current" (sometimes as a one-item list).
object PartyStateParser {

    fun parseState(text: String): PartyState {
        // A body that is not JSON at all, such as a login page from a captive
        // portal, used to escape as a parse error and reach no screen at all.
        val root = try {
            Json.mapOrNull(Json.parse(text))
        } catch (e: Exception) {
            null
        } ?: throw PartyException.fromMessage(
            operation = "reading your party",
            status = null,
            message = PartyException.PARTY_READ_FAILED
        )
        return PartyState(
            party = parsePartyRecord(root["current"]),
            invites = parseEntries(root, "invites") { parseInvite(it) },
            joinRequests = parseEntries(root, "join_requests") { parseJoinRequest(it) }
        )
    }

    /** A present list must be a real list and every entry must parse. */
    private fun <T> parseEntries(
        root: Map<String, Any?>,
        key: String,
        parse: (Any?) -> T
    ): List<T> {
        if (!root.containsKey(key)) return emptyList()
        val raw = root[key]
        val list = Json.listOrNull(raw) ?: unreadable()
        return list.map { parse(it) }
    }

    private fun unreadable(): Nothing = throw PartyException.fromMessage(
        operation = "reading your party",
        status = null,
        message = PartyException.PARTY_READ_FAILED
    )

    /** A present meta must be an object. Missing meta is an empty map. */
    private fun metaOf(record: Map<String, Any?>): Map<String, Any?> =
        if (record.containsKey("meta")) {
            Json.mapOrNull(record["meta"]) ?: unreadable()
        } else {
            emptyMap()
        }

    // "current" is an object, a one-item list, or missing.
    fun parsePartyRecord(value: Any?): PartyInfo? {
        if (value == null) return null
        val recordValue = when (value) {
            is List<*> -> {
                if (value.isEmpty()) return null
                value.firstOrNull() ?: unreadable()
            }
            else -> value
        }
        val record = Json.mapOrNull(recordValue) ?: unreadable()
        // A record with no id is not a party: an empty object is not a party
        // with a blank id. A present id of another type is malformed.
        val id = if (!record.containsKey("id")) {
            ""
        } else {
            Json.text(record["id"]) ?: unreadable()
        }
        if (id.isBlank()) return null
        val memberList = if (record.containsKey("members")) {
            Json.listOrNull(record["members"]) ?: unreadable()
        } else {
            emptyList()
        }
        val members = memberList.map { parseMember(it) }
        val leader = Json.text(record["party_lead"])
            ?: members.firstOrNull { it.role == "CAPTAIN" }?.accountId
            ?: ""
        return PartyInfo(
            id = id,
            leaderId = leader,
            // The same account twice is one player: a repeated record made the
            // party size too big and said one player twice.
            memberIds = members.map { it.accountId }.filter { it.isNotEmpty() }.distinct(),
            chatConversationId = if (!record.containsKey("chat_conversation_id")) {
                ""
            } else {
                Json.text(record["chat_conversation_id"]) ?: unreadable()
            },
            members = members,
            meta = metaOf(record)
        )
    }

    private fun parseMember(value: Any?): PartyMember {
        val member = Json.mapOrNull(value) ?: unreadable()
        val accountId = Json.text(member["account_id"]).orEmpty()
        if (accountId.isEmpty()) unreadable()
        val meta = metaOf(member)
        val name = Json.text(member["account_dn"])
            ?: Json.text(member["display_name"])
            ?: Json.text(meta["urn:epic:member:dn_s"])
            ?: ""
        val connectionList = if (member.containsKey("connections")) {
            Json.listOrNull(member["connections"]) ?: unreadable()
        } else {
            emptyList()
        }
        return PartyMember(
            accountId = accountId,
            displayName = name,
            connections = connectionList.map { parseConnection(it) },
            role = Json.text(member["role"]).orEmpty(),
            meta = meta,
            ready = readyOf(meta)
        )
    }

    /**
     * Ready, from the member's own meta. The game writes it in three places, in
     * this order: `Default:MatchmakingInfo_j` (`readyStatus`),
     * `Default:LobbyState_j` (`gameReadiness`, then `inGameReadyCheckStatus`),
     * and `Default:FortMatchmakingMemberData_j`
     * (`request.members[0].readiness`). A member whose meta says none of them
     * answers null, so the app never guesses a ready state.
     */
    fun readyOf(meta: Map<String, Any?>): Boolean? {
        nested(meta, "Default:MatchmakingInfo_j", "MatchmakingInfo", "readyStatus")?.let { return it }
        nested(meta, "Default:LobbyState_j", "LobbyState", "gameReadiness")?.let { return it }
        nested(meta, "Default:LobbyState_j", "LobbyState", "inGameReadyCheckStatus")?.let { return it }
        val data = objectIn(meta["Default:FortMatchmakingMemberData_j"])
            ?.get("FortMatchmakingMemberData")
        val request = objectIn(data)?.get("request")
        val first = Json.listOrNull(objectIn(request)?.get("members"))?.firstOrNull()
        return readyWord(objectIn(first)?.get("readiness"))
    }

    private fun nested(meta: Map<String, Any?>, key: String, inner: String, field: String): Boolean? {
        val outer = objectIn(meta[key]) ?: return null
        return readyWord(objectIn(outer[inner])?.get(field))
    }

    /** A meta value is a JSON object, or a string that holds one. */
    private fun objectIn(value: Any?): Map<String, Any?>? = when (value) {
        is Map<*, *> -> Json.mapOrNull(value)
        is String -> runCatching { Json.mapOrNull(Json.parse(value)) }.getOrNull()
        else -> null
    }

    /** The game's three ways of writing one ready flag, as one answer. */
    private fun readyWord(value: Any?): Boolean? = when (value) {
        is Boolean -> value
        is Long -> when (value) {
            1L -> true
            0L -> false
            else -> null
        }
        is Double -> when (value) {
            1.0 -> true
            0.0 -> false
            else -> null
        }
        is String -> when (value.trim().lowercase()) {
            "ready", "true", "1" -> true
            "notready", "not ready", "unready", "false", "0" -> false
            else -> null
        }
        else -> null
    }

    private fun parseConnection(value: Any?): PartyConnection {
        val connection = Json.mapOrNull(value) ?: unreadable()
        val id = Json.text(connection["id"]).orEmpty()
        if (id.isEmpty()) unreadable()
        return PartyConnection(
            id = id,
            deploymentId = if (!connection.containsKey("deployment_id")) {
                EosPartyApi.FORTNITE_DEPLOYMENT_ID
            } else {
                Json.text(connection["deployment_id"]) ?: unreadable()
            },
            meta = metaOf(connection)
        )
    }

    private fun parseInvite(value: Any?): PartyInvite {
        val invite = Json.mapOrNull(value) ?: unreadable()
        val meta = metaOf(invite)
        val inviter = Json.text(invite["sent_by"])
            ?: Json.text(invite["inviter_id"])
            ?: Json.text(invite["inviter"])
            ?: ""
        val partyId = Json.text(invite["party_id"]) ?: Json.text(invite["partyId"]) ?: ""
        if (inviter.isEmpty() || partyId.isEmpty()) unreadable()
        return PartyInvite(partyId, inviter, inviteName(invite, meta))
    }

    private fun inviteName(invite: Map<String, Any?>, meta: Map<String, Any?>): String {
        for (key in listOf("inviter_dn", "sent_by_dn", "urn:epic:inviter:dn_s", "urn:epic:member:dn_s")) {
            (Json.text(invite[key]) ?: Json.text(meta[key]))?.let { return it }
        }
        return ""
    }

    private fun parseJoinRequest(value: Any?): PartyJoinRequest {
        val request = Json.mapOrNull(value) ?: unreadable()
        val requester = Json.text(request["requester_id"]).orEmpty()
        if (requester.isEmpty()) unreadable()
        return PartyJoinRequest(requester, Json.text(request["requester_dn"]).orEmpty())
    }

    // The running game's connection for this account: the connection whose meta
    // says the game is Fortnite ("fn"), or whose id carries "#sub-eas-". A join
    // that names this connection is what makes the open game follow, which
    // FA11y takes about a second and a half to do.
    fun gameConnection(members: List<PartyMember>, accountId: String): PartyConnection? {
        for (member in members) {
            if (member.accountId != accountId) continue
            for (connection in member.connections) {
                if (connection.meta["game"] == "fn" || connection.id.contains("#sub-eas-")) return connection
            }
        }
        return null
    }
}
