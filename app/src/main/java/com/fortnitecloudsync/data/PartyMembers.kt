package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.Json

/** One member record, split from the party record. */
internal data class PartyMemberRecord(val accountId: String, val role: String)

/**
 * The members of a party record, split into records.
 *
 * The privacy and fill reads used to search the raw text for his account id and
 * take the next `role` they found. That read a role from wherever the id first
 * appeared, which could be a friend's record or a chat field. Here the list is
 * split first, and a record is matched by its exact `account_id`.
 */
internal object PartyMembers {

    fun of(json: String): List<PartyMemberRecord> {
        val root = runCatching { Json.mapOrNull(Json.parse(json)) }.getOrNull()
            ?: return emptyList()
        val record = when (val current = root["current"]) {
            is List<*> -> Json.mapOrNull(current.firstOrNull())
            else -> Json.mapOrNull(current)
        } ?: root
        return Json.listOrNull(record["members"]).orEmpty().mapNotNull { value ->
            val member = Json.mapOrNull(value) ?: return@mapNotNull null
            val accountId = Json.text(member["account_id"])?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            PartyMemberRecord(accountId, Json.text(member["role"]).orEmpty())
        }
    }
}
