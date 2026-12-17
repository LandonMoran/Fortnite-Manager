package com.fortnitecloud.endpoint

import com.fortnitecloud.endpoint.http.AccessTokenProvider
import com.fortnitecloud.endpoint.http.EpicErrors
import com.fortnitecloud.endpoint.http.EpicTransport
import com.fortnitecloud.endpoint.http.JdkEpicTransport
import com.fortnitecloud.endpoint.http.MalformedResponseException
import com.fortnitecloud.endpoint.http.ServiceCaller
import com.fortnitecloud.endpoint.http.booleanOrNull
import com.fortnitecloud.endpoint.http.encodePathSegment
import com.fortnitecloud.endpoint.http.stringOrNull
import com.google.gson.JsonObject

/**
 * One page of Creative islands, from favorites or history.
 *
 * The live responses put the items in a `results` array. Every item has a
 * `linkData` object with the mnemonic and link type, plus `linkCode` and a
 * `lastVisited` time. [raw] holds the full response.
 */
class CreativePage internal constructor(
    val results: List<CreativeLink>,
    val hasMore: Boolean,
    val raw: JsonObject,
) {
    val isEmpty: Boolean get() = results.isEmpty()

    override fun toString(): String = "CreativePage(results=${results.size}, hasMore=$hasMore)"
}

/** One Creative island entry. */
class CreativeLink internal constructor(
    val linkCode: String,
    val mnemonic: String?,
    val linkType: String?,
    val isFavorite: Boolean?,
    val lastVisited: String?,
    val metadata: JsonObject,
) {
    /** The island title from the link metadata, when Epic sends one. */
    val title: String?
        get() = metadata.stringOrNull("title") ?: metadata.stringOrNull("name")

    override fun toString(): String = "CreativeLink(linkCode=$linkCode, mnemonic=${mnemonic ?: "-"})"
}

/**
 * Reads the Creative favorites and history of an account.
 *
 * Both calls are read-only. Every call blocks. On Android, call from a worker
 * thread.
 */
class CreativeClient(
    private val tokens: AccessTokenProvider,
    private val endpoints: ServiceEndpoints = ServiceEndpoints(),
    private val transport: EpicTransport = JdkEpicTransport(),
) {

    private val caller = ServiceCaller(transport, tokens)

    /** Islands the account marked as a favorite. */
    fun favorites(accountId: String, limit: Int? = null): CreativePage =
        fetch("favorites", accountId, limit)

    /** Islands the account played most recently. */
    fun history(accountId: String, limit: Int? = null): CreativePage =
        fetch("history", accountId, limit)

    private fun fetch(kind: String, accountId: String, limit: Int?): CreativePage {
        val path = "/fortnite/api/game/v2/creative/$kind/${encodePathSegment(accountId)}" +
            (limit?.let { "?limit=$it" } ?: "")
        val url = joinUrl(endpoints.creativeBase, path)
        val json = EpicErrors.parseObject(caller.get(url).body, "the Creative $kind response")

        val resultsElement = json.get("results")
        if (resultsElement == null || !resultsElement.isJsonArray) {
            throw MalformedResponseException("The Creative $kind response has no results list.")
        }
        val results = resultsElement.asJsonArray.map { element ->
            if (!element.isJsonObject) {
                throw MalformedResponseException("The Creative $kind response has a malformed result.")
            }
            val item = element.asJsonObject
            val linkDataElement = item.get("linkData")
            if (linkDataElement != null && !linkDataElement.isJsonObject) {
                throw MalformedResponseException("The Creative $kind response has a malformed linkData object.")
            }
            val linkData = linkDataElement?.asJsonObject ?: JsonObject()
            val linkCodeElement = item.get("linkCode")
            if (linkCodeElement != null &&
                (!linkCodeElement.isJsonPrimitive || !linkCodeElement.asJsonPrimitive.isString)
            ) {
                throw MalformedResponseException("The Creative $kind response has a malformed linkCode.")
            }
            val mnemonicElement = linkData.get("mnemonic")
            if (mnemonicElement != null &&
                (!mnemonicElement.isJsonPrimitive || !mnemonicElement.asJsonPrimitive.isString)
            ) {
                throw MalformedResponseException("The Creative $kind response has a malformed mnemonic.")
            }
            val linkCode = linkCodeElement?.asString?.takeIf { it.isNotBlank() }
                ?: mnemonicElement?.asString?.takeIf { it.isNotBlank() }
                ?: throw MalformedResponseException("The Creative $kind response has a result with no link code.")
            val metadataElement = linkData.get("metadata")
            if (metadataElement != null && !metadataElement.isJsonObject) {
                throw MalformedResponseException("The Creative $kind response has malformed link metadata.")
            }
            CreativeLink(
                linkCode = linkCode,
                mnemonic = mnemonicElement?.asString,
                linkType = linkTypeOf(linkData, item, kind),
                isFavorite = item.booleanOrNull("isFavorite"),
                lastVisited = item.stringOrNull("lastVisited"),
                metadata = metadataElement?.asJsonObject ?: JsonObject(),
            )
        }
        val hasMoreElement = json.get("hasMore")
        if (hasMoreElement != null &&
            (!hasMoreElement.isJsonPrimitive || !hasMoreElement.asJsonPrimitive.isBoolean)
        ) {
            throw MalformedResponseException("The Creative $kind response has a malformed hasMore field.")
        }
        return CreativePage(
            results = results,
            hasMore = hasMoreElement?.asBoolean ?: false,
            raw = json,
        )
    }

    /** A present linkType must be a string; an absent one stays null. */
    private fun linkTypeOf(linkData: JsonObject, item: JsonObject, kind: String): String? {
        for (source in listOf(linkData, item)) {
            val element = source.get("linkType") ?: continue
            if (!element.isJsonPrimitive || !element.asJsonPrimitive.isString) {
                throw MalformedResponseException("The Creative $kind response has a malformed linkType.")
            }
            return element.asString
        }
        return null
    }
}
