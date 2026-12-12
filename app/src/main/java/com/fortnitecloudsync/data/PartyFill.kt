package com.fortnitecloudsync.data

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
    val revision: Int,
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
 * Reads fill from the party, writes it once, and reads the party again.
 *
 * Every call blocks. On Android, call from a worker thread.
 */
class PartyFill(
    private val tokenProvider: () -> String?,
    private val accountIdProvider: () -> String?,
    private val transport: EpicTransport = HttpUrlConnectionTransport()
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

        /** The party id in a user record, or null when there is no party. */
        fun partyIdIn(json: String): String? {
            val start = json.indexOf("\"current\"")
            val from = if (start >= 0) start else 0
            return Regex("\"id\"\\s*:\\s*\"([^\"]{8,})\"")
                .find(json.substring(from))
                ?.groupValues?.get(1)
        }

        /** Your own member record says CAPTAIN, not somebody else's. */
        fun isCaptain(json: String, accountId: String): Boolean {
            val at = json.indexOf(accountId)
            if (at < 0) return false
            val next = json.indexOf("\"account_id\"", at + accountId.length)
            val segment = json.substring(at, if (next > at) next else json.length)
            return Regex("\"role\"\\s*:\\s*\"CAPTAIN\"").containsMatchIn(segment)
        }

        /** The state a party record holds: its id, revision, role and fill. */
        fun stateOf(partyId: String, json: String, accountId: String): PartyFillState =
            PartyFillState(
                partyId = partyId,
                revision = Regex("\"revision\"\\s*:\\s*(\\d+)")
                    .find(json)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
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
        val token = tokenProvider()
            ?: return Result.failure(
                IllegalStateException("Not signed in to Epic. Sign in to Epic first.")
            )
        val accountId = accountIdProvider()
            ?: return Result.failure(
                IllegalStateException("Not signed in to Epic. Sign in to Epic first.")
            )
        return try {
            val user = transport.send(PartyPrivacy.userPartyRequest(accountId, token))
            if (user.status != 200) {
                return Result.failure(
                    IllegalStateException(
                        "The party service answered ${user.status}. Refresh the party, then try again."
                    )
                )
            }
            val partyId = partyIdIn(user.body)
                ?: return Result.failure(IllegalStateException("You are not in a party right now."))
            val party = transport.send(PartyPrivacy.partyRequest(partyId, token))
            if (party.status != 200) {
                return Result.failure(
                    IllegalStateException(
                        "The party service answered ${party.status}. Refresh the party, then try again."
                    )
                )
            }
            Result.success(stateOf(partyId, party.body, accountId))
        } catch (e: Exception) {
            val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            Result.failure(
                IllegalStateException(
                    "The party could not be read: $reason. Check your connection, then try again."
                )
            )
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

        val response = try {
            transport.send(patchRequest(before.partyId, before.revision, token, fill))
        } catch (e: Exception) {
            val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            return FillReport(false, "Fill did not change. The request failed: $reason", reason)
        }
        if (response.status !in 200..204) {
            return FillReport(
                false,
                "Fill did not change. " + epicReason(response.status, response.body),
                "party=${before.partyId} HTTP ${response.status}"
            )
        }

        // A write is not a result: read the party again and compare.
        val after = try {
            val party = transport.send(PartyPrivacy.partyRequest(before.partyId, token))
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
