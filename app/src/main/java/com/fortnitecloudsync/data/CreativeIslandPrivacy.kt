package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyException

/**
 * Launch privacy for a Creative island whose queue policy is Party Choice.
 *
 * Fortnite keeps the player's preference on the party in the party meta key
 * `Default:PreferredPrivacy_s`. A Party Service capture from 2025-09-24 stores
 * `Private` there (PartyInfo.md), and the app already writes `Fill` and
 * `NoFill` to the same key live for squad fill.
 *
 * The client applies party preferred privacy to a Creative island's `Privacy`:
 * a 2025-06-18 log (36.10) shows "party preferred privacy [Fill]" on a Creative
 * island with `Privacy [Fill]`, and a 2026-05-31 log (40.41) shows a Creative
 * island toggling `Privacy changed from Fill to Private` and back, with
 * `FFortPartyRepData::PreferredPrivacy` touched by the same toggle. A
 * 2026-12-09 log (44.00) still shows Creative `Privacy [Fill]`.
 *
 * Current live Fortnite is 44.10 (2026-12-17). No public 44.10 log or capture
 * with these lines was found, so the exact key mapping is not yet confirmed on
 * 44.10 or live-tested by the app. The read-back is the only claim the app
 * makes: it speaks what the party key holds and never says it saw the game
 * screen.
 *
 * The write uses the same party PATCH and revision guard as fill:
 *
 * ```
 * PATCH https://party-service-prod.ol.epicgames.com/party/api/v1/Fortnite/parties/{partyId}
 * {"revision":N,"meta":{"update":{"Default:PreferredPrivacy_s":"Private"},"delete":[]}}
 * ```
 *
 * Only the party read-back is claimed. It is not yet proved live in the app.
 */
enum class IslandLaunchPrivacy(
    val wire: String,
    val label: String,
    val detail: String
) {
    PUBLIC("Fill", "Public", "Anyone can join the island."),
    PRIVATE("Private", "Private", "Only your party can join the island.");

    companion object {
        fun byWire(value: String?): IslandLaunchPrivacy? =
            values().firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) }
    }
}

/** What one Creative privacy write did, and what the party read-back showed. */
data class IslandPrivacyWriteReport(
    val ok: Boolean,
    /** True when the account is in no party, so there was no key to write. */
    val partyMissing: Boolean,
    val spoken: String,
    val detail: String
)

/**
 * Reads the Creative launch privacy from the party, writes it once, and reads
 * the party again. Every call blocks, so call it from a worker thread.
 */
class CreativeIslandPrivacy(
    private val tokenProvider: () -> String?,
    private val accountIdProvider: () -> String?,
    private val transport: EpicTransport = HttpUrlConnectionTransport(),
    /** A fresh Epic token for one retry after a 401. */
    private val renewToken: () -> String? = { Session.freshEpicToken() }
) {

    companion object {
        /** The party meta key Fortnite reads as the party's preferred privacy. */
        const val KEY = "Default:PreferredPrivacy_s"
        const val PARTY_HOST = "https://party-service-prod.ol.epicgames.com"
        const val USER_AGENT = "python-requests/2.34.2"

        /** The privacy PATCH: one key on the party, with the party revision. */
        fun patchRequest(
            partyId: String,
            revision: Int,
            token: String,
            privacy: IslandLaunchPrivacy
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
                append(privacy.wire).append("\"},\"delete\":[]}")
                append('}')
            }
        )

        /** The launch privacy a party record carries, or null when it carries none. */
        fun storedIn(json: String): IslandLaunchPrivacy? {
            val pattern = Regex("\"" + Regex.escape(KEY) + "\"\\s*:\\s*\"([^\"]*)\"")
            return IslandLaunchPrivacy.byWire(pattern.find(json)?.groupValues?.get(1))
        }
    }

    /** Write the chosen launch privacy once, then read the party back. */
    fun set(privacy: IslandLaunchPrivacy): IslandPrivacyWriteReport {
        val startToken = tokenProvider()
            ?: return fail(
                "Not signed in to Epic, so nothing was sent. Sign in to Epic first.",
                "no token"
            )
        val account = accountIdProvider()
            ?: return fail(
                "Not signed in to Epic, so nothing was sent. Sign in to Epic first.",
                "no account id"
            )

        var token = startToken
        var renewed = false
        val partyId: String
        val beforeJson: String
        while (true) {
            try {
                val user = transport.send(PartyPrivacy.userPartyRequest(account, token))
                if (user.status == 401 && !renewed) {
                    val fresh = renewToken()?.takeIf { it.isNotBlank() && it != token }
                    if (fresh != null) {
                        token = fresh
                        renewed = true
                        continue
                    }
                }
                if (user.status != 200) {
                    return fail(
                        "${readFailure(user.status)} Nothing was sent.",
                        "party read HTTP ${user.status}"
                    )
                }
                val id = PartyFill.partyIdIn(user.body)
                    ?: return IslandPrivacyWriteReport(
                        false,
                        true,
                        "You are not in a party right now. Start Fortnite, then try again. Nothing was sent.",
                        "no party"
                    )
                val party = transport.send(PartyPrivacy.partyRequest(id, token))
                if (party.status == 401 && !renewed) {
                    val fresh = renewToken()?.takeIf { it.isNotBlank() && it != token }
                    if (fresh != null) {
                        token = fresh
                        renewed = true
                        continue
                    }
                }
                if (party.status != 200) {
                    return fail(
                        "${readFailure(party.status)} Nothing was sent.",
                        "party HTTP ${party.status}"
                    )
                }
                partyId = id
                beforeJson = party.body
                break
            } catch (e: Exception) {
                val why = reason(e)
                return fail(
                    "The party could not be read: $why. Check your connection, then try again. Nothing was sent.",
                    "read failed: $why"
                )
            }
        }

        val revision = PartyFill.revisionIn(beforeJson)
        val before = storedIn(beforeJson)
        if (before == privacy) {
            return IslandPrivacyWriteReport(
                true,
                false,
                "The party already had the island ${privacy.label}.",
                "party=$partyId revision=$revision already=${privacy.wire}"
            )
        }
        if (!PartyFill.isCaptain(beforeJson, account)) {
            return fail(
                "Only the party leader can change the island's privacy. Nothing was sent.",
                "party=$partyId role not captain"
            )
        }
        if (revision == null) {
            return fail(
                "The party revision could not be read, so nothing was sent. Refresh the party, then try again.",
                "party=$partyId revision missing"
            )
        }

        var activeToken = tokenProvider() ?: token
        var writeRenewed = false
        var response = try {
            transport.send(patchRequest(partyId, revision, activeToken, privacy))
        } catch (e: Exception) {
            val why = reason(e)
            return fail("The island privacy did not change. The request failed: $why", why)
        }
        if (response.status == 401) {
            val fresh = renewToken()?.takeIf { it.isNotBlank() && it != activeToken }
            if (fresh != null) {
                activeToken = fresh
                writeRenewed = true
                response = try {
                    transport.send(patchRequest(partyId, revision, activeToken, privacy))
                } catch (e: Exception) {
                    val why = reason(e)
                    return fail("The island privacy did not change. The request failed: $why", why)
                }
            }
        }
        if (response.status !in 200..204) {
            return fail(
                "The island privacy did not change. " + writeFailure(response.status, response.body),
                "party=$partyId HTTP ${response.status}"
            )
        }

        // A write is not a result: read the party again and compare.
        val after: Pair<IslandLaunchPrivacy?, Int?> = try {
            var party = transport.send(PartyPrivacy.partyRequest(partyId, activeToken))
            if (party.status == 401 && !writeRenewed) {
                val fresh = renewToken()?.takeIf { it.isNotBlank() && it != activeToken }
                if (fresh != null) {
                    activeToken = fresh
                    party = transport.send(PartyPrivacy.partyRequest(partyId, activeToken))
                }
            }
            if (party.status != 200) {
                return fail(
                    "Epic accepted the change, but the party could not be read back, so it is not confirmed. Refresh the party to check.",
                    "party=$partyId read-back HTTP ${party.status}"
                )
            }
            storedIn(party.body) to PartyFill.revisionIn(party.body)
        } catch (e: Exception) {
            val why = reason(e)
            return fail(
                "Epic accepted the change, but the party could not be read back, so it is not confirmed. Refresh the party to check: $why",
                "party=$partyId read-back failed: $why"
            )
        }

        val (afterPrivacy, afterRevision) = after
        val detail = "party=$partyId revision $revision -> ${afterRevision ?: "unknown"} " +
            "privacy=${privacy.wire} stored=${afterPrivacy?.wire ?: "none"}"
        return when (afterPrivacy) {
            privacy -> IslandPrivacyWriteReport(
                true,
                false,
                "The party kept the island ${privacy.label}.",
                detail
            )
            null -> fail(
                "The party did not keep an island privacy setting, so it is not confirmed.",
                detail
            )
            else -> fail(
                "The island privacy did not change. The party still says ${afterPrivacy.label}.",
                detail
            )
        }
    }

    private fun fail(spoken: String, detail: String): IslandPrivacyWriteReport =
        IslandPrivacyWriteReport(false, false, spoken, detail)

    private fun reason(e: Exception): String =
        e.message?.takeIf { it.isNotBlank() } ?: e::class.java.simpleName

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
