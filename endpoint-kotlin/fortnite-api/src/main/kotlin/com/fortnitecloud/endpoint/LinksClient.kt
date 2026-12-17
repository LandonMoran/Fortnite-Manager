package com.fortnitecloud.endpoint

import com.fortnitecloud.endpoint.http.AccessTokenProvider
import com.fortnitecloud.endpoint.http.EpicApiException
import com.fortnitecloud.endpoint.http.EpicErrors
import com.fortnitecloud.endpoint.http.EpicTransport
import com.fortnitecloud.endpoint.http.JdkEpicTransport
import com.fortnitecloud.endpoint.http.MalformedResponseException
import com.fortnitecloud.endpoint.http.MnemonicNotFoundException
import com.fortnitecloud.endpoint.http.ServiceCaller
import com.fortnitecloud.endpoint.http.booleanOrNull
import com.fortnitecloud.endpoint.http.encodePathSegment
import com.fortnitecloud.endpoint.http.intOrNull
import com.fortnitecloud.endpoint.http.stringOrNull
import com.google.gson.JsonObject

/** One link from the links service, for example a playlist. */
class MnemonicLink internal constructor(
    val namespace: String?,
    val mnemonic: String,
    val linkType: String,
    val version: Int?,
    val active: Boolean?,
    val raw: JsonObject,
) {
    override fun toString(): String = "MnemonicLink(mnemonic=$mnemonic, linkType=$linkType)"
}

/**
 * Looks up mnemonic names, such as a playlist name.
 *
 * A valid mnemonic returns its link type, for example `BR:Playlist`. An unknown
 * name returns HTTP 404 and becomes [MnemonicNotFoundException]. Use this to check
 * a name before you write it to party meta.
 *
 * [tokens] is optional: the links service also answers without a bearer token, but
 * pass a logged-in provider when you have one. Every call blocks.
 */
class LinksClient(
    private val tokens: AccessTokenProvider? = null,
    private val endpoints: ServiceEndpoints = ServiceEndpoints(),
    private val transport: EpicTransport = JdkEpicTransport(),
) {

    private val caller = ServiceCaller(transport, tokens)

    /** Looks up [mnemonic] and returns its link details. */
    fun lookup(mnemonic: String): MnemonicLink {
        val name = mnemonic.trim()
        require(name.isNotEmpty()) { "The mnemonic is empty." }

        val url = joinUrl(endpoints.linksBase, "/links/api/fn/mnemonic/${encodePathSegment(name)}")
        val response = try {
            caller.get(url)
        } catch (error: EpicApiException) {
            if (error.statusCode == 404) throw MnemonicNotFoundException(name)
            throw error
        }

        val json = EpicErrors.parseObject(response.body, "the mnemonic lookup")
        val linkDataElement = json.get("linkData")
        if (linkDataElement != null && !linkDataElement.isJsonObject) {
            throw MalformedResponseException("The mnemonic lookup response has a malformed linkData object.")
        }
        val data = linkDataElement?.asJsonObject ?: json
        val linkTypeElement = data.get("linkType") ?: json.get("linkType")
            ?: throw MalformedResponseException("The mnemonic lookup response has no linkType.")
        if (!linkTypeElement.isJsonPrimitive || !linkTypeElement.asJsonPrimitive.isString ||
            linkTypeElement.asString.isBlank()
        ) {
            throw MalformedResponseException("The mnemonic lookup response has a malformed linkType.")
        }
        val linkType = linkTypeElement.asString
        val found = data.stringOrNull("mnemonic")?.takeIf { it.isNotBlank() }
            ?: json.stringOrNull("mnemonic")?.takeIf { it.isNotBlank() }
            ?: name

        return MnemonicLink(
            namespace = data.stringOrNull("namespace") ?: json.stringOrNull("namespace"),
            mnemonic = found,
            linkType = linkType,
            version = data.intOrNull("version") ?: json.intOrNull("version"),
            active = data.booleanOrNull("active") ?: json.booleanOrNull("active"),
            raw = json,
        )
    }
}
