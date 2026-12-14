package com.fortnitecloud.discovery

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URLEncoder

/**
 * A lookup that cannot run because the discovery token is not held.
 *
 * The token is asked for before any request, so a call with no
 * `X-Epic-Access-Token` is never sent: it could only come back as a bare
 * refusal. [sentence] is one full sentence for TalkBack, with no code in it.
 */
class DiscoverySignInException(val sentence: String) : Exception(sentence) {
    companion object {
        /** Said when he typed a Creative code and no discovery token was held. */
        const val LOOKUP = "I need to sign in again before I can look up that code."
    }
}

/**
 * Finds a Fortnite mode by name or by code, and returns it in words a TalkBack user can hear.
 *
 * The flow matches the client:
 * 1. `GET /fortnite/api/discovery/accessToken/{branch}` gives the token the discovery surface
 *    needs in `X-Epic-Access-Token`.
 * 2. `POST /api/v2/discovery/surface/{surface}` lists the panels of the Frontend or Browse page.
 * 3. `POST /api/island-search/v1/search?accountId=...` finds link codes by text. The reply has
 *    the code and its player count, but no title, so each code needs the links service.
 * 4. `GET /links/api/fn/mnemonic/{code}` gives the title, creator and `matchmakingV2` sizes.
 *
 * Every call uses the user's Epic access token as `Authorization: bearer ...`.
 */
class ModeSearch(
    private val transport: DiscoveryTransport,
    private val accessToken: String,
    private val discoveryAccessToken: String,
    private val accountId: String,
    private val locale: String = "en-US-POSIX",
) {
    /** Epic's main modes. No network call, and no player count. */
    fun modes(): List<ModeResult> = EpicModes.all.map(::fixedResult)

    /** Epic's main modes whose name matches [query]. No network call. */
    fun searchLocal(query: String): List<ModeResult> = EpicModes.search(query).map(::fixedResult)

    /** The discovery token for [branch], for example `++Fortnite+Release-37.00`. */
    fun fetchDiscoveryAccessToken(branch: String): String {
        val request = DiscoveryRequest(
            method = "GET",
            url = "$MCP_HOST/fortnite/api/discovery/accessToken/${encode(branch)}",
            headers = listOf("Authorization" to "bearer $accessToken"),
        )
        val body = send(request)
        return objectOf(body).get("token")?.takeIf { it.isJsonPrimitive }?.asString
            ?: throw DiscoveryFailure(
                "Fortnite sent no discovery token, so the live mode list was not read."
            )
    }

    /**
     * One discovery surface, panel by panel. [surface] is a name from [DiscoverySurface].
     */
    fun surface(surface: String, context: PlayerContext): List<SurfaceEntry> {
        val request = DiscoveryRequest(
            method = "POST",
            url = "${DISCOVERY_HOST}/api/v2/discovery/surface/$surface" +
                "?appId=Fortnite&stream=${encode(context.branch)}",
            headers = discoveryHeaders(),
            body = surfaceBody(context),
        )
        val panels = objectOf(send(request)).get("panels").array()
        val entries = mutableListOf<SurfaceEntry>()
        for (panel in panels) {
            val fields = panel.obj() ?: continue
            val panelName = fields.string("panelName").orEmpty()
            val displayName = fields.string("panelDisplayName").orEmpty()
            val results = fields.get("firstPage").obj()?.get("results").array()
            for (result in results) {
                val row = result.obj() ?: continue
                val code = row.string("linkCode") ?: continue
                entries.add(
                    SurfaceEntry(
                        panelName = panelName,
                        panelDisplayName = displayName,
                        code = code,
                        playersNow = row.number("globalCCU"),
                    ),
                )
            }
        }
        return entries
    }

    /**
     * Finds modes and islands by text. Epic's main modes that match come first, then the live
     * search results. [limit] caps the network results, because each one needs a link lookup.
     */
    fun search(query: String, page: Int = 0, limit: Int = 20): List<ModeResult> {
        // A link code is not words to search for: it goes straight to the links
        // call, which answers with its title, team size and link type.
        if (looksLikeCode(query)) return listOfNotNull(lookup(query))
        val request = DiscoveryRequest(
            method = "POST",
            url = "$SEARCH_HOST/api/island-search/v1/search?accountId=${encode(accountId)}",
            headers = jsonHeaders(),
            body = searchBody(query, page),
        )
        val results = objectOf(send(request)).get("results").array()

        // Keep the local order, but let a live record replace its local copy so the player count
        // and the sizes come from Epic.
        val merged = LinkedHashMap<String, ModeResult>()
        for (mode in searchLocal(query)) merged[mode.code] = mode
        var looked = 0
        for (result in results) {
            if (looked >= limit) break
            val row = result.obj() ?: continue
            val code = row.string("linkCode") ?: continue
            val playersNow = row.number("globalCCU")
            val mode = record(code, playersNow) ?: continue
            merged[code] = mode
            looked += 1
        }
        return merged.values.toList()
    }

    /**
     * One code to one result, with the live player count. `null` when Epic has no record.
     *
     * The player count comes from the link-entries call, which needs the discovery
     * token. With no token that call would go out with no auth and come back as a
     * bare failure, so nothing is sent and [DiscoverySignInException] carries the
     * one sentence for it.
     */
    fun lookup(code: String): ModeResult? {
        if (discoveryAccessToken.isBlank()) throw DiscoverySignInException(DiscoverySignInException.LOOKUP)
        return record(code, linkEntries(listOf(code))[code])
    }

    /**
     * One code's links record, and nothing else: the name, the team size and the
     * link type. Used when the player count already came from another reply, so
     * the link-entries call is not made again.
     */
    fun named(code: String): ModeResult? = record(code, null)

    /** The player count of each code, from the discovery link-entries call. */
    fun linkEntries(codes: List<String>): Map<String, Int?> {
        val request = DiscoveryRequest(
            method = "POST",
            url = "$DISCOVERY_HOST/api/v2/discovery/link-entries",
            headers = discoveryHeaders(),
            body = jsonObject("linkCodes" to jsonArray(codes.map(::jsonString))),
        )
        val root = objectOf(send(request))
        return codes.associateWith { code ->
            root.get(code)?.takeIf { it.isJsonObject }?.asJsonObject?.number("globalCCU")
        }
    }

    /** One link record from the links service, with [playersNow] when the caller knows it. */
    private fun record(code: String, playersNow: Int?): ModeResult? {
        val request = DiscoveryRequest(
            method = "GET",
            url = "$LINKS_HOST/links/api/fn/mnemonic/$code",
            headers = listOf("Authorization" to "bearer $accessToken"),
        )
        val response = transport.send(request)
        if (response.status == 404) return null
        if (response.status !in 200..299) throw DiscoveryHttpException(request, response)

        val root = objectOf(response.body)
        val metadata = root.get("metadata")?.takeIf { it.isJsonObject }?.asJsonObject
        val matchmakingV2 = metadata?.get("matchmakingV2")?.takeIf { it.isJsonObject }?.asJsonObject
        val matchmaking = metadata?.get("matchmaking")?.takeIf { it.isJsonObject }?.asJsonObject
        val fixed = EpicModes.byCode(code)

        // A mnemonic is a code, not a title, so a record with no title says
        // nothing rather than reading its own code out. The screen then says the
        // row has no name.
        val title = metadata?.string("title")?.trim()?.takeIf { it.isNotEmpty() }
            ?: metadata?.get("alt_title")?.takeIf { it.isJsonObject }?.asJsonObject?.string("en")
            ?: fixed?.name
            ?: ""

        return ModeResult(
            code = code,
            title = title,
            teamSize = matchmakingV2?.number("maxTeamSize")
                ?: matchmaking?.number("playersPerTeam")
                ?: fixed?.teamSize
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

    private fun fixedResult(mode: EpicMode) = ModeResult(
        code = mode.code,
        title = mode.name,
        teamSize = mode.teamSize,
        creator = "Epic",
    )

    private fun send(request: DiscoveryRequest): String {
        val response = transport.send(request)
        if (response.status !in 200..299) throw DiscoveryHttpException(request, response)
        return response.body
    }

    private fun discoveryHeaders() = listOf(
        "Authorization" to "bearer $accessToken",
        "X-Epic-Access-Token" to discoveryAccessToken,
        "Content-Type" to "application/json",
    )

    private fun jsonHeaders() = listOf(
        "Authorization" to "bearer $accessToken",
        "Content-Type" to "application/json",
    )

    private fun surfaceBody(context: PlayerContext): String = jsonObject(
        "playerId" to jsonString(context.playerId),
        "partyMemberIds" to jsonArray(context.partyMemberIds.map(::jsonString)),
        "accountLevel" to context.accountLevel.toString(),
        "battlepassLevel" to context.battlepassLevel.toString(),
        "locale" to jsonString(context.locale),
        "matchmakingRegion" to jsonString(context.matchmakingRegion),
        "platform" to jsonString(context.platform),
        "isCabined" to context.isCabined.toString(),
        "ratingAuthority" to jsonString(context.ratingAuthority),
        "rating" to jsonString(context.rating),
        "numLocalPlayers" to context.numLocalPlayers.toString(),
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

    private fun objectOf(body: String): JsonObject =
        JsonParser.parseString(body).obj() ?: JsonObject()

    private fun com.google.gson.JsonElement?.obj(): JsonObject? =
        if (this != null && isJsonObject) asJsonObject else null

    private fun com.google.gson.JsonElement?.array(): List<com.google.gson.JsonElement> =
        if (this != null && isJsonArray) asJsonArray.toList() else emptyList()

    private fun JsonObject.string(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    private fun JsonObject.number(name: String): Int? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt

    companion object {
        const val DISCOVERY_HOST = "https://fn-service-discovery-live-public.ogs.live.on.epicgames.com"
        const val SEARCH_HOST = "https://fngw-svc-gc-livefn.ol.epicgames.com"
        const val LINKS_HOST = "https://links-public-service-live.ol.epicgames.com"
        const val MCP_HOST = "https://fngw-mcp-gc-livefn.ol.epicgames.com"

        /** A branch seen in a public client dump. The app must pass the branch it runs on. */
        const val EXAMPLE_BRANCH = "++Fortnite+Release-37.00"

        /**
         * True for text that is a link code, not words: no spaces, and either a
         * `playlist_`/`experience_` name or the four-four-four shape of a Creative code.
         * A code goes straight to the links call instead of the search call.
         */
        fun looksLikeCode(query: String): Boolean {
            val text = query.trim()
            if (text.isEmpty() || text.any { it.isWhitespace() }) return false
            if (text.startsWith("playlist_") || text.startsWith("experience_")) return true
            return Regex("^[0-9A-Za-z]{4}-[0-9A-Za-z]{4}-[0-9A-Za-z]{4}$").matches(text)
        }
    }
}

/** The discovery surfaces the app needs. */
object DiscoverySurface {
    /** The Frontend page: what the player sees first. */
    const val FRONTEND = "CreativeDiscoverySurface_Frontend"

    /** The Browse page: every category. */
    const val BROWSE = "CreativeDiscoverySurface_Browse"
}

/** One link on one panel. */
data class SurfaceEntry(
    val panelName: String,
    val panelDisplayName: String,
    val code: String,
    val playersNow: Int?,
)

/** The player and party fields the surface call wants. */
data class PlayerContext(
    val playerId: String,
    val partyMemberIds: List<String> = listOf(playerId),
    val accountLevel: Int = 1,
    val battlepassLevel: Int = 1,
    val locale: String = "en",
    val matchmakingRegion: String = "NAE",
    val platform: String = "Android",
    val isCabined: Boolean = false,
    val ratingAuthority: String = "",
    val rating: String = "",
    val numLocalPlayers: Int = 1,
    val branch: String = ModeSearch.EXAMPLE_BRANCH,
)
