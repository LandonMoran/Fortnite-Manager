package com.fortnitecloudsync.locker

import com.fortnitecloudsync.eosparties.EpicUserAgent
import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyRequest
import com.fortnitecloudsync.eosparties.PartyResponse
import com.fortnitecloudsync.eosparties.PartyTransport
import java.util.UUID

// One style channel on an item, as the athena profile keeps it:
// {"channel":"Material","active":"...","owned":["...", ...]}.
data class ProfileVariant(val channel: String, val active: String, val owned: List<String>)

// One item in the athena profile. The map key is the item's guid; itemId is that
// same guid, the value the batch unarchive call takes.
data class ProfileItem(
    val templateId: String,
    val itemId: String,
    val archived: Boolean,
    val variants: List<ProfileVariant>
)

/**
 * The athena profile, for the two things the Locker service does not carry: the
 * archived flag on an item, and the owned style tags.
 *
 * Both routes are the MCP client routes, proven live with his own account:
 *
 *   POST /fortnite/api/game/v2/profile/{accountId}/client/QueryProfile
 *        ?profileId=athena&rvn=-1
 *
 *   POST /fortnite/api/game/v2/profile/{accountId}/client/SetItemArchivedStatusBatch
 *        ?profileId=athena&rvn=-1
 *        {"itemIds":["<guid>", ...],"archived":false}
 *
 * The single-item archived operations do not exist; only this batch call is
 * used. It answers 200.
 */
class AthenaProfile(
    private val transport: PartyTransport,
    private val accessToken: () -> String?,
    private val accountId: String,
    /**
     * The transport for the whole profile read. His profile is megabytes, so it
     * carries the long read limit; the small archive write keeps [transport].
     */
    private val readTransport: PartyTransport = transport,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val newCorrelationId: () -> String = { UUID.randomUUID().toString() },
    private val userAgent: String = EpicUserAgent.VALUE
) {

    fun queryUrl(): String = baseUrl.trimEnd('/') + "/fortnite/api/game/v2/profile/" +
        accountId + "/client/QueryProfile?profileId=athena&rvn=-1"

    fun unarchiveUrl(): String = baseUrl.trimEnd('/') + "/fortnite/api/game/v2/profile/" +
        accountId + "/client/SetItemArchivedStatusBatch?profileId=athena&rvn=-1"

    /**
     * Every item in the athena profile, keyed by its guid.
     *
     * The key was the template id before, so two profile items with the same
     * template id overwrote each other and one guid was lost. A guid is unique by
     * definition, so both items and both ids survive. [itemFor] finds the item a
     * slot holds by its template id.
     */
    fun items(): Map<String, ProfileItem> {
        val response = call("POST", queryUrl(), "{}", "reading your items", readTransport)
        val root = runCatching { Json.mapOrNull(Json.parse(response.body)) }.getOrNull()
            ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
        val changes = Json.listOrNull(root["profileChanges"])
            ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
        val profiles = changes.map { rawChange ->
            val change = Json.mapOrNull(rawChange)
                ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
            Json.mapOrNull(change["profile"])
                ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
        }
        val profile = profiles.firstOrNull()
            ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
        val items = Json.mapOrNull(profile["items"])
            ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)

        val out = LinkedHashMap<String, ProfileItem>()
        for ((key, raw) in items) {
            val item = Json.mapOrNull(raw)
                ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
            val templateId = if (item.containsKey("templateId")) {
                Json.text(item["templateId"])?.takeIf { it.isNotBlank() }
                    ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
            } else {
                key.takeIf { it.isNotBlank() }
                    ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
            }
            // The map key is the item's guid. An item that carries no itemId of its
            // own takes the key: the guid is what the batch unarchive needs, and a
            // blank one used to leave that item with nothing to send.
            val guid = Json.text(item["itemId"])?.takeIf { it.isNotBlank() } ?: key
            val attributes = if (item.containsKey("attributes")) {
                Json.mapOrNull(item["attributes"])
                    ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
            } else {
                null
            }
            val variants = if (item.containsKey("variants")) {
                val rawVariants = Json.listOrNull(item["variants"])
                    ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
                rawVariants.map { entry ->
                    val variant = Json.mapOrNull(entry)
                        ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
                    val channel = Json.text(variant["channel"])?.takeIf { it.isNotBlank() }
                        ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
                    val active = if (variant.containsKey("active")) {
                        Json.text(variant["active"])
                            ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
                    } else {
                        ""
                    }
                    val owned = if (variant.containsKey("owned")) {
                        val rawOwned = Json.listOrNull(variant["owned"])
                            ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
                        rawOwned.map { tag ->
                            Json.text(tag)
                                ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
                        }
                    } else {
                        emptyList()
                    }
                    ProfileVariant(channel = channel, active = active, owned = owned)
                }
            } else {
                emptyList()
            }
            val archived = if (attributes != null && attributes.containsKey("archived")) {
                archivedOrNull(attributes["archived"])
                    ?: throw LockerException.fromMessage(null, PROFILE_UNREADABLE)
            } else {
                false
            }
            out[guid] = ProfileItem(
                templateId = templateId,
                itemId = guid,
                // The profile answers `true` or `1` for an archived item; both mean
                // the same thing, and reading only `true` showed it as not archived.
                archived = archived,
                variants = variants
            )
        }
        return out
    }

    /** The batch call: one request for as many items as he picked. */
    fun unarchive(itemIds: List<String>): PartyResponse {
        val clean = itemIds.filter { it.isNotBlank() }
        if (clean.isEmpty()) {
            throw LockerException.fromMessage(null, "There is nothing to unarchive.")
        }
        val body = Json.write(
            linkedMapOf<String, Any?>(
                "itemIds" to clean,
                "archived" to false
            )
        )
        return call("POST", unarchiveUrl(), body, "unarchiving that item")
    }

    private fun call(
        method: String,
        url: String,
        body: String,
        operation: String,
        sender: PartyTransport = transport
    ): PartyResponse {
        val token = accessToken()
        if (token.isNullOrBlank()) {
            throw LockerException.fromMessage(null, notSignedIn(operation))
        }
        val response = try {
            sender.send(
                PartyRequest(
                    method = method,
                    url = url,
                    headers = mapOf(
                        "Authorization" to "Bearer $token",
                        "Accept" to "application/json",
                        "Content-Type" to "application/json",
                        "X-Epic-Correlation-ID" to newCorrelationId(),
                        "User-Agent" to userAgent
                    ),
                    body = body
                )
            )
        } catch (e: Exception) {
            throw LockerException.fromMessage(null, connectionFailed(operation))
        }
        if (!response.isSuccess) throw LockerException.fromResponse(operation, response.status, response.body)
        return response
    }

    /** One complete sentence for a missing sign-in, named for the action it stopped. */
    private fun notSignedIn(operation: String): String = when (operation) {
        "reading your items" -> "You are not signed in, so I cannot read your items."
        "unarchiving that item" -> "You are not signed in, so I cannot unarchive that item."
        else -> "You are not signed in, so I cannot do that."
    }

    /** One complete sentence for a connection that failed during an item action. */
    private fun connectionFailed(operation: String): String = when (operation) {
        "reading your items" ->
            "I could not reach the item service to read your items. Check your connection."
        "unarchiving that item" ->
            "I could not reach the item service to unarchive that item. Check your connection."
        else -> "I could not reach the item service. Check your connection."
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://fortnite-public-service-prod11.ol.epicgames.com"

        /** Said when a 200 profile reply is not a readable profile. */
        const val PROFILE_UNREADABLE =
            "Your items could not be read. Check your connection, then refresh the locker."

        /** `true`, `1`, `"1"` and `"true"` all mean the item is archived. */
        fun archived(value: Any?): Boolean = archivedOrNull(value) ?: false

        /** The archived flag, or null when a present value has a wrong type. */
        fun archivedOrNull(value: Any?): Boolean? = when (value) {
            true -> true
            false -> false
            is Number -> {
                val d = value.toDouble()
                if (d.isFinite()) d != 0.0 else null
            }
            is String -> when (value.trim().lowercase()) {
                "true", "1" -> true
                "false", "0" -> false
                else -> null
            }
            else -> null
        }
    }
}

/** Every profile record for one template id. Each record has its own guid. */
fun Map<String, ProfileItem>.itemsFor(templateId: String): List<ProfileItem> =
    values.filter { it.templateId == templateId }

/**
 * The one row for a template id, folded from every record that carries it.
 *
 * One template id can have more than one profile record, each with its own guid.
 * The row is archived when any record is archived, and its styles are the union
 * of every record's owned styles. The guid of the first record is kept for
 * callers that need one id; unarchive sends every archived guid.
 */
fun Map<String, ProfileItem>.itemFor(templateId: String): ProfileItem? {
    val records = itemsFor(templateId)
    if (records.isEmpty()) return null
    if (records.size == 1) return records.single()
    val merged = LinkedHashMap<String, ProfileVariant>()
    for (record in records) {
        for (variant in record.variants) {
            val kept = merged[variant.channel]
            merged[variant.channel] = if (kept == null) {
                variant
            } else {
                ProfileVariant(
                    channel = variant.channel,
                    active = kept.active.ifBlank { variant.active },
                    owned = (kept.owned + variant.owned).distinct()
                )
            }
        }
    }
    return records.first().copy(
        archived = records.any { it.archived },
        variants = merged.values.toList()
    )
}
