package com.fortnitecloud.endpoint

import com.fortnitecloud.endpoint.http.objectOrNull
import com.fortnitecloud.endpoint.http.stringOrNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Builds and reads the two matchmaking meta values.
 *
 * The member value is `Default:MatchmakingInfo_j`. It says which island the
 * member selected for the next launch. The stored value is JSON text with a
 * `MatchmakingInfo` wrapper. Inside it, `islandSelection.island` is also JSON
 * text with `LinkId` at its top. `islandSelection.timestamp` is Unix seconds and
 * `islandSelection.matchmakingId` is the id of this selection.
 *
 * The party value is `Default:PartyMatchmakingInfo_j`. It advertises the same
 * island for the whole party.
 *
 * Both values are JSON documents stored as a string, like every other `_j` meta
 * value. The PATCH body carries the JSON text, not a quoted plain string, so pass
 * the text from [memberInfo] and [partyInfo] straight to the party client.
 */
object MatchmakingMeta {

    /** The member meta key that holds the island selection. */
    const val MEMBER_KEY = "Default:MatchmakingInfo_j"

    /** The party meta key that advertises the island selection. */
    const val PARTY_KEY = "Default:PartyMatchmakingInfo_j"

    private val TIMESTAMP: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    /**
     * A fresh matchmaking id: 32 upper case hex characters.
     *
     * The game client makes a new id for every selection. The party service uses
     * it to tell one selection from the next, so never reuse one.
     */
    fun newMatchmakingId(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { byte ->
            (byte.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase()
        }
    }

    /** The timestamp text Epic uses in meta values, for example `2026-12-11T05:40:00.000Z`. */
    fun timestamp(instant: Instant): String = TIMESTAMP.format(instant)

    /** The Unix seconds timestamp the member record carries. */
    fun timestampSeconds(instant: Instant): Long = instant.epochSecond

    /**
     * The member value for [linkCode].
     *
     * The result is JSON text with the real `MatchmakingInfo` wrapper, ready to
     * send as one meta update value. The island is stored as JSON text, and the
     * timestamp (Unix seconds) and matchmaking id sit inside `islandSelection`.
     * When [existingValue] is present, every other field and setting in that real
     * record is kept.
     */
    fun memberInfo(
        linkCode: String,
        matchmakingId: String,
        timestampSeconds: Long,
        existingValue: String? = null,
    ): String {
        val hasExisting = !existingValue.isNullOrBlank()
        val existingRoot = storedJsonOf(existingValue)
        if (hasExisting && existingRoot == null) malformed()
        val existingInfo = existingRoot?.let { infoOf(it) }
        if (existingRoot != null && existingInfo == null) malformed()
        val outer = existingRoot?.deepCopy() ?: JsonObject()
        val copiedInfo = existingInfo?.deepCopy() ?: JsonObject()
        val selection = if (copiedInfo.has("islandSelection")) {
            copiedInfo.objectOrNull("islandSelection")?.deepCopy() ?: malformed()
        } else {
            JsonObject()
        }
        val island = if (selection.has("island")) {
            val raw = selection.get("island")
            val parsed = when {
                raw.isJsonObject -> raw.asJsonObject
                raw.isJsonPrimitive && raw.asJsonPrimitive.isString -> parseObject(raw.asString)
                else -> null
            } ?: malformed()
            parsed.deepCopy()
        } else {
            JsonObject()
        }
        val info = copiedInfo

        island.addProperty("LinkId", linkCode)
        selection.addProperty("island", island.toString())
        selection.addProperty("timestamp", timestampSeconds)
        selection.addProperty("matchmakingId", matchmakingId)
        if (!selection.has("bUsingGracefulUpgrade")) {
            selection.addProperty("bUsingGracefulUpgrade", true)
        }
        info.add("islandSelection", selection)
        // The old simplified shape put these at the top level. The real record
        // keeps both inside islandSelection.
        info.remove("matchmakingId")
        info.remove("timestamp")

        outer.add("MatchmakingInfo", info)
        // Also remove legacy top-level fields when an old record is the base.
        outer.remove("islandSelection")
        outer.remove("matchmakingId")
        outer.remove("timestamp")
        return outer.toString()
    }

    /**
     * The party value for [linkCode].
     *
     * The shape is the default party matchmaking record, with the link code
     * filled in.
     */
    fun partyInfo(linkCode: String): String = JsonObject().apply {
        add(
            "PartyMatchmakingInfo",
            JsonObject().apply {
                addProperty("buildId", -1)
                addProperty("hotfixVersion", -1)
                addProperty("regionId", "")
                addProperty("playlistName", "None")
                addProperty("playlistRevision", 0)
                addProperty("tournamentId", "")
                addProperty("eventWindowId", "")
                addProperty("linkCode", linkCode)
            },
        )
    }.toString()

    /**
     * True when [storedValue] is a JSON object with a `MatchmakingInfo` object,
     * or the older shape with a top-level `islandSelection` object.
     */
    fun hasValidShape(storedValue: String?): Boolean {
        if (storedValue.isNullOrBlank()) return false
        val root = storedJsonOf(storedValue) ?: return false
        val info = when {
            root.has("MatchmakingInfo") -> root.objectOrNull("MatchmakingInfo") ?: return false
            root.has("islandSelection") -> root
            else -> return false
        }
        val selection = if (info.has("islandSelection")) {
            info.objectOrNull("islandSelection") ?: return false
        } else {
            null
        }
        if (selection != null && selection.has("island")) {
            val raw = selection.get("island")
            val island = when {
                raw.isJsonObject -> raw.asJsonObject
                raw.isJsonPrimitive && raw.asJsonPrimitive.isString -> parseObject(raw.asString)
                else -> null
            } ?: return false
            if (!island.isJsonObject) return false
        }
        return true
    }

    /** The island link in a stored member value, or null when there is none. */
    fun linkIdOf(storedValue: String?): String? {
        val island = islandOf(storedValue) ?: return null
        return island.stringOrNull("LinkId")
    }

    /**
     * The `timestamp` in a stored member value as epoch milliseconds, or null.
     *
     * The live switch adds one second to this value, so the client keeps our
     * link instead of its own. The real record stores Unix seconds; the old
     * ISO text and millisecond numbers are still read for older records.
     */
    fun timestampMillisOf(storedValue: String?): Long? {
        val selection = infoOf(storedValue)?.objectOrNull("islandSelection") ?: return null
        val element = selection.get("timestamp") ?: return null
        if (!element.isJsonPrimitive) return null
        val primitive = element.asJsonPrimitive
        if (primitive.isNumber) {
            val whole = wholeLongOrNull(primitive) ?: return null
            return secondsToMillis(whole)
        }
        if (primitive.isString) {
            val text = primitive.asString.trim()
            if (text.isEmpty()) return null
            val number = text.toLongOrNull()
            if (number != null) return secondsToMillis(number)
            return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
        }
        return null
    }

    /** The match session id in a stored member value, or null when there is none. */
    fun sessionIdOf(storedValue: String?): String? {
        val info = infoOf(storedValue) ?: return null
        val island = islandObjectOf(info) ?: return null
        val session = island.objectOrNull("Session")
            ?: info.objectOrNull("islandSelection")?.objectOrNull("Session")
            ?: return null
        return session.stringOrNull("iD") ?: session.stringOrNull("sessionId")
    }

    private fun islandOf(storedValue: String?): JsonObject? =
        infoOf(storedValue)?.let { islandObjectOf(it) }

    private fun islandObjectOf(info: JsonObject): JsonObject? {
        val selection = info.objectOrNull("islandSelection") ?: return null
        val raw = selection.get("island") ?: return null
        if (raw.isJsonObject) return raw.asJsonObject
        if (raw.isJsonPrimitive && raw.asJsonPrimitive.isString) {
            return parseObject(raw.asString)
        }
        return null
    }

    private fun infoOf(root: JsonObject): JsonObject? =
        root.objectOrNull("MatchmakingInfo")
            ?: root.takeIf { it.has("islandSelection") }

    private fun infoOf(storedValue: String?): JsonObject? {
        val root = storedJsonOf(storedValue) ?: return null
        return infoOf(root)
    }

    private fun storedJsonOf(storedValue: String?): JsonObject? {
        if (storedValue.isNullOrBlank()) return null
        return parseObject(storedValue)
    }

    private fun parseObject(text: String): JsonObject? =
        runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()

    private fun wholeLongOrNull(primitive: JsonPrimitive): Long? =
        runCatching { primitive.asBigDecimal.longValueExact() }.getOrNull()

    private fun secondsToMillis(value: Long): Long? =
        if (value > 100_000_000_000L) value
        else runCatching { Math.multiplyExact(value, 1_000L) }.getOrNull()

    private fun malformed(): Nothing =
        throw IllegalArgumentException("The member matchmaking meta is malformed.")
}
