package com.fortnitecloud.endpoint.party

import com.fortnitecloud.endpoint.ServiceEndpoints
import com.fortnitecloud.endpoint.http.AccessTokenProvider
import com.fortnitecloud.endpoint.http.EpicApiException
import com.fortnitecloud.endpoint.http.EpicErrors
import com.fortnitecloud.endpoint.http.EpicLog
import com.fortnitecloud.endpoint.http.EpicTransport
import com.fortnitecloud.endpoint.http.JdkEpicTransport
import com.fortnitecloud.endpoint.http.PartyNotFoundException
import com.fortnitecloud.endpoint.http.ServiceCaller
import com.fortnitecloud.endpoint.http.encodePathSegment
import com.fortnitecloud.endpoint.joinUrl
import com.google.gson.JsonObject

/**
 * Reads the current party and writes party and member meta.
 *
 * Every call blocks. On Android, call from a worker thread.
 *
 * Meta updates are pairs of `key to storedValue`, where `storedValue` is JSON text,
 * usually a quoted string. Use [com.fortnitecloud.endpoint.PartyMeta.encodeString]
 * to build one from plain text.
 *
 * When the server answers `stale_revision`, [setPartyMeta] and [setMyMemberMeta]
 * read the party again and retry one time with the fresh revision. A second stale
 * answer is reported to the caller. The methods that take a revision directly,
 * [patchPartyMeta] and [patchMemberMeta], never retry. [patchPartyMeta] takes the
 * whole party config because Epic requires it in every party PATCH.
 */
class PartyClient(
    private val tokens: AccessTokenProvider,
    private val endpoints: ServiceEndpoints = ServiceEndpoints(),
    private val transport: EpicTransport = JdkEpicTransport(),
) {

    private val caller = ServiceCaller(transport, tokens)

    /** The account's current party, or null when the account is not in a party. */
    fun currentParty(accountId: String): Party? {
        val url = joinUrl(
            endpoints.partyBase,
            "/party/api/v1/Fortnite/user/${encodePathSegment(accountId)}",
        )
        val body = caller.get(url).body
        return parseCurrentParty(EpicErrors.parseObject(body, "the party"))
    }

    /** Like [currentParty], but throws [PartyNotFoundException] when there is no party. */
    fun requireCurrentParty(accountId: String): Party =
        currentParty(accountId)
            ?: throw PartyNotFoundException("The account is not in a party. Join a party in Fortnite first.")

    /** The member record of [accountId] in [party], or null. */
    fun myMember(party: Party, accountId: String): PartyMember? = party.member(accountId)

    /** The member revision of [accountId] in [party]. */
    fun myRevision(party: Party, accountId: String): Long =
        myMember(party, accountId)?.revision
            ?: throw PartyNotFoundException("The account is not a member of this party.")

    /**
     * Sends one PATCH with the given party revision, the whole [config] and the
     * meta updates.
     *
     * A party PATCH must hold the whole party config. Epic rejects or ignores a
     * body without it, and a stale or partial config can change the party.
     *
     * @throws EpicApiException when the server rejects the call, including a stale
     * revision. HTTP 204 means success.
     */
    fun patchPartyMeta(
        partyId: String,
        revision: Long,
        config: JsonObject,
        updates: Map<String, String>,
    ) {
        val url = joinUrl(
            endpoints.partyBase,
            "/party/api/v1/Fortnite/parties/${encodePathSegment(partyId)}",
        )
        caller.patch(url, partyBody(revision, config, updates))
    }

    /**
     * Sends one PATCH with the given member revision.
     *
     * The body has no `meta` wrapper. The revision is the member's own revision,
     * and `delete` is always an empty array.
     */
    fun patchMemberMeta(
        partyId: String,
        memberAccountId: String,
        revision: Long,
        updates: Map<String, String>,
    ) {
        val url = joinUrl(
            endpoints.partyBase,
            "/party/api/v1/Fortnite/parties/${encodePathSegment(partyId)}" +
                "/members/${encodePathSegment(memberAccountId)}/meta",
        )
        caller.patch(url, memberBody(revision, updates))
    }

    /**
     * Sends one PATCH with the party revision, the whole [config] and the meta
     * updates in one body.
     *
     * The live switch uses this to write `Default:PartyMatchmakingInfo_j` and the
     * party config together, so the party never carries one without the other.
     */
    fun patchPartyConfig(
        partyId: String,
        revision: Long,
        config: JsonObject,
        updates: Map<String, String>,
    ) {
        val url = joinUrl(
            endpoints.partyBase,
            "/party/api/v1/Fortnite/parties/${encodePathSegment(partyId)}",
        )
        caller.patch(url, partyBody(revision, config, updates))
    }

    /**
     * Removes the account from the party, one time. HTTP 204 means success.
     *
     * This is a member leave. It is not a party delete: this library has no method
     * that deletes a party, and the live switch never calls one.
     */
    fun leaveParty(partyId: String, accountId: String) {
        val url = joinUrl(
            endpoints.partyBase,
            "/party/api/v1/Fortnite/parties/${encodePathSegment(partyId)}" +
                "/members/${encodePathSegment(accountId)}",
        )
        caller.delete(url)
    }

    /**
     * Writes party meta for the party of [accountId].
     *
     * Reads the party first, then sends one PATCH. On `stale_revision` it reads the
     * party again and retries one time with the fresh revision.
     */
    fun setPartyMeta(accountId: String, updates: Map<String, String>) {
        val first = requireCurrentParty(accountId)
        try {
            patchPartyMeta(first.id, first.revision, first.config, updates)
        } catch (error: EpicApiException) {
            if (!error.isStaleRevision) throw error
            EpicLog.warn("The party revision was stale. Retrying once with the fresh revision.")
            val fresh = requireCurrentParty(accountId)
            patchPartyMeta(fresh.id, fresh.revision, fresh.config, updates)
        }
    }

    /**
     * Writes meta for the member of [accountId] in the account's current party.
     *
     * Uses the member's own revision, never the party revision. Retries one time
     * with a fresh revision after a `stale_revision` error.
     */
    fun setMyMemberMeta(accountId: String, updates: Map<String, String>) {
        val first = requireCurrentParty(accountId)
        val member = first.member(accountId)
            ?: throw PartyNotFoundException("The account is not a member of this party.")
        try {
            patchMemberMeta(first.id, member.accountId, member.revision, updates)
        } catch (error: EpicApiException) {
            if (!error.isStaleRevision) throw error
            EpicLog.warn("The member revision was stale. Retrying once with the fresh revision.")
            val fresh = requireCurrentParty(accountId)
            val freshMember = fresh.member(accountId)
                ?: throw PartyNotFoundException("The account is not a member of this party.")
            patchMemberMeta(fresh.id, freshMember.accountId, freshMember.revision, updates)
        }
    }

    private fun partyBody(
        revision: Long,
        config: JsonObject,
        updates: Map<String, String>,
    ): JsonObject {
        val update = JsonObject()
        updates.forEach { (key, value) -> update.addProperty(key, value) }
        val meta = JsonObject().apply { add("update", update) }
        return JsonObject().apply {
            addProperty("revision", revision)
            add("config", config)
            add("meta", meta)
        }
    }

    private fun memberBody(revision: Long, updates: Map<String, String>): JsonObject {
        val update = JsonObject()
        updates.forEach { (key, value) -> update.addProperty(key, value) }
        return JsonObject().apply {
            add("delete", com.google.gson.JsonArray())
            addProperty("revision", revision)
            add("update", update)
        }
    }
}
