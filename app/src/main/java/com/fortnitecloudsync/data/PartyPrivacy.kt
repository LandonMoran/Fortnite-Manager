package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyException

/**
 * Party privacy, for the player who leads the party.
 *
 * Two settings, both written in one party PATCH:
 *
 * * joinability, in the party `config`: `OPEN`, `INVITE_ONLY` or `CLOSED`;
 * * invite permission, in the party meta key `urn:epic:cfg:invite-perm_s`.
 *
 * PROVEN LIVE (2026-12-11, his own account as leader): a config PATCH with
 * `joinability` `OPEN` -> `INVITE_ONLY` was accepted (HTTP 204) and the next read
 * showed `INVITE_ONLY`; the same write put it back to `OPEN`. See `test/README.md`.
 *
 * NOT PROVEN LIVE: `CLOSED`, and the invite permission keys. The code writes them
 * and reads them back, and reports exactly what the party service kept. Do not
 * say a privacy mode works until it has been read back on his account.
 *
 * The client owns its own party meta. It may rewrite keys it manages, so the
 * read-back is the only claim this class makes.
 */
enum class Joinability(val wire: String, val spoken: String) {
    OPEN("OPEN", "anyone can join your party"),
    INVITE_ONLY("INVITE_ONLY", "only people you invite can join your party"),
    CLOSED("CLOSED", "nobody can join your party");

    companion object {
        fun byWire(value: String?): Joinability? = values().firstOrNull { it.wire == value }
    }
}

enum class InvitePermission(val wire: String, val spoken: String) {
    ANYONE("Anyone", "anyone in the party"),
    ANY_MEMBER("AnyMember", "any party member"),
    LEADER("Leader", "only the leader");

    companion object {
        fun byWire(value: String?): InvitePermission? = values().firstOrNull { it.wire == value }
    }
}

/** What the party service says about the party right now. */
data class PartyPrivacyState(
    val partyId: String,
    val revision: Int?,
    val memberCount: Int,
    val isCaptain: Boolean,
    val joinability: Joinability?,
    val invitePermission: InvitePermission?,
    /** Fill, read from the same party record. Null when the record omits it. */
    val fill: Fill? = null
) {
    /** What TalkBack reads for the current state. */
    val spoken: String
        get() {
            val join = joinability?.let { "Who can join: ${it.spoken}. " }
                ?: "Who can join: not known yet. "
            val invite = invitePermission?.let { "Who can invite: ${it.spoken}. " }
                ?: "Who can invite: not known yet. "
            val leader = if (isCaptain) "You are the party leader." else "You are not the party leader."
            return join + invite + leader
        }
}

/** What one privacy write did, and what the read-back showed. */
data class PrivacyReport(
    val ok: Boolean,
    val spoken: String,
    val detail: String
)

class PartyPrivacy(
    private val tokenProvider: () -> String?,
    private val accountIdProvider: () -> String?,
    private val transport: EpicTransport = HttpUrlConnectionTransport(),
    /** A fresh Epic token for one retry after a 401. */
    private val renewToken: () -> String? = { Session.freshEpicToken() }
) {

    companion object {
        const val PARTY_HOST = "https://party-service-prod.ol.epicgames.com"
        const val USER_AGENT = "python-requests/2.34.2"
        const val INVITE_KEY = "urn:epic:cfg:invite-perm_s"

        /**
         * Said when the party did not say who can invite. Nothing is sent, so a
         * press can never overwrite a permission the app never read.
         */
        const val INVITE_NOT_READ =
            "The party did not say who can invite, so nothing was sent. " +
                "Refresh the party, then try again."

        /** Said when the party did not say who can join. Nothing is sent. */
        const val JOIN_NOT_READ =
            "The party did not say who can join, so nothing was sent. " +
                "Refresh the party, then try again."

        fun userPartyRequest(accountId: String, token: String): EpicRequest = EpicRequest(
            method = "GET",
            url = PARTY_HOST + "/party/api/v1/Fortnite/user/" + accountId,
            headers = listOf(
                "Authorization" to "bearer $token",
                "Accept" to "application/json",
                "User-Agent" to USER_AGENT
            ),
            body = null
        )

        fun partyRequest(partyId: String, token: String): EpicRequest = EpicRequest(
            method = "GET",
            url = PARTY_HOST + "/party/api/v1/Fortnite/parties/" + partyId,
            headers = listOf(
                "Authorization" to "bearer $token",
                "Accept" to "application/json",
                "User-Agent" to USER_AGENT
            ),
            body = null
        )

        /** The PATCH body: fixed key order, so the text is the same on every run. */
        fun patchRequest(
            partyId: String,
            revision: Int,
            token: String,
            joinability: Joinability,
            invite: InvitePermission
        ): EpicRequest = EpicRequest(
            method = "PATCH",
            url = PARTY_HOST + "/party/api/v1/Fortnite/parties/" + partyId,
            headers = listOf(
                "Authorization" to "bearer $token",
                "Content-Type" to "application/json",
                "User-Agent" to USER_AGENT,
                "Accept" to "*/*",
                "Accept-Encoding" to "gzip, deflate",
                "Connection" to "keep-alive"
            ),
            body = buildString {
                append('{')
                append("\"revision\":").append(revision).append(',')
                append("\"config\":{\"joinability\":\"").append(joinability.wire).append("\"},")
                append("\"meta\":{\"update\":{\"").append(INVITE_KEY).append("\":\"")
                append(invite.wire).append("\"},\"delete\":[]}")
                append('}')
            }
        )
    }

    /** Read the party: its id, revision, your role, and both privacy settings. */
    fun read(): Result<PartyPrivacyState> {
        val startToken = tokenProvider()
            ?: return Result.failure(
                IllegalStateException("Not signed in to Epic. Sign in to Epic first.")
            )
        val accountId = accountIdProvider()
            ?: return Result.failure(
                IllegalStateException("Not signed in to Epic. Sign in to Epic first.")
            )
        var token = startToken
        var renewed = false
        while (true) {
            try {
                val user = transport.send(userPartyRequest(accountId, token))
                if (user.status == 401) {
                    val fresh = if (!renewed) renewToken()?.takeIf { it.isNotBlank() && it != token } else null
                    if (fresh != null) {
                        token = fresh
                        renewed = true
                        continue
                    }
                }
                if (user.status != 200) {
                    return Result.failure(
                        IllegalStateException(readFailure(user.status))
                    )
                }
                val partyId = partyIdIn(user.body)
                    ?: return Result.failure(IllegalStateException("You are not in a party right now."))
                val party = transport.send(partyRequest(partyId, token))
                if (party.status == 401) {
                    val fresh = if (!renewed) renewToken()?.takeIf { it.isNotBlank() && it != token } else null
                    if (fresh != null) {
                        token = fresh
                        renewed = true
                        continue
                    }
                }
                if (party.status != 200) {
                    return Result.failure(
                        IllegalStateException(readFailure(party.status))
                    )
                }
                return Result.success(stateOf(partyId, party.body, accountId))
            } catch (e: Exception) {
                val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                return Result.failure(
                    IllegalStateException(
                        "The party could not be read: $reason. Check your connection, then try again."
                    )
                )
            }
        }
    }

    /**
     * Write both settings once, then read them back. The report says only what the
     * read-back showed.
     */
    fun set(joinability: Joinability, invite: InvitePermission): PrivacyReport {
        val token = tokenProvider()
            ?: return PrivacyReport(
                false,
                "Not signed in to Epic, so nothing was sent. Sign in to Epic first.",
                "no token"
            )
        val accountId = accountIdProvider()
            ?: return PrivacyReport(
                false,
                "Not signed in to Epic, so nothing was sent. Sign in to Epic first.",
                "no account id"
            )

        val before = read().getOrElse { error ->
            // Say what the read found, then that nothing was sent. A party read
            // that fails on the connection is named as such by read().
            val reason = error.message?.takeIf { it.isNotBlank() }
                ?: "The party could not be read. Refresh the party, then try again."
            return PrivacyReport(
                false,
                "$reason Nothing was sent.",
                "read failed: ${error.message}"
            )
        }
        if (!before.isCaptain) {
            return PrivacyReport(
                false,
                "Only the party leader can change the party privacy. Nothing was sent.",
                "party=${before.partyId} role not captain"
            )
        }

        val revision = before.revision ?: return PrivacyReport(
            false,
            "The party revision could not be read, so nothing was sent. Refresh the party, then try again.",
            "party=${before.partyId} revision missing"
        )
        var activeToken = tokenProvider() ?: token
        var renewed = false
        var response = try {
            transport.send(patchRequest(before.partyId, revision, activeToken, joinability, invite))
        } catch (e: Exception) {
            val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            return PrivacyReport(false, "The party privacy did not change. The request failed: $reason", reason)
        }
        if (response.status == 401) {
            val fresh = renewToken()?.takeIf { it.isNotBlank() && it != activeToken }
            if (fresh != null) {
                activeToken = fresh
                renewed = true
                response = try {
                    transport.send(patchRequest(before.partyId, revision, activeToken, joinability, invite))
                } catch (e: Exception) {
                    val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    return PrivacyReport(false, "The party privacy did not change. The request failed: $reason", reason)
                }
            }
        }
        if (response.status !in 200..204) {
            return PrivacyReport(
                false,
                "The party privacy did not change. " + writeFailure(response.status, response.body),
                "party=${before.partyId} HTTP ${response.status}"
            )
        }

        // A write is not a result: read the party again and compare.
        val after = try {
            var party = transport.send(partyRequest(before.partyId, activeToken))
            if (party.status == 401 && !renewed) {
                val fresh = renewToken()?.takeIf { it.isNotBlank() && it != activeToken }
                if (fresh != null) {
                    activeToken = fresh
                    renewed = true
                    party = transport.send(partyRequest(before.partyId, activeToken))
                }
            }
            if (party.status != 200) {
                return PrivacyReport(
                    false,
                    "Epic accepted the change, but the party could not be read back, " +
                        "so it is not confirmed. Refresh the party to check.",
                    "party=${before.partyId} read-back HTTP ${party.status}"
                )
            }
            stateOf(before.partyId, party.body, accountId)
        } catch (e: Exception) {
            val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            return PrivacyReport(
                false,
                "Epic accepted the change, but the party could not be read back, " +
                    "so it is not confirmed. Refresh the party to check: $reason",
                "party=${before.partyId} read-back failed: $reason"
            )
        }

        val joinOk = after.joinability == joinability
        val inviteOk = after.invitePermission == invite
        val detail = "party=${before.partyId} revision ${before.revision} -> ${after.revision} " +
            "joinability=${after.joinability?.wire ?: "unknown"} " +
            "invite=${after.invitePermission?.wire ?: "unknown"}"
        return when {
            joinOk && inviteOk -> PrivacyReport(
                true,
                "The party service kept both settings. ${after.spoken}",
                detail
            )
            joinOk -> PrivacyReport(
                false,
                "Joinability changed, but the invite permission did not stick. ${after.spoken}",
                detail
            )
            inviteOk -> PrivacyReport(
                false,
                "Who can invite changed, but who can join did not stick. ${after.spoken}",
                detail
            )
            else -> PrivacyReport(
                false,
                "The party service did not keep the change. ${after.spoken}",
                detail
            )
        }
    }

    private fun stateOf(partyId: String, json: String, accountId: String): PartyPrivacyState {
        val members = Regex("\"account_id\"").findAll(json).count()
        return PartyPrivacyState(
            partyId = partyId,
            revision = PartyFill.revisionIn(json),
            memberCount = members,
            isCaptain = isCaptain(json, accountId),
            joinability = Joinability.byWire(field(json, "joinability")),
            invitePermission = InvitePermission.byWire(field(json, INVITE_KEY)),
            fill = PartyFill.fillIn(json)
        )
    }

    /**
     * Your own member record says CAPTAIN, not somebody else's.
     *
     * The members are split first, and the record whose `account_id` is exactly
     * his is the one read. Searching the text for his id and taking the next
     * `role` read a role from wherever the id first appeared, which could be a
     * friend's record or a chat field.
     */
    private fun isCaptain(json: String, accountId: String): Boolean {
        val members = PartyMembers.of(json)
        return members.firstOrNull { it.accountId == accountId }?.role == "CAPTAIN"
    }

    private fun partyIdIn(json: String): String? {
        val start = json.indexOf("\"current\"")
        val from = if (start >= 0) start else 0
        return Regex("\"id\"\\s*:\\s*\"([^\"]{8,})\"")
            .find(json.substring(from))
            ?.groupValues?.get(1)
    }

    private fun readFailure(status: Int): String = when (status) {
        401 -> PartyException.PARTY_LINK_REFUSED
        403 -> PartyException.PARTY_REFUSED
        else -> "The party service answered $status. Refresh the party, then try again."
    }

    private fun writeFailure(status: Int, body: String): String = when (status) {
        401 -> PartyException.PARTY_LINK_REFUSED
        403 -> PartyException.PARTY_REFUSED
        else -> epicReason(status, body)
    }

    private fun epicReason(status: Int, body: String): String {
        val message = field(body, "errorMessage") ?: field(body, "message")
        val code = field(body, "errorCode")
        return when {
            message != null && code != null -> "Epic said: $message ($code)."
            message != null -> "Epic said: $message."
            else -> "Epic answered $status."
        }
    }
}
