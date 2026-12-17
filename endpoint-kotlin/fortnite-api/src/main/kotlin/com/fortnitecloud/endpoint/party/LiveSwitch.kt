package com.fortnitecloud.endpoint.party

import com.fortnitecloud.endpoint.MatchmakingMeta
import com.fortnitecloud.endpoint.http.EpicApiException
import com.fortnitecloud.endpoint.http.EpicLog
import com.fortnitecloud.endpoint.http.LiveSwitchRefusedException
import com.fortnitecloud.endpoint.http.LiveSwitchTimeoutException
import com.fortnitecloud.endpoint.http.PartyNotFoundException
import com.fortnitecloud.endpoint.http.stringOrNull
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration

/**
 * One read of the member meta during a switch.
 *
 * [attempt] is 0 for the read after the member leave, and 1 to
 * [LiveSwitch.MAX_RETRIES] for the reads after a retry write.
 *
 * [seenTimestampMillis] is the `timestamp` the read found in the member meta,
 * in epoch milliseconds. [writtenTimestampMillis] is the `timestamp` this
 * attempt wrote back, in epoch milliseconds. Both are null when there was
 * nothing to read or write.
 */
class LiveSwitchAttempt internal constructor(
    /** 0 for the read after the leave, then 1, 2 and 3 for the retries. */
    val attempt: Int,
    /** The member link this read found, or null. */
    val memberLinkId: String?,
    /** The `timestamp` this read found, in epoch milliseconds, or null. */
    val seenTimestampMillis: Long?,
    /** The `timestamp` this attempt wrote back, in epoch milliseconds, or null. */
    val writtenTimestampMillis: Long?,
    /** True when this read found the link that was written. */
    val held: Boolean,
) {
    override fun toString(): String =
        "LiveSwitchAttempt(attempt=$attempt, held=$held, memberLinkId=$memberLinkId, " +
            "seenTimestampMillis=$seenTimestampMillis, " +
            "writtenTimestampMillis=$writtenTimestampMillis)"
}

/**
 * The outcome of [LiveSwitch.switchTo].
 *
 * [survived] is the answer to the question that matters: after the party came
 * back, did the member still carry the island link that was written?
 *
 * [attempts] holds every read, with the timestamp it saw and the timestamp it
 * wrote back, in epoch milliseconds. A caller can print [message] as it is.
 */
class LiveSwitchResult internal constructor(
    /** The party the account was in before the switch. */
    val partyId: String,
    /** The link code that was written. */
    val linkCode: String,
    /** The matchmaking id of this selection. */
    val matchmakingId: String,
    /** The link the member carries after the switch, or null. */
    val memberLinkId: String?,
    /** How many times the party list was read. */
    val checks: Int,
    /** How many retry writes were sent. At most [LiveSwitch.MAX_RETRIES]. */
    val retries: Int,
    /** Every read, in order. */
    val attempts: List<LiveSwitchAttempt>,
) {
    /** True when the member link after the party came back is [linkCode]. */
    val survived: Boolean get() = memberLinkId != null && memberLinkId == linkCode

    /** Every timestamp read from the member meta, in epoch milliseconds, in order. */
    val seenTimestampsMillis: List<Long> get() = attempts.mapNotNull { it.seenTimestampMillis }

    /** Every timestamp written to the member meta, in epoch milliseconds, in order. */
    val writtenTimestampsMillis: List<Long> get() = attempts.mapNotNull { it.writtenTimestampMillis }

    /** A plain sentence for the caller. */
    val message: String
        get() = when {
            survived -> "The link survived. The next match uses that island."
            retries > 0 ->
                "The client kept its own value after $retries retries. " +
                    "The member link is ${memberLinkId ?: "not set"}."
            else ->
                "The client kept its own value. The member link is ${memberLinkId ?: "not set"}."
        }

    override fun toString(): String =
        "LiveSwitchResult(partyId=$partyId, survived=$survived, checks=$checks, " +
            "retries=$retries, attempts=$attempts)"
}

/**
 * Switches a solo party to another Creative island for the next match.
 *
 * The route, proven with the Python test kit:
 * 1. Write `Default:MatchmakingInfo_j` to your own member record. The value holds
 *    `islandSelection.island.LinkId`, a fresh 32 hex upper `matchmakingId` and
 *    `timestamp` now.
 * 2. Write `Default:PartyMatchmakingInfo_j` and the party `config` in one PATCH.
 * 3. Leave the party once with `DELETE
 *    /party/api/v1/Fortnite/parties/{partyId}/members/{accountId}`. The client
 *    joins a new party and reads the member meta back.
 * 4. Poll the party list until the party returns, then check the member link.
 * 5. If the client wrote its own link, read the `timestamp` the client wrote,
 *    write our link again with `timestamp` one second later, and poll again.
 *    At most [MAX_RETRIES] times. The client keeps its own value when its
 *    timestamp is newer, so one second ahead holds the value.
 *
 * The tool refuses, and writes nothing, when the party has more than one member
 * (a live switch would change the island for everyone), and when the account is
 * in a match or in matchmaking. It never deletes a party: the only delete is the
 * member leave, called once.
 *
 * Every call blocks. On Android, call from a worker thread.
 */
class LiveSwitch(
    private val parties: PartyClient,
    private val clock: Clock = Clock.systemUTC(),
    private val random: SecureRandom = SecureRandom(),
    private val pollInterval: Duration = Duration.ofMillis(500),
    private val pollTimeout: Duration = Duration.ofSeconds(20),
) {

    /**
     * Switches the solo party of [accountId] to the island [linkCode].
     *
     * @throws LiveSwitchRefusedException when the party is not solo, or the account
     * is in a match or in matchmaking. Nothing was written.
     * @throws LiveSwitchTimeoutException when the party did not come back in
     * [pollTimeout].
     */
    fun switchTo(accountId: String, linkCode: String): LiveSwitchResult {
        val code = linkCode.trim()
        require(code.isNotEmpty()) { "The link code is empty." }

        var party = parties.requireCurrentParty(accountId)
        requireSolo(party)
        val member = party.member(accountId)
            ?: throw PartyNotFoundException("The account is not a member of this party.")
        requireInLobby(party, member)

        var matchmakingId = MatchmakingMeta.newMatchmakingId(random)
        val firstTimestampSeconds = MatchmakingMeta.timestampSeconds(clock.instant())
        val firstTimestampMillis = firstTimestampSeconds * 1_000L
        val firstStored = storedMemberValue(member)

        party = writeMember(
            accountId = accountId,
            party = party,
            updates = mapOf(
                MatchmakingMeta.MEMBER_KEY to
                    MatchmakingMeta.memberInfo(
                        code,
                        matchmakingId,
                        firstTimestampSeconds,
                        firstStored,
                    ),
            ),
        )
        party = writeParty(
            accountId = accountId,
            party = party,
            updates = mapOf(MatchmakingMeta.PARTY_KEY to MatchmakingMeta.partyInfo(code)),
        )

        EpicLog.info("Leaving party ${party.id} once so the client reads the new member meta.")
        parties.leaveParty(party.id, member.accountId)

        var (current, checks) = awaitParty(accountId)
            ?: throw timeout()
        var stored = memberValue(current, accountId)
        var link = MatchmakingMeta.linkIdOf(stored)
        var writtenMillis = firstTimestampMillis
        val attempts = mutableListOf(
            LiveSwitchAttempt(
                attempt = 0,
                memberLinkId = link,
                seenTimestampMillis = MatchmakingMeta.timestampMillisOf(stored),
                writtenTimestampMillis = firstTimestampMillis,
                held = link == code,
            ),
        )
        var retries = 0

        while (link != code && retries < MAX_RETRIES) {
            retries += 1
            val seenMillis = MatchmakingMeta.timestampMillisOf(stored)
            val retryMillis = (seenMillis ?: writtenMillis) + 1_000L
            val retrySeconds = retryMillis / 1_000L
            EpicLog.info(
                "The member link is ${link ?: "not set"} at ${seenMillis ?: "no"} ms. " +
                    "Retry $retries of $MAX_RETRIES writes the link at $retryMillis ms.",
            )

            // Every retry write is a new selection, so it gets a fresh id.
            matchmakingId = MatchmakingMeta.newMatchmakingId(random)
            writeMember(
                accountId = accountId,
                party = current,
                updates = mapOf(
                    MatchmakingMeta.MEMBER_KEY to
                        MatchmakingMeta.memberInfo(
                            code,
                            matchmakingId,
                            retrySeconds,
                            stored,
                        ),
                ),
            )
            writtenMillis = retrySeconds * 1_000L

            val poll = awaitParty(accountId) ?: throw timeout(retries)
            checks += poll.second
            current = poll.first
            stored = memberValue(current, accountId)
            link = MatchmakingMeta.linkIdOf(stored)
            attempts += LiveSwitchAttempt(
                attempt = retries,
                memberLinkId = link,
                seenTimestampMillis = MatchmakingMeta.timestampMillisOf(stored),
                writtenTimestampMillis = retryMillis,
                held = link == code,
            )
        }

        EpicLog.info(
            "The party came back as ${current.id} after $checks checks. " +
                "The member link is ${link ?: "not set"}. Retries: $retries.",
        )
        if (link != code) {
            EpicLog.warn(
                "The client kept its own value after $retries retries. " +
                    "The timestamps seen were ${attempts.map { it.seenTimestampMillis }} ms.",
            )
        }

        return LiveSwitchResult(
            partyId = party.id,
            linkCode = code,
            matchmakingId = matchmakingId,
            memberLinkId = link,
            checks = checks,
            retries = retries,
            attempts = attempts,
        )
    }

    /** Refuses a party of more than one member, because the island would change for all. */
    private fun requireSolo(party: Party) {
        if (party.members.size != 1) {
            throw LiveSwitchRefusedException(
                "The party has ${party.members.size} members. The live switch works only in a " +
                    "party of one. Play solo, then try again. Nothing was changed.",
            )
        }
    }

    /** Refuses a match, matchmaking and every state that is not the lobby. */
    private fun requireInLobby(party: Party, member: PartyMember) {
        val state = party.meta.stringOrNull(PARTY_STATE_KEY)
        if (!state.isNullOrBlank() && !state.equals(LOBBY_STATE, ignoreCase = true)) {
            throw LiveSwitchRefusedException(
                "The party state is $state. Wait until you are back in the lobby. " +
                    "Nothing was changed.",
            )
        }

        val joinedInProgress = party.meta.stringOrNull(JOINED_IN_PROGRESS_KEY)
        if (joinedInProgress.equals("true", ignoreCase = true)) {
            throw LiveSwitchRefusedException(
                "A match is joined in progress. Wait until the match ends. Nothing was changed.",
            )
        }

        val sessionId = MatchmakingMeta.sessionIdOf(
            member.meta.stringOrNull(MatchmakingMeta.MEMBER_KEY),
        )
        if (!sessionId.isNullOrBlank()) {
            throw LiveSwitchRefusedException(
                "You are in a match or in matchmaking. Wait until you are back in the lobby. " +
                    "Nothing was changed.",
            )
        }
    }

    /** The stored member matchmaking value of [accountId] in [party], or null. */
    private fun memberValue(party: Party, accountId: String): String? {
        val member = party.member(accountId) ?: return null
        return storedMemberValue(member)
    }

    /**
     * The member matchmaking value, or null when the key is absent.
     *
     * Refuses a present key that is not a string with a valid stored JSON shape,
     * so a malformed value is never silently replaced.
     */
    private fun storedMemberValue(member: PartyMember): String? {
        if (!member.meta.has(MatchmakingMeta.MEMBER_KEY)) return null
        val element = member.meta.get(MatchmakingMeta.MEMBER_KEY)
        val value = if (element.isJsonPrimitive && element.asJsonPrimitive.isString) {
            element.asString
        } else {
            null
        }
        if (!MatchmakingMeta.hasValidShape(value)) {
            throw LiveSwitchRefusedException(
                "The member matchmaking meta is malformed. Nothing was changed.",
            )
        }
        return value
    }

    /** Writes the member meta with the member revision, and returns the party that was used. */
    private fun writeMember(accountId: String, party: Party, updates: Map<String, String>): Party {
        val member = party.member(accountId)
            ?: throw PartyNotFoundException("The account is not a member of this party.")
        try {
            parties.patchMemberMeta(party.id, member.accountId, member.revision, updates)
            return party
        } catch (error: EpicApiException) {
            if (!error.isStaleRevision) throw error
            EpicLog.warn("The member revision was stale. Retrying once with the fresh revision.")
            val fresh = parties.requireCurrentParty(accountId)
            val freshMember = fresh.member(accountId)
                ?: throw PartyNotFoundException("The account is not a member of this party.")
            parties.patchMemberMeta(fresh.id, freshMember.accountId, freshMember.revision, updates)
            return fresh
        }
    }

    /** Writes the party meta and config in one PATCH, and returns the party that was used. */
    private fun writeParty(accountId: String, party: Party, updates: Map<String, String>): Party {
        try {
            parties.patchPartyConfig(party.id, party.revision, party.config, updates)
            return party
        } catch (error: EpicApiException) {
            if (!error.isStaleRevision) throw error
            EpicLog.warn("The party revision was stale. Retrying once with the fresh revision.")
            val fresh = parties.requireCurrentParty(accountId)
            parties.patchPartyConfig(fresh.id, fresh.revision, fresh.config, updates)
            return fresh
        }
    }

    /** Polls the party list until a party returns, or the timeout passes. */
    private fun awaitParty(accountId: String): Pair<Party, Int>? {
        val deadline = System.nanoTime() + pollTimeout.toNanos()
        var checks = 0
        while (true) {
            Thread.sleep(pollInterval.toMillis().coerceAtLeast(1L))
            checks += 1
            val party = parties.currentParty(accountId)
            if (party != null) return party to checks
            if (System.nanoTime() >= deadline) return null
        }
    }

    /** The report for a party that does not come back. */
    private fun timeout(retry: Int? = null): LiveSwitchTimeoutException =
        LiveSwitchTimeoutException(
            "The party did not come back within ${pollTimeout.seconds} seconds" +
                (if (retry == null) "" else " after retry $retry") +
                ". Fortnite may be offline. The member meta write is saved.",
        )

    companion object {
        /** How many times the member meta is written again after the client overwrites it. */
        const val MAX_RETRIES = 3

        private const val PARTY_STATE_KEY = "Default:PartyState_s"
        private const val JOINED_IN_PROGRESS_KEY = "Default:PartyIsJoinedInProgress_b"
        private const val LOBBY_STATE = "BattleRoyaleView"
    }
}
