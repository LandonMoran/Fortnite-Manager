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
    /** Null when the user never saved a fill, so a solo change does not guess one. */
    val fill: Boolean? = null
) {
    val team: TeamSize get() = TeamSize.byKey(teamKey) ?: TeamSize.SOLO
    val modeName: String get() = name
    val teamWord: String get() = team.key
}

/**
 * The team size a successful change accepted for one party and playlist code.
 *
 * A code with no team suffix (such as `experience_br`) cannot name the team by
 * itself, and a one-player party after a switch to Duo is not Solo. The accepted
 * team is kept for that party and code until another change replaces it.
 */
object PartyTeamMemory {
    private data class Accepted(val partyId: String, val code: String?, val teamKey: String)

    @Volatile
    private var last: Accepted? = null

    fun remember(partyId: String, code: String?, teamKey: String) {
        val id = partyId.trim()
        val key = teamKey.trim().lowercase(Locale.US)
        if (id.isEmpty() || key.isEmpty()) return
        last = Accepted(id, code?.trim()?.lowercase(Locale.US), key)
    }

    fun teamFor(partyId: String, code: String?): String? {
        val entry = last ?: return null
        if (entry.partyId != partyId.trim()) return null
        if (entry.code != code?.trim()?.lowercase(Locale.US)) return null
        return entry.teamKey
    }

    fun clear() {
        last = null
    }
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

    // The member matchmaking records that can carry an island selection, with
    // the wrapper names each record uses. The newest real selection across all
    // three wins; no one key has a fixed priority.
    private val matchmakingKeys = linkedMapOf(
        "Default:MatchmakingInfo_j" to listOf("MatchmakingInfo"),
        "Default:MatchmakingData1_j" to listOf("MatchmakingData1", "MatchmakingData2"),
        "Default:MatchmakingData2_j" to listOf("MatchmakingData2", "MatchmakingData1")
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
        // Never guess the team from the party size: a code with no team suffix
        // takes the team from the accepted change or the party's own TeamSize field.
        val teamWord = teamFor(party, code).orEmpty()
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
        "stack", "sixstack" -> "Six Stack"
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
        // records, proved live on 2026-12-15: `Default:MatchmakingData1_j`,
        // `Default:MatchmakingData2_j` and `Default:MatchmakingInfo_j` each
        // hold `islandSelection.island`, a JSON string whose `LinkId` is the
        // playlist code. The island is read as JSON text inside JSON text, so
        // each layer is parsed before the next.
        return agreed(party.members.map { nestedPlaylist(it.meta) })
    }

    /** The real game-level codes that name a whole game when no playlist code is given. */
    private fun isGameCode(code: String): Boolean =
        BattleRoyale.games.any { it.first.equals(code, ignoreCase = true) }

    /**
     * The newest real island selection in one member's matchmaking records.
     *
     * All three keys are read together. A real selection is a LinkId that is
     * not blank, and either a specific playlist code or one of the real
     * game-level codes (`experience_br`, `experience_reload`, `experience_blitz`).
     * Other `experience_` codes are skipped. A specific playlist code wins when
     * any record names one; a game-level code is used only when no specific
     * code is named. When the records name one code, that code is used. When
     * they name different codes, the one with the newest timestamp wins only
     * when it is a single clear winner; a tie, a conflict where a record has no
     * timestamp, or no timestamp at all is not guessed, so null is returned.
     */
    private fun nestedPlaylist(meta: Map<String, Any?>): String? {
        val choices = mutableListOf<IslandChoice>()
        for ((key, containers) in matchmakingKeys) {
            val outer = objectOf(meta[key]) ?: continue
            val selection = selectionOf(outer, containers) ?: continue
            val island = objectOf(selection["island"]) ?: continue
            val link = Json.text(island["LinkId"])?.trim().orEmpty()
            if (link.isEmpty()) continue
            if (link.startsWith("experience_", ignoreCase = true) && !isGameCode(link)) continue
            val timestamp = timestampOf(selection["timestamp"]) ?: timestampOf(island["timestamp"])
            choices += IslandChoice(link, timestamp)
        }
        if (choices.isEmpty()) return null
        val specific = choices.filterNot { isGameCode(it.code) }
        val pool = if (specific.isNotEmpty()) specific else choices
        val codes = pool.map { it.code.lowercase(Locale.US) }.distinct()
        if (codes.size == 1) return pool.first().code
        // Different codes: a missing timestamp means the newest cannot be known.
        if (pool.any { it.timestamp == null }) return null
        val newest = pool.mapNotNull { it.timestamp }.maxOrNull() ?: return null
        val top = pool.filter { it.timestamp == newest }
        if (top.map { it.code.lowercase(Locale.US) }.distinct().size != 1) return null
        return top.first().code
    }

    /** The island selection inside one matchmaking record, trying its wrappers. */
    private fun selectionOf(outer: Map<String, Any?>, containers: List<String>): Map<String, Any?>? {
        for (name in containers) {
            val container = objectOf(outer[name]) ?: continue
            objectOf(container["islandSelection"])?.let { return it }
        }
        return objectOf(outer["islandSelection"])
    }

    /** A timestamp in seconds, from a number or a numeric string. */
    private fun timestampOf(raw: Any?): Long? = when (raw) {
        is Number -> raw.toLong()
        is String -> raw.trim().toLongOrNull() ?: raw.trim().toDoubleOrNull()?.toLong()
        else -> null
    }

    private data class IslandChoice(val code: String, val timestamp: Long?)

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
        // An invalid party value falls through to the member records.
        value(party.meta, fillKeys)?.let { raw -> fillWord(raw)?.let { return it } }
        // Only recognizable Fill values count. An invalid value next to a valid
        // one never hides it, and an invalid value alone falls through to nested.
        val direct = party.members
            .mapNotNull { value(it.meta, fillKeys) }
            .mapNotNull { fillWord(it) }
        if (direct.isNotEmpty()) {
            // When the member records name Fill, their agreement is the answer.
            // A disagreement stays unknown and never falls through to the nested
            // matchmaking record, which could hide it.
            return direct.distinct().singleOrNull()
        }
        // The same matchmaking record names Fill as `SquadFill` (Fill or NoFill)
        // inside the island's MatchmakingSettingsV2, proved live on 2026-12-15.
        return party.members
            .mapNotNull { nestedFill(it.meta) }
            .distinct()
            .singleOrNull()
    }

    /** The Fill value inside one member's matchmaking info, or null. */
    private fun nestedFill(meta: Map<String, Any?>): Boolean? {
        val choices = mutableListOf<Boolean>()
        for ((key, containers) in matchmakingKeys) {
            val outer = objectOf(meta[key]) ?: continue
            val selection = selectionOf(outer, containers) ?: continue
            val island = objectOf(selection["island"]) ?: continue
            val settings = objectOf(island["MatchmakingSettingsV2"]) ?: continue
            val raw = Json.text(settings["/Fortnite.com/Matchmaking:SquadFill"])?.trim().orEmpty()
            fillWord(raw)?.let { choices += it }
        }
        return choices.distinct().singleOrNull()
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

    /**
     * The team size for a party: the code suffix, then the team a successful
     * change accepted, then the party's own TeamSize field. Null when none names one.
     */
    fun teamFor(party: PartyInfo, code: String?): String? {
        teamFromCode(code)?.let { return it }
        // The live party TeamSize field wins over the accepted change kept in
        // memory: a later in-game team change must be read, not hidden by a stale
        // remembered team. The memory is updated to the live team as well.
        teamFromPartyField(party)?.let { live ->
            PartyTeamMemory.remember(party.id, code, live)
            return live
        }
        // The memory is only a fallback when the live party names no team field.
        PartyTeamMemory.teamFor(party.id, code)?.let { return it }
        return null
    }

    /** The TeamSize field inside the party's own matchmaking record, when it names one. */
    fun teamFromPartyField(party: PartyInfo): String? =
        party.members.mapNotNull { nestedTeam(it.meta) }.distinct().singleOrNull()

    private fun nestedTeam(meta: Map<String, Any?>): String? {
        val choices = mutableListOf<String>()
        for ((key, containers) in matchmakingKeys) {
            val outer = objectOf(meta[key]) ?: continue
            val selection = selectionOf(outer, containers) ?: continue
            val island = objectOf(selection["island"]) ?: continue
            val settings = objectOf(island["MatchmakingSettingsV2"])
                ?: objectOf(island["MatchmakingSettingsV1"])
                ?: continue
            val raw = Json.text(settings["/Fortnite.com/BattleRoyale/Matchmaking:TeamSize"])
                ?.trim().orEmpty()
            teamFieldWord(raw)?.let { choices += it }
        }
        return choices.distinct().singleOrNull()
    }

    private fun teamFieldWord(raw: String): String? = when (raw.lowercase(Locale.US)) {
        "solo", "solos" -> "solo"
        "duo", "duos" -> "duo"
        "trio", "trios" -> "trio"
        "squad", "squads" -> "squad"
        "sixstack", "six stack", "stack" -> "stack"
        else -> null
    }

    /** The team size a link code ends with: `solo`, `duo`, `trio`, `squad` or `stack`. */
    fun teamFromCode(code: String?): String? {
        val lower = code?.trim()?.lowercase(Locale.US).orEmpty()
        if (lower.isEmpty()) return null
        return when {
            lower.endsWith("sixstack") || lower.endsWith("stack") -> "stack"
            lower.endsWith("solo") -> "solo"
            lower.endsWith("duos") || lower.endsWith("duo") -> "duo"
            lower.endsWith("trios") || lower.endsWith("trio") -> "trio"
            lower.endsWith("squads") || lower.endsWith("squad") -> "squad"
            else -> null
        }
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
