package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.Json
import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import com.fortnitecloudsync.eosparties.PartyState
import java.util.Locale

/**
 * The mode he last picked, kept so the mode shortcut can send it again.
 *
 * [code] is the link code the reply gave for the row he picked, and [name] is the
 * name that reply gave it. Neither comes from a list inside the app: a fresh
 * install holds no code, and the shortcut then says so and sends nothing.
 */
data class UsualMode(
    val code: String = "",
    val name: String = "",
    val teamKey: String = "solo",
    val fill: Boolean = false
) {
    val team: TeamSize get() = TeamSize.byKey(teamKey) ?: TeamSize.SOLO
    val modeName: String get() = name
    val teamWord: String get() = team.key
}

/**
 * The one spoken line every screen starts with.
 *
 * It is built from the live party record: the mode name, the team size, the fill
 * setting, the party size and whether he leads. Anything the record does not say
 * names only what the live party holds, so a saved value is never said as a live one and the line is never longer than
 * one sentence pair.
 */
object PartyStatusLine {

    private val playlistKeys = listOf(
        "Default:PlaylistName_s",
        "PlaylistName_s",
        "urn:epic:cfg:playlist_s",
        "Default:Playlist_s",
        "Playlist_s"
    )

    // The one key his party carries, proved live on 2026-12-12: Fill / NoFill.
    // No other fill key is read, so the line never repeats a key the game ignores.
    private val fillKeys = listOf("Default:PreferredPrivacy_s")

    // The member matchmaking record that carries the live playlist code.
    private val matchmakingKeys = listOf(
        "Default:MatchmakingData2_j",
        "Default:MatchmakingData1_j"
    )

    /** The line for a party state, or for no party. */
    fun text(
        state: PartyState?,
        selfAccountId: String,
        usual: UsualMode,
        wording: Wording = Wording.SHORT
    ): String {
        val party = state?.party
        if (party == null || party.id.isBlank()) return noParty(usual, wording)

        val code = playlistCode(party, selfAccountId)
        val named = code?.let { describe(it) }
        // One account is one player. A member record that comes twice never makes
        // the party look bigger than it is.
        val size = partySize(party)
        // The mode comes from the party's playlist and from nowhere else. A party
        // that names no known playlist says so, instead of a remembered mode.
        // A party record with no member record says no size, so it also says no
        // team size: the size it would take one from was never read.
        val teamWord = named?.second ?: if (named != null && size != null) teamFromSize(size) else ""
        // Fill comes from the live party and from nowhere else. A party that does
        // not say is said as not known, never as a saved value.
        val fill = fillSetting(party, selfAccountId)
        // A record that names no leader is said as not known. It is never spoken as
        // "you are not the leader", which is a fact the record did not give.
        val leader = when {
            party.leaderId.isBlank() -> "The party leader is not known."
            party.leaderId == selfAccountId -> "You are the leader."
            else -> "You are not the leader."
        }

        val mode = modeLabel(named?.first, teamWord)
        return when (wording) {
            Wording.SHORT ->
                "$mode ${fillSentence(fill)}. ${partyWord(size)}. $leader"
            Wording.FRIENDLY ->
                "You are in a party. $mode ${fillSentence(fill)}. " +
                    "${partyWord(size)}. $leader"
        }
    }

    /**
     * The line when there is no party. No mode is said, because the party is the
     * only place a mode comes from.
     *
     * The friendly wording says the same fact in its own words, so the "Friendly
     * lines" setting changes what he hears here too.
     */
    fun noParty(usual: UsualMode, wording: Wording = Wording.SHORT): String = when (wording) {
        Wording.SHORT -> "Mode, not in a party."
        Wording.FRIENDLY -> "You are not in a party. Join one and I will say the mode."
    }

    /** `Mode, Zero Build Solos.` A party that names no known playlist says so. */
    fun modeLabel(modeName: String?, teamWord: String?): String {
        val team = teamPlural(teamWord)
        return when {
            modeName.isNullOrBlank() -> "Mode, not known from the party."
            team.isNullOrBlank() -> "Mode, $modeName."
            else -> "Mode, $modeName $team."
        }
    }

    /** `solo` -> `Solos`, for the plain label the screen says. */
    fun teamPlural(teamKey: String?): String? = when (teamKey.orEmpty().lowercase(Locale.US)) {
        "solo" -> "Solos"
        "duo" -> "Duos"
        "trio" -> "Trios"
        "squad" -> "Squads"
        else -> null
    }

    /**
     * The party size, counting each account once, or null when the record names no
     * player at all.
     *
     * The members list and the ids list are both read, because a record may hold a
     * player in one and not the other. The union is distinct, so the count is never
     * larger than the number of real players.
     *
     * A party with an id and no member record is not a party of one: nobody was
     * read. It used to be counted as 1, which said a size the reply never gave.
     */
    fun partySize(party: PartyInfo): Int? {
        val accounts = (party.memberIds + party.members.map { it.accountId })
            .filter { it.isNotBlank() }
            .distinct()
        return accounts.size.takeIf { it > 0 }
    }

    /**
     * The playlist code the party record carries, if it carries one.
     *
     * The party's own meta is read first. After that, every member record is read,
     * because the game may keep the playlist on the member who set the mode rather
     * than on the party. Only a value that all the records that name one agree on
     * is used: two records that disagree are said as not known, never guessed.
     */
    fun playlistCode(party: PartyInfo, selfAccountId: String): String? {
        value(party.meta, playlistKeys)?.let { return it }
        agreed(party.members.map { value(it.meta, playlistKeys) })?.let { return it }
        // The live party record carries the mode in the member's matchmaking
        // record, proved live on 2026-12-15: `Default:MatchmakingData2_j` holds
        // `islandSelection.island`, a JSON string whose `LinkId` is the playlist
        // code (a live Battle Royale Zero Build solo code). The island is read as
        // JSON text inside JSON text, so each layer is parsed before the next.
        return agreed(party.members.map { nestedPlaylist(it.meta) })
    }

    /** The playlist code inside one member's matchmaking record, or null. */
    private fun nestedPlaylist(meta: Map<String, Any?>): String? {
        for (key in matchmakingKeys) {
            val outer = objectOf(meta[key]) ?: continue
            val data = objectOf(outer["MatchmakingData2"])
                ?: objectOf(outer["MatchmakingData1"])
                ?: continue
            val selection = objectOf(data["islandSelection"]) ?: continue
            val island = objectOf(selection["island"]) ?: continue
            val link = Json.text(island["LinkId"])?.trim().orEmpty()
            if (link.isNotEmpty() && !link.startsWith("experience_")) return link
        }
        return null
    }

    /** A meta value that is a JSON object, or a string holding one. */
    private fun objectOf(raw: Any?): Map<String, Any?>? {
        val parsed = when (raw) {
            is String -> runCatching { Json.parse(raw) }.getOrNull()
            else -> raw
        }
        return Json.mapOrNull(parsed)
    }

    /**
     * The fill setting the party record carries, if it carries one.
     *
     * Same rule as the playlist: the party's own meta first, then the one value
     * every member record that names one agrees on. A disagreement, or no record
     * that names fill, is null, so the line says `Fill not known`.
     */
    fun fillSetting(party: PartyInfo, selfAccountId: String): Boolean? {
        value(party.meta, fillKeys)?.let { return fillWord(it) }
        party.members
            .mapNotNull { value(it.meta, fillKeys) }
            .map { fillWord(it) }
            .distinct()
            .singleOrNull()
            ?.let { return it }
        // The same matchmaking record names Fill as `SquadFill` (Fill or NoFill)
        // inside the island's MatchmakingSettingsV2, proved live on 2026-12-15.
        return party.members
            .mapNotNull { nestedFill(it.meta) }
            .distinct()
            .singleOrNull()
    }

    /** The Fill value inside one member's matchmaking info, or null. */
    private fun nestedFill(meta: Map<String, Any?>): Boolean? {
        val outer = objectOf(meta["Default:MatchmakingInfo_j"]) ?: return null
        val info = objectOf(outer["MatchmakingInfo"]) ?: return null
        val selection = objectOf(info["islandSelection"]) ?: return null
        val island = objectOf(selection["island"]) ?: return null
        val settings = objectOf(island["MatchmakingSettingsV2"]) ?: return null
        val raw = Json.text(settings["/Fortnite.com/Matchmaking:SquadFill"])?.trim().orEmpty()
        return fillWord(raw)
    }

    private fun fillWord(raw: String): Boolean? = when (raw.trim().lowercase()) {
        "fill", "true", "on", "yes" -> true
        "nofill", "no fill", "false", "off", "no" -> false
        else -> null
    }

    /** The one value every record that names one agrees on, or null. */
    private fun agreed(values: List<String?>): String? = values
        .filterNotNull()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .singleOrNull()

    /**
     * A mode name from a link code, or null when the app holds no name for it.
     *
     * The only name the app may say is one the live links read gave, so
     * [ModeNames] keeps each code with its own name. A code no read named is
     * unknown, and the party line then says the mode is not known.
     */
    fun describe(code: String): Pair<String, String?>? {
        val name = ModeNames.title(code) ?: return null
        // The code no longer carries the team size, so the party size gives it.
        return name to null
    }

    /** The spoken team size for a party of [size] players. */
    fun teamFromSize(size: Int): String = when {
        size <= 1 -> "solo"
        size == 2 -> "duo"
        size == 3 -> "trio"
        else -> "squad"
    }

    /** `Fill on`, `No fill`, or `Fill not known` when the party did not say. */
    private fun fillSentence(fill: Boolean?): String = when (fill) {
        true -> "Fill on"
        false -> "No fill"
        null -> "Fill not known"
    }

    /** `2` -> `Party of two`; a larger party keeps its number; null says so. */
    private fun partyWord(size: Int?): String = when (size) {
        null -> "The party size is not known"
        1 -> "Party of one"
        2 -> "Party of two"
        3 -> "Party of three"
        4 -> "Party of four"
        else -> "Party of $size players"
    }

    private fun value(meta: Map<String, Any?>, keys: List<String>): String? {
        for (key in keys) {
            val item = meta[key] ?: continue
            when (item) {
                is String -> if (item.isNotBlank()) return item
                is Boolean -> return if (item) "true" else "false"
                is Number -> return item.toString()
            }
        }
        return null
    }

    /** "Xbox", "PC" or "Unknown platform", from the member's game connection. */
    fun platform(member: PartyMember): String {
        for (connection in member.connections) {
            val named = value(
                connection.meta,
                listOf("urn:epic:conn:platform_s", "platform", "Platform_s")
            )
            platformName(named)?.let { return it }
            platformName(connection.id)?.let { return it }
        }
        return value(
            member.meta,
            listOf("urn:epic:member:platform_s", "platform", "Platform_s")
        )?.let { platformName(it) ?: it } ?: "Unknown platform"
    }

    private fun platformName(raw: String?): String? {
        val text = raw.orEmpty().uppercase()
        return when {
            "XSX" in text || "XBOX" in text -> "Xbox"
            "PS5" in text -> "PlayStation 5"
            "PS4" in text -> "PlayStation 4"
            "SWT" in text || "SWITCH" in text -> "Switch"
            "AND" in text || "ANDROID" in text -> "Android"
            "IOS" in text || "IPHONE" in text -> "iPhone"
            "WIN" in text || "PC" in text || "WINDOWS" in text -> "PC"
            else -> null
        }
    }
}
