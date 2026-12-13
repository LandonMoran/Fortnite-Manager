package com.fortnitecloudsync.data

import com.fortnitecloudsync.eosparties.PartyInfo
import com.fortnitecloudsync.eosparties.PartyMember
import com.fortnitecloudsync.eosparties.PartyState
import java.util.Locale

/**
 * The mode he last picked, kept so the status line still has a mode when the party
 * record does not say one (no party, or a party that has not named a playlist yet).
 */
data class UsualMode(
    val modeKey: String = "zero-build",
    val teamKey: String = "solo",
    val fill: Boolean = false
) {
    val mode: GameMode get() = ModeCatalog.byKey(modeKey) ?: ModeCatalog.byKey("zero-build")!!
    val team: TeamSize get() = TeamSize.byKey(teamKey) ?: TeamSize.SOLO
    val modeName: String get() = mode.name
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
        val size = party.members.size.takeIf { it > 0 }
            ?: party.memberIds.size.takeIf { it > 0 }
            ?: 1
        // The mode comes from the party's playlist and from nowhere else. A party
        // that names no known playlist says so, instead of a remembered mode.
        val teamWord = named?.second ?: if (named != null) teamFromSize(size) else ""
        // Fill comes from the live party and from nowhere else. A party that does
        // not say is said as not known, never as a saved value.
        val fill = fillSetting(party, selfAccountId)
        val leader = if (party.leaderId.isNotBlank() && party.leaderId == selfAccountId) {
            "You are the leader."
        } else {
            "You are not the leader."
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
     */
    fun noParty(usual: UsualMode, wording: Wording = Wording.SHORT): String =
        "Mode, not in a party."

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

    /** The playlist code the party record carries, if it carries one. */
    fun playlistCode(party: PartyInfo, selfAccountId: String): String? {
        value(party.meta, playlistKeys)?.let { return it }
        party.members.firstOrNull { it.accountId == selfAccountId }
            ?.let { member -> value(member.meta, playlistKeys)?.let { return it } }
        return null
    }

    /** The fill setting the party record carries, if it carries one. */
    fun fillSetting(party: PartyInfo, selfAccountId: String): Boolean? {
        val raw = value(party.meta, fillKeys)
            ?: party.members.firstOrNull { it.accountId == selfAccountId }?.let { value(it.meta, fillKeys) }
            ?: return null
        return when (raw.trim().lowercase()) {
            "fill", "true", "on", "yes" -> true
            "nofill", "no fill", "false", "off", "no" -> false
            else -> null
        }
    }

    /**
     * A mode name and team size from a link code. A code that covers every team
     * size (Battle Royale) names only the mode, and the team comes from the party.
     */
    fun describe(code: String): Pair<String, String?>? {
        // Battle Royale has one code for every team size, so its team comes from
        // the party, not from the code.
        if (code == "experience_br") return "Battle Royale" to null
        for (mode in ModeCatalog.modes) {
            for (team in mode.teams) {
                if (mode.codeFor(team) == code) return mode.name to team.key
            }
        }
        return null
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

    /** `2` -> `Party of two`; a larger party keeps its number. */
    private fun partyWord(size: Int): String = when (size) {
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
