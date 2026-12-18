package com.fortnitecloud.discovery

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URLEncoder

/**
 * Finds a Fortnite mode by name, and returns it in words a TalkBack user can hear.
 *
 * One search call and one links lookup per match:
 * 1. `POST /api/island-search/v1/search?accountId=...` finds link codes by text.
 *    The reply has the code and its player count, but no title.
 * 2. `GET /links/api/fn/mnemonic/{code}` gives the title, creator and
 *    `matchmakingV2` sizes.
 *
 * Every call uses the user's Epic access token as `Authorization: bearer ...`.
 */
class ModeSearch(
    private val transport: DiscoveryTransport,
    private val accessToken: String,
    private val accountId: String,
    private val locale: String = "en-US-POSIX",
) {
    /**
     * Finds modes by text. [limit] caps the network results, because each one
     * needs a link lookup.
     */
    fun search(query: String, page: Int = 0, limit: Int = 20): List<ModeResult> {
        val request = DiscoveryRequest(
            method = "POST",
            url = "$SEARCH_HOST/api/island-search/v1/search?accountId=${encode(accountId)}",
            headers = jsonHeaders(),
            body = searchBody(query, page),
        )
        val body = send(request)
        val root = try {
            checkJsonDepth(body)
            JsonParser.parseString(body).obj()
        } catch (e: Exception) {
            null
        } ?: throw DiscoveryFailure(DiscoveryHttpException.sentence(200))
        val resultsElement = root.get("results")
        if (resultsElement == null || !resultsElement.isJsonArray) {
            // A missing or non-list results field is not "no matches".
            throw DiscoveryFailure(DiscoveryHttpException.sentence(200))
        }
        val results = resultsElement.asJsonArray.toList()

        // Every row is one Epic sent. The app holds no mode of its own, so a search
        // that finds nothing says so instead of showing a built-in list.
        val merged = LinkedHashMap<String, ModeResult>()
        var looked = 0
        for (result in results) {
            if (looked >= limit) break
            // Every row looked at counts, including one whose link read fails.
            looked += 1
            val row = result.obj()
                ?: throw DiscoveryFailure(DiscoveryHttpException.sentence(200))
            val code = row.string("linkCode")?.takeIf { it.isNotBlank() }
                ?: throw DiscoveryFailure(DiscoveryHttpException.sentence(200))
            val playersNow = row.number("globalCCU")
            val mode = record(code, playersNow) ?: continue
            merged[code] = mode
        }
        return merged.values.toList()
    }

    /** One link record from the links service, with [playersNow] when the caller knows it. */
    private fun record(code: String, playersNow: Int?): ModeResult? {
        val request = DiscoveryRequest(
            method = "GET",
            url = "$LINKS_HOST/links/api/fn/mnemonic/${encode(code)}",
            headers = listOf("Authorization" to "bearer $accessToken"),
        )
        val response = transport.send(request)
        if (response.status == 404) return null
        if (response.status !in 200..299) throw DiscoveryHttpException(request, response)

        val root = objectOf(response.body)
        val metadata = root.get("metadata")?.takeIf { it.isJsonObject }?.asJsonObject
        val matchmakingV2 = metadata?.get("matchmakingV2")?.takeIf { it.isJsonObject }?.asJsonObject
        val matchmaking = metadata?.get("matchmaking")?.takeIf { it.isJsonObject }?.asJsonObject

        // A mnemonic is a code, not a title, so a record with no title says
        // nothing rather than reading its own code out. The screen then says the
        // row has no name.
        val title = metadata?.string("title")?.trim()?.takeIf { it.isNotEmpty() }
            ?: metadata?.get("alt_title")?.takeIf { it.isJsonObject }?.asJsonObject?.string("en")
            ?: ""

        return ModeResult(
            code = code,
            title = title,
            teamSize = matchmakingV2?.number("maxTeamSize")
                ?: matchmaking?.number("playersPerTeam")
                ?: 0,
            maxPlayers = matchmakingV2?.number("maxPlayers")
                ?: matchmaking?.number("maximumNumberOfPlayers")
                ?: matchmaking?.number("playerCount")
                ?: 0,
            playersNow = playersNow,
            // Only a name is spoken. The record's `accountId` is the creator's
            // id, and an id is never said aloud, so a record with no name says
            // nothing about the creator rather than reading an id out.
            creator = root.string("creatorName")?.trim().orEmpty(),
            linkType = root.string("linkType") ?: "",
        )
    }

    private fun send(request: DiscoveryRequest): String {
        val response = transport.send(request)
        if (response.status !in 200..299) throw DiscoveryHttpException(request, response)
        return response.body
    }

    private fun jsonHeaders() = listOf(
        "Authorization" to "bearer $accessToken",
        "Content-Type" to "application/json",
    )

    private fun searchBody(query: String, page: Int): String = jsonObject(
        "namespace" to jsonString("fortnite"),
        "context" to jsonArray(emptyList()),
        "locale" to jsonString(locale),
        "search" to jsonString(query),
        "orderBy" to jsonString("globalCCU"),
        "ratingAuthority" to jsonString(""),
        "rating" to jsonString(""),
        "page" to page.toString(),
    )

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun objectOf(body: String): JsonObject {
        val parsed = try {
            checkJsonDepth(body)
            JsonParser.parseString(body)
        } catch (e: Exception) {
            null
        }
        return parsed?.obj() ?: throw DiscoveryFailure(DiscoveryHttpException.sentence(200))
    }

    private fun com.google.gson.JsonElement?.obj(): JsonObject? =
        if (this != null && isJsonObject) asJsonObject else null

    private fun com.google.gson.JsonElement?.array(): List<com.google.gson.JsonElement> =
        if (this != null && isJsonArray) asJsonArray.toList() else emptyList()

    private fun JsonObject.string(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    private fun JsonObject.number(name: String): Int? {
        val primitive = get(name)
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
            ?.asJsonPrimitive ?: return null
        return runCatching { primitive.asBigDecimal.intValueExact() }.getOrNull()
    }

    companion object {
        const val SEARCH_HOST = "https://fngw-svc-gc-livefn.ol.epicgames.com"
        const val LINKS_HOST = "https://links-public-service-live.ol.epicgames.com"

        /** Deepest object or array nesting these Gson readers accept. */
        private const val MAX_JSON_DEPTH = 128

        private fun checkJsonDepth(text: String) {
            var depth = 0
            var inString = false
            var escaped = false
            for (ch in text) {
                if (inString) {
                    if (escaped) escaped = false
                    else if (ch == '\\') escaped = true
                    else if (ch == '"') inString = false
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '{', '[' -> {
                        depth++
                        if (depth > MAX_JSON_DEPTH) throw IllegalArgumentException("JSON nesting is too deep")
                    }
                    '}', ']' -> if (depth > 0) depth--
                }
            }
        }
    }
}
