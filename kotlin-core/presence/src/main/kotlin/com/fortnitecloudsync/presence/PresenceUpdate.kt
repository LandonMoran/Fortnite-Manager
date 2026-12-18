package com.fortnitecloudsync.presence

import com.fortnitecloudsync.eosparties.Json

/**
 * One presence record, reduced to what the app speaks: whose it is, how many
 * players are left, what the player is doing, and whether the Fortnite namespace
 * was in it at all.
 *
 * [playersLeft] is null when the record has no players-alive prop. That is not an
 * error: a player in the lobby, in the menu, or at the end of a match has no
 * number. The app then says nothing about players left, and it never falls back to
 * a party size or a total player count.
 *
 * [playlist] and [inZone] come from the same props, and the countdown uses them:
 * the playlist names the mode, and the zone says whether a match is running.
 */
data class PresenceRecord(
    val accountId: String,
    val playersLeft: Int?,
    val richPresence: String?,
    val namespaceMatched: Boolean,
    /** `GamePlaylistName`, such as `Playlist_RopeSmileSolo`. It names the mode. */
    val playlist: String? = null,
    /** `IsInZone`: true in a match, false in the lobby or the menu. */
    val inZone: Boolean? = null
) {
    /** The mode this playlist names, or [MatchMode.UNKNOWN]. */
    val mode: MatchMode get() = MatchModes.fromPlaylist(playlist)

    val inMatch: Boolean get() = MatchPresence.inMatch(richPresence, inZone)

    val inLobby: Boolean get() = MatchPresence.isLobby(richPresence, inZone)
}

/**
 * Reads the presence record and the typed props inside it.
 *
 * The proven answer, from a Reload Solo match at 00:50:
 *
 * ```json
 * [{"circle":"self","presences":[{"accountId":"...","perNs":[
 *    {"ns":"62a9473a2dca46b29ccf17577fcf42d7","props":{
 *      "Event_PlayersAlive":"s49",
 *      "RichPresence":"sAthenaGameWithPlayers",
 *      "GamePlaylistName":"sPlaylist_RopeSmileSolo",
 *      "IsInZone":"btrue",
 *      "EOS_Platform":"XBL"}}]}]},
 *  {"circle":"friends","presences":[...]}]
 * ```
 *
 * A prop value is a typed string: `s` text, `i` int, `b` bool, `m` map. The first
 * character is the type prefix and is stripped before the value is used. The
 * console client is the Xbox client, and it publishes `Event_PlayersAlive` too, so
 * the prop is not PC-only.
 */
object PresenceUpdate {

    /**
     * One entry of a `presences` array. The Fortnite namespace is the only one
     * read, because an Epic account can be online in another game.
     */
    fun parsePresence(
        presence: Map<String, Any?>,
        deploymentId: String = EpicPresence.FORTNITE_DEPLOYMENT_ID
    ): PresenceRecord {
        val accountId = Json.text(presence["accountId"]).orEmpty()
        val entries = if (presence.containsKey("perNs")) {
            Json.listOrNull(presence["perNs"])
                ?: return PresenceRecord(accountId, null, null, namespaceMatched = false)
        } else {
            emptyList()
        }
        for (entry in entries) {
            val item = Json.mapOrNull(entry)
                ?: return PresenceRecord(accountId, null, null, namespaceMatched = false)
            if (Json.text(item["ns"]) != deploymentId) continue
            val props = if (item.containsKey("props")) {
                Json.mapOrNull(item["props"])
                    ?: return PresenceRecord(accountId, null, null, namespaceMatched = false)
            } else {
                emptyMap()
            }
            return PresenceRecord(
                accountId = accountId,
                playersLeft = playersAlive(props),
                richPresence = typedText(props[EpicPresence.PROP_RICH_PRESENCE]),
                namespaceMatched = true,
                playlist = typedText(props[EpicPresence.PROP_PLAYLIST]),
                inZone = typedBool(props[EpicPresence.PROP_IN_ZONE])
            )
        }
        return PresenceRecord(accountId, null, null, namespaceMatched = false)
    }

    /**
     * The number of players left in the props map, or null.
     *
     * `Event_PlayersAlive` is the EOS name and `Event_PlayersAlive_s` is the older
     * one. Nothing else in the map is a players-left count: `Event_PartySize`,
     * `Event_PartyMaxSize` and `Event_PartiesAlive` mean other things, so they are
     * not read here.
     */
    fun playersAlive(props: Map<String, Any?>): Int? {
        val value = props[EpicPresence.PROP_PLAYERS_ALIVE]
            ?: props[EpicPresence.PROP_PLAYERS_ALIVE_LEGACY]
            ?: return null
        return typedInt(value)
    }

    /** A typed int: `i49`, `s49` or a plain `49`. Anything else is not a number. */
    fun typedInt(value: Any?): Int? {
        val text = typedValue(value) ?: return null
        val number = text.trim().toLongOrNull() ?: return null
        if (number < 0L || number > Int.MAX_VALUE) return null
        return number.toInt()
    }

    /** A typed string: `sAthenaGameWithPlayers` gives `AthenaGameWithPlayers`. */
    fun typedText(value: Any?): String? {
        val text = typedValue(value)?.trim().orEmpty()
        return text.ifBlank { null }
    }

    /** A typed bool: `btrue` is true, `bfalse` is false, anything else is null. */
    fun typedBool(value: Any?): Boolean? {
        val text = typedValue(value)?.trim().orEmpty()
        return when (text.lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }
    }

    /**
     * The value with its type prefix removed. Only a known typed prefix is
     * stripped: `btrue`/`bfalse`, `i` and `s` before a number or a non-lowercase
     * character, and `m{`/`m[` for a map or list (which gives null). Every other
     * string is a plain value and is returned as it is, even when it starts with
     * `s`, `i`, `b`, `m`, `{` or `[`.
     */
    fun typedValue(value: Any?): String? {
        return when (value) {
            is Number -> value.toLong().toString()
            is Boolean -> if (value) "true" else "false"
            is String -> {
                val text = value.trim()
                if (text.isEmpty()) return null
                when {
                    text.equals("btrue", ignoreCase = true) ||
                        text.equals("bfalse", ignoreCase = true) -> text.substring(1)
                    text.length > 1 && text[0] == 'i' && text.substring(1).toLongOrNull() != null ->
                        text.substring(1)
                    text.length > 1 && text[0] == 's' && !text[1].isLowerCase() ->
                        text.substring(1)
                    text.startsWith("m{") || text.startsWith("m[") -> null
                    else -> text
                }
            }
            else -> null
        }
    }
}

/**
 * The one sentence about players left, and nothing when there is no number.
 *
 * TalkBack reads the screen text, so this string is both the visible text and the
 * content description. `1 player left` is the only irregular plural; every other
 * count is `N players left`.
 */
object PlayersLeftSpeech {

    fun line(playersLeft: Int?): String? {
        val count = playersLeft ?: return null
        if (count < 0) return null
        return if (count == 1) "1 player left" else "$count players left"
    }
}
