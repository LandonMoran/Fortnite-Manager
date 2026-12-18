package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyException

/**
 * Fill for the party: whether random players may join his squad.
 *
 * Fill is not set by the launch link. The link's option
 * `/Fortnite.com/Matchmaking:MatchFill` is read-only for a client, so a launch
 * cannot turn fill on or off. Fill lives on the party, and the app writes it with
 * the same party `PATCH` that the privacy write uses:
 *
 * ```
 * PATCH https://party-service-prod.ol.epicgames.com/party/api/v1/Fortnite/parties/{partyId}
 * {"revision":N,"meta":{"update":{"Default:PreferredPrivacy_s":"NoFill"},"delete":[]}}
 * ```
 *
 * PROVED LIVE (2026-12-12, his own party, party
 * `e5ebb42431c649b68887369cb5b3c3d4-60067245-default`): a PATCH with `NoFill`
 * answered `204` with an empty body, and the next read showed revision 6 and
 * `Default:PreferredPrivacy_s` = `NoFill`. The same PATCH with `Fill` answered
 * `204`, and revision 7 held `Fill` again.
 *
 * The key on his party is `Default:PreferredPrivacy_s`, with the values `Fill`
 * and `NoFill`. There is no `Default:AthenaSquadFill_b` on his party, and the app
 * never reads or writes one.
 *
 * The write is guarded by the party revision. A read-back is the only claim the
 * app makes: it speaks what the key holds.
 */
enum class Fill(val on: Boolean, val wire: String, val spoken: String) {
    ON(true, "Fill", "fill on"),
    OFF(false, "NoFill", "no fill");

    companion object {
        /** The value the app writes and reads: `Fill` or `NoFill`. */
        fun byWire(value: String?): Fill? =
            values().firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) }

        /** A stored fill value, in any spelling the client uses. */
        fun byText(value: String?): Fill? = when (value?.trim()?.lowercase()) {
            "fill", "true", "on", "yes" -> ON
            "nofill", "no fill", "false", "off", "no" -> OFF
            else -> null
        }
    }
}

/** What the party record says about fill right now. */
data class PartyFillState(
    val partyId: String,
    val revision: Int?,
    val isCaptain: Boolean,
    val fill: Fill?
) {
    /** What TalkBack reads for the fill alone. */
    val spoken: String
        get() = when (fill) {
            Fill.ON -> "Fill is on for your party."
            Fill.OFF -> "Fill is off for your party."
            null -> "The party does not say whether fill is on."
        }
}

/** What one fill write did, and what the read-back showed. */
data class FillReport(
    val ok: Boolean,
    val spoken: String,
    val detail: String
)

/**
 * The one Fill switch, in the words he hears.
 *
 * There is one switch: on lets other players join his squad; off keeps the squad
 * to his party. That meaning is in the switch's own description, so a blind
 * player learns what off does before he turns it off.
 *
 * Fill has no meaning in Solo: there are no teammates to fill. The switch is not
 * drawn there at all, so it never asks a question with one answer.
 */
object FillSwitch {

    /**
     * The switch's own spoken description: the name, then what on does and what
     * off does. One sentence, and it says both sides.
     */
    const val DESCRIPTION =
        "Fill. On lets other players join your squad. " +
            "Off keeps the squad to your party."

    /** True when Fill means something here: any team size but Solo. */
    fun visible(teamKey: String?): Boolean {
        val key = teamKey?.trim().orEmpty()
        return key.isNotEmpty() && !key.equals("solo", ignoreCase = true)
    }

    /** The switch's label with its state: `Fill, on`. */
    fun label(fill: Fill?): String = when (fill) {
        Fill.ON -> "Fill, on"
        Fill.OFF -> "Fill, off"
        null -> "Fill, not known"
    }

    /** The state under the switch. A value that was not read is said as not read. */
    fun state(fill: Fill?): String = when (fill) {
        Fill.ON -> "Fill is on."
        Fill.OFF -> "Fill is off."
        null -> "Fill is not read yet."
    }

    /** The whole row: the state, then the meaning, or why the row is absent. */
    fun line(fill: Fill?, teamKey: String?): String =
        if (!visible(teamKey)) {
            "Fill does not apply to a Solo match."
        } else {
            state(fill) + " " + DESCRIPTION
        }

    /** True when the stored value differs from what the switch shows. */
    fun changed(fill: Fill?, chosen: Boolean): Boolean = when (fill) {
        Fill.ON -> !chosen
        Fill.OFF -> chosen
        null -> false
    }
}

/**
 * Reads fill from the party, writes it once, and reads the party again.
 *
 * Every call blocks. On Android, call from a worker thread.
 */
class PartyFill(
    private val tokenProvider: () -> String?,
    private val accountIdProvider: () -> String?,
    private val transport: EpicTransport = HttpUrlConnectionTransport(),
    /** A fresh Epic token for one retry after a 401. */
    private val renewToken: () -> String? = { Session.freshEpicToken() }
) {

    companion object {
        /** The same host and user agent as the privacy write. */
        const val PARTY_HOST = "https://party-service-prod.ol.epicgames.com"
        const val USER_AGENT = "python-requests/2.34.2"

        /** The party meta key that holds fill. Never spoken. */
        const val KEY = "Default:PreferredPrivacy_s"

        /** The read-only launch option. Named here for the record; never spoken. */
        const val MATCH_FILL_OPTION = "/Fortnite.com/Matchmaking:MatchFill"

        /**
         * The fill write: one PATCH on the party, with the party revision.
         *
         * The body is the proved one, byte for byte:
         * `{"revision":N,"meta":{"update":{"Default:PreferredPrivacy_s":"NoFill"},"delete":[]}}`
         */
        fun patchRequest(
            partyId: String,
            revision: Int,
            token: String,
            fill: Fill
        ): EpicRequest = EpicRequest(
            method = "PATCH",
            url = "$PARTY_HOST/party/api/v1/Fortnite/parties/$partyId",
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
                append("\"meta\":{\"update\":{\"").append(KEY).append("\":\"")
                append(fill.wire).append("\"},\"delete\":[]}")
                append('}')
            }
        )

        /** The fill a party record carries, or null when it carries none. */
        fun fillIn(json: String): Fill? {
            val pattern = Regex("\"" + Regex.escape(KEY) + "\"\\s*:\\s*\"([^\"]*)\"")
            return Fill.byText(pattern.find(json)?.groupValues?.get(1))
        }

        /**
         * The party revision: `current[0].revision` in a user record, or the
         * top-level `revision` in a party record.
         *
         * A member's connection and member records carry their own `revision`
         * earlier in the JSON. The party revision is the one on the party record
         * itself, never the first `revision` text in the reply.
         */
        fun revisionIn(json: String): Int? {
            val root = runCatching { Json.mapOrNull(Json.parse(json)) }.getOrNull() ?: return null
            val record = if (root.containsKey("current")) {
                when (val current = root["current"]) {
                    is List<*> -> Json.mapOrNull(current.firstOrNull())
                    else -> Json.mapOrNull(current)
                }
            } else {
                root
            } ?: return null
            return when (val revision = record["revision"]) {
                is Int -> revision
                is Long -> if (revision in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
                    revision.toInt()
                } else {
                    null
                }
                is Number -> {
                    val value = revision.toDouble()
                    if (value.isFinite() && value == Math.rint(value) &&
                        value >= Int.MIN_VALUE.toDouble() && value <= Int.MAX_VALUE.toDouble()
                    ) {
                        value.toInt()
                    } else {
                        null
                    }
                }
                else -> null
            }
        }

        /** The party id in a user record, or null when there is no party. */
        fun partyIdIn(json: String): String? {
            val start = json.indexOf("\"current\"")
            val from = if (start >= 0) start else 0
            return Regex("\"id\"\\s*:\\s*\"([^\"]{8,})\"")
                .find(json.substring(from))
                ?.groupValues?.get(1)
        }

        /**
         * Your own member record says CAPTAIN, not somebody else's.
         *
         * The members are split first, and the record whose `account_id` is
         * exactly his is the one read.
         */
        fun isCaptain(json: String, accountId: String): Boolean =
            PartyMembers.of(json).firstOrNull { it.accountId == accountId }?.role == "CAPTAIN"

        /** The state a party record holds: its id, revision, role and fill. */
        fun stateOf(partyId: String, json: String, accountId: String): PartyFillState =
            PartyFillState(
                partyId = partyId,
                revision = revisionIn(json),
                isCaptain = isCaptain(json, accountId),
                fill = fillIn(json)
            )
    }

    /**
     * Read the party: its id, revision, your role, and fill.
     *
     * A result failure carries one plain sentence. Nothing was sent.
     */
    fun read(): Result<PartyFillState> {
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
                val user = transport.send(PartyPrivacy.userPartyRequest(accountId, token))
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
                val party = transport.send(PartyPrivacy.partyRequest(partyId, token))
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
     * Write fill once, then read the party again. The report repeats only what
     * the read-back holds.
     */
    fun set(fill: Fill): FillReport {
        val token = tokenProvider()
            ?: return FillReport(
                false,
                "Not signed in to Epic, so nothing was sent. Sign in to Epic first.",
                "no token"
            )
        val accountId = accountIdProvider()
            ?: return FillReport(
                false,
                "Not signed in to Epic, so nothing was sent. Sign in to Epic first.",
                "no account id"
            )

        val before = read().getOrElse { error ->
            val reason = error.message?.takeIf { it.isNotBlank() }
                ?: "The party could not be read. Refresh the party, then try again."
            return FillReport(false, "$reason Nothing was sent.", "read failed: ${error.message}")
        }
        if (!before.isCaptain) {
            return FillReport(
                false,
                "Only the party leader can change fill. Nothing was sent.",
                "party=${before.partyId} role not captain"
            )
        }

        val revision = before.revision ?: return FillReport(
            false,
            "The party revision could not be read, so nothing was sent. Refresh the party, then try again.",
            "party=${before.partyId} revision missing"
        )
        var activeToken = tokenProvider() ?: token
        var renewed = false
        var response = try {
            transport.send(patchRequest(before.partyId, revision, activeToken, fill))
        } catch (e: Exception) {
            val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            return FillReport(false, "Fill did not change. The request failed: $reason", reason)
        }
        if (response.status == 401) {
            val fresh = renewToken()?.takeIf { it.isNotBlank() && it != activeToken }
            if (fresh != null) {
                activeToken = fresh
                renewed = true
                response = try {
                    transport.send(patchRequest(before.partyId, revision, activeToken, fill))
                } catch (e: Exception) {
                    val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    return FillReport(false, "Fill did not change. The request failed: $reason", reason)
                }
            }
        }
        if (response.status !in 200..204) {
            return FillReport(
                false,
                "Fill did not change. " + writeFailure(response.status, response.body),
                "party=${before.partyId} HTTP ${response.status}"
            )
        }

        // A write is not a result: read the party again and compare.
        val after = try {
            var party = transport.send(PartyPrivacy.partyRequest(before.partyId, activeToken))
            if (party.status == 401 && !renewed) {
                val fresh = renewToken()?.takeIf { it.isNotBlank() && it != activeToken }
                if (fresh != null) {
                    activeToken = fresh
                    renewed = true
                    party = transport.send(PartyPrivacy.partyRequest(before.partyId, activeToken))
                }
            }
            if (party.status != 200) {
                return FillReport(
                    false,
                    "Epic accepted the change, but the party could not be read back, " +
                        "so it is not confirmed. Refresh the party to check.",
                    "party=${before.partyId} read-back HTTP ${party.status}"
                )
            }
            stateOf(before.partyId, party.body, accountId)
        } catch (e: Exception) {
            val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            return FillReport(
                false,
                "Epic accepted the change, but the party could not be read back, " +
                    "so it is not confirmed. Refresh the party to check: $reason",
                "party=${before.partyId} read-back failed: $reason"
            )
        }

        val detail = "party=${before.partyId} revision ${before.revision} -> ${after.revision} " +
            "fill=${after.fill?.wire ?: "unknown"}"
        return when (after.fill) {
            fill -> FillReport(true, "The party kept ${fill.spoken}.", detail)
            null -> FillReport(
                false,
                "The party did not keep a fill setting, so fill is not confirmed.",
                detail
            )
            else -> FillReport(
                false,
                "Fill did not change. The party still says ${after.fill.spoken}.",
                detail
            )
        }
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
