package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BattleRoyaleLinks
import com.fortnitecloud.discovery.BrPlaylist
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The two play types Fortnite shows under each game: Build and Zero Build.
 *
 * Ranked is not a play type of its own and not a row: it is one switch for the
 * whole mode, above the team sizes, and it changes the code a team row sends.
 */
enum class BattleRoyaleMode(val label: String) {
    BUILD("Build"),
    ZERO_BUILD("Zero Build")
}

/**
 * One team row: a game, a play type and a team size, with the code that starts
 * it. A Reload row also names the live map, and when the mode's Ranked switch is
 * on the row sends the ranked code for the same mode and team size.
 */
data class BattleRoyalePair internal constructor(
    val mode: BattleRoyaleMode,
    val team: TeamSize,
    val code: String,
    /** The whole mode name, for example `Reload, Squid Grounds, Zero Build, Squad, Ranked`. */
    val title: String = "",
    /** The game's key: `experience_br`, `experience_reload` or `experience_blitz`. */
    val game: String = "",
    /** Reload's live map name; empty for Battle Royale and Blitz Royale. */
    val map: String = "",
    /** True when this row sends a Ranked code. */
    val ranked: Boolean = false
) {

    /** The name the party record gives this mode: `Battle Royale`, `Zero Build`, `Reload` or `Blitz Royale`. */
    val modeName: String get() = BattleRoyale.modeName(game, mode)

    /** The word on the row: `Solo`, `Duo`, `Trio`, `Squad` or `Six Stack`. */
    val label: String get() = BattleRoyale.teamWord(team)

    /**
     * Said for one team row: its game, live map, play type and team size, then
     * what a tap does. The row names its own game and mode so one Solo row can
     * never sound like another.
     */
    val spoken: String
        get() = (title.ifBlank { label }) + ". Choose this to start it."
}

/**
 * The Battle Royale family: the games, the play types, the team sizes and the
 * code each row sends.
 *
 * The order is fixed. The games come first: Battle Royale, then Reload, then
 * Blitz Royale. Reload asks its live map next; the other two have no map step.
 * Then Build and Zero Build, then the team sizes. Ranked is one switch for the
 * whole mode, above the team sizes, never a row.
 *
 * Every row and every code comes from the last links read, or from Reload's live
 * slot. A ranked row is built only for a combination the links answer a ranked
 * code for, so the switch never sends a code that does not exist.
 */
object BattleRoyale {

    const val NAME = "Battle Royale"
    const val GAME_BR = "experience_br"
    const val GAME_RELOAD = "experience_reload"
    const val GAME_BLITZ = "experience_blitz"

    /** The Battle Royale entry on the top step, and what a tap on it opens. */
    const val ENTRY_SPOKEN = "Battle Royale. Opens Battle Royale, Reload and Blitz Royale."

    /** The three games, in his order. */
    val games: List<Pair<String, String>> = listOf(
        GAME_BR to NAME,
        GAME_RELOAD to "Reload",
        GAME_BLITZ to "Blitz Royale"
    )

    /** Build and Zero Build, in that order. Ranked is a switch, not a level. */
    val modes: List<BattleRoyaleMode> = listOf(BattleRoyaleMode.BUILD, BattleRoyaleMode.ZERO_BUILD)

    fun gameName(key: String): String = when (key) {
        GAME_BR -> NAME
        GAME_RELOAD -> "Reload"
        GAME_BLITZ -> "Blitz Royale"
        else -> ""
    }

    /** Every live playlist of the last read, with Reload's live map codes. */
    private fun playlists(): List<BrPlaylist> =
        BattleRoyaleLinks.place(
            BattleRoyaleModes.playlists() + BattleRoyaleModes.liveReload()?.slot?.codes.orEmpty()
        )

    /** Every live pair of the family, normal and ranked, in Epic's order. */
    val pairs: List<BattleRoyalePair>
        get() = playlists().mapNotNull { playlist ->
            when (playlist.variant) {
                BrPlaylist.BUILD, BrPlaylist.ZERO_BUILD -> row(playlist, ranked = false)
                BrPlaylist.RANKED, BrPlaylist.RANKED_ZERO_BUILD -> row(playlist, ranked = true)
                else -> null
            }
        }

    /** The normal rows the list draws: 8 Battle Royale, 6 Reload and 4 Blitz Royale. */
    val rows: List<BattleRoyalePair>
        get() = pairs.filter { !it.ranked }

    /** The ranked twins, one for each row the links answer a ranked code for. */
    val rankedPairs: List<BattleRoyalePair>
        get() = pairs.filter { it.ranked }

    private fun row(playlist: BrPlaylist, ranked: Boolean): BattleRoyalePair? {
        val mode = when (playlist.variant) {
            BrPlaylist.BUILD, BrPlaylist.RANKED -> BattleRoyaleMode.BUILD
            BrPlaylist.ZERO_BUILD, BrPlaylist.RANKED_ZERO_BUILD -> BattleRoyaleMode.ZERO_BUILD
            else -> return null
        }
        val team = when (playlist.teamKey) {
            "solo" -> TeamSize.SOLO
            "duo" -> TeamSize.DUO
            "trio" -> TeamSize.TRIO
            "squad" -> TeamSize.SQUAD
            "stack" -> TeamSize.SIX_STACK
            else -> return null
        }
        val parts = mutableListOf(gameName(playlist.experienceKey))
        if (playlist.mapName.isNotBlank()) parts += playlist.mapName
        parts += mode.label
        parts += teamWord(team)
        if (ranked) parts += "Ranked"
        return BattleRoyalePair(
            mode = mode,
            team = team,
            code = playlist.mnemonic,
            title = parts.filter { it.isNotBlank() }.joinToString(", "),
            game = playlist.experienceKey,
            map = playlist.mapName,
            ranked = ranked
        )
    }

    private fun keyOf(pair: BattleRoyalePair): String =
        pair.game + "|" + pair.map + "|" + pair.mode.name + "|" + pair.team.key

    /** The ranked twin of [row], or null when the links answer no ranked code for it. */
    fun rankedTwin(row: BattleRoyalePair): BattleRoyalePair? {
        val key = keyOf(row)
        return rankedPairs.firstOrNull { keyOf(it) == key }
    }

    /**
     * The pair to send for one row and the Ranked switch. When the switch is on
     * and the links answer a ranked code, it is the ranked twin for the same
     * game, map, play type and team size. It never falls back to another map or
     * another play type.
     */
    fun forSwitch(row: BattleRoyalePair, ranked: Boolean): BattleRoyalePair {
        val normal = if (!row.ranked) {
            row
        } else {
            val key = keyOf(row)
            rows.firstOrNull { keyOf(it) == key } ?: row
        }
        if (!ranked) return normal
        return rankedTwin(normal) ?: normal
    }

    /** True when the live links answer a ranked code for this game and play type. */
    fun rankedAvailable(game: String, mode: BattleRoyaleMode): Boolean =
        rankedPairs.any { it.game == game && it.mode == mode }

    /** The line said for a combination that has no ranked code. */
    fun rankedNotAvailable(mode: BattleRoyaleMode, team: TeamSize): String =
        "Ranked is not available for ${mode.label} ${teamWord(team)}"

    /**
     * The line said when the mode's Ranked switch changes: the game, the live map
     * for Reload, the play type, Squad and `Ranked` when it is on.
     */
    fun modeToggleLine(game: String, mode: BattleRoyaleMode): String {
        val last = rowsFor(game, mode).lastOrNull() ?: return ""
        val parts = mutableListOf(gameName(game))
        if (game == GAME_RELOAD) {
            val map = BattleRoyaleModes.liveReload()?.slot?.map.orEmpty()
            if (map.isNotBlank()) parts += map
        }
        parts += mode.label
        parts += last.label
        if (RankedChoice.isOn(game, mode)) parts += "Ranked"
        return parts.filter { it.isNotBlank() }.joinToString(", ")
    }

    /**
     * Flip the Ranked switch of one mode and say its new short line. The switch
     * covers every team size of that game and play type. A mode with no ranked
     * code at all has no switch to flip.
     */
    fun flipRanked(row: BattleRoyalePair): String {
        val normal = forSwitch(row, false)
        if (!rankedAvailable(normal.game, normal.mode)) {
            return rankedNotAvailable(normal.mode, normal.team) + "."
        }
        val on = !RankedChoice.isOn(normal.game, normal.mode)
        RankedChoice.set(normal.game, normal.mode, on)
        return modeToggleLine(normal.game, normal.mode)
    }

    /** The pair a tap on a team row sends, and the sentence when Ranked is missing. */
    fun pick(row: BattleRoyalePair): RankedPick {
        // Reload's live map moves with the clock. A row captured before a slot
        // change is resolved again here, so the tap sends the map that is live now.
        val live = if (row.game == GAME_RELOAD) pair(row.game, row.mode, row.team) ?: row else row
        val normal = forSwitch(live, false)
        if (!RankedChoice.isOn(normal.game, normal.mode)) return RankedPick(normal)
        val twin = rankedTwin(normal)
            ?: return RankedPick(
                normal,
                rankedNotAvailable(normal.mode, normal.team) + "."
            )
        return RankedPick(twin)
    }

    /** The play types one game has rows for, in his order. Blitz Royale answers Zero Build only. */
    fun modesFor(game: String): List<BattleRoyaleMode> =
        modes.filter { mode -> rows.any { it.game == game && it.mode == mode } }

    /** The rows of one game and one play type, in Fortnite's order. */
    fun rowsFor(game: String, mode: BattleRoyaleMode?): List<BattleRoyalePair> =
        rows.filter { it.game == game && it.mode == mode }

    /** The team sizes one game and play type have a normal code for, in his order. */
    fun teamsFor(game: String, mode: BattleRoyaleMode?): List<TeamSize> =
        rows.filter { it.game == game && it.mode == mode }.map { it.team }.distinct()

    /** The team sizes Battle Royale has a normal code for, in his order. */
    fun teamsFor(mode: BattleRoyaleMode?): List<TeamSize> = teamsFor(GAME_BR, mode)

    /** The row for one game, play type and team size, or null when no live playlist names it. */
    fun pair(game: String, mode: BattleRoyaleMode?, team: TeamSize): BattleRoyalePair? =
        rows.firstOrNull { it.game == game && it.mode == mode && it.team == team }

    /** The Battle Royale row for one play type and team size. */
    fun pair(mode: BattleRoyaleMode?, team: TeamSize): BattleRoyalePair? = pair(GAME_BR, mode, team)

    /** The pair a playlist code starts, normal or ranked, or null when no live playlist names it. */
    fun pairOf(code: String?): BattleRoyalePair? {
        val key = code?.trim() ?: return null
        if (key.isEmpty()) return null
        return (pairs + rankedPairs).firstOrNull { it.code.equals(key, ignoreCase = true) }
    }

    /** True when a code is one of the family's own live codes. */
    fun isPairCode(code: String?): Boolean = pairOf(code) != null

    /** The mode name the party record shows: `Battle Royale` or `Zero Build`. */
    fun modeName(mode: BattleRoyaleMode?): String = when (mode) {
        BattleRoyaleMode.BUILD -> NAME
        BattleRoyaleMode.ZERO_BUILD -> "Zero Build"
        null -> NAME
    }

    /** The game's own mode name: `Battle Royale`, `Zero Build`, `Reload` or `Blitz Royale`. */
    fun modeName(game: String, mode: BattleRoyaleMode?): String = when (game) {
        GAME_BLITZ -> "Blitz Royale"
        GAME_RELOAD -> "Reload"
        else -> modeName(mode)
    }

    /**
     * The live code for a Reload code saved earlier, or null when [code] is not
     * a Reload code. A saved Reload code carries its old map's name, so it is
     * mapped to the row for the same play type, team size and Ranked state on
     * the map that is live now.
     */
    fun currentReloadCode(code: String?): String? {
        val trimmed = code?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val known = pairOf(trimmed)
        if (known != null && known.game != GAME_RELOAD) return null
        if (known == null && ModeNames.title(trimmed) != "Reload") return null
        val mode = if (trimmed.contains(BrPlaylist.NO_BUILD, ignoreCase = true)) {
            BattleRoyaleMode.ZERO_BUILD
        } else {
            BattleRoyaleMode.BUILD
        }
        val team = PartyStatusLine.teamFromCode(trimmed)?.let { TeamSize.byKey(it) } ?: return null
        val row = pair(GAME_RELOAD, mode, team) ?: return null
        val ranked = trimmed.contains(BrPlaylist.HABANERO, ignoreCase = true)
        return if (ranked) rankedTwin(row)?.code ?: row.code else row.code
    }

    /** True when [code] is a Reload code, even before the live rows are read. */
    fun isReloadCode(code: String?): Boolean {
        val trimmed = code?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        val known = pairOf(trimmed)
        if (known != null) return known.game == GAME_RELOAD
        return ModeNames.title(trimmed) == "Reload"
    }

    /** The singular word for one team size: `Solo`, `Duo`, `Trio`, `Squad`, `Six Stack`. */
    fun teamWord(team: TeamSize): String = when (team) {
        TeamSize.SOLO -> "Solo"
        TeamSize.DUO -> "Duo"
        TeamSize.TRIO -> "Trio"
        TeamSize.SQUAD -> "Squad"
        TeamSize.SIX_STACK -> "Six Stack"
    }

    /** The plural word for one team size, used in a sentence about the team. */
    fun teamLabel(team: TeamSize): String = when (team) {
        TeamSize.SOLO -> "Solos"
        TeamSize.DUO -> "Duos"
        TeamSize.TRIO -> "Trios"
        TeamSize.SQUAD -> "Squads"
        TeamSize.SIX_STACK -> "Six Stack"
    }

    /** Said after the party record itself carries the new code. */
    fun confirmed(pair: BattleRoyalePair): String =
        "${pair.title}. The party holds it now."

    /** Said when the wait ends before the party record shows the sent code. */
    const val NOT_READ =
        "The mode change is not confirmed yet. Refresh the party to check."

    /** Said when the party record still carries another code after the change. */
    fun notHeld(pair: BattleRoyalePair): String =
        "${pair.title} did not take. The party still holds another mode, so try again."

    /** The words for a row that names a game. */
    fun gameSpoken(name: String): String = "$name. Choose this game."

    /** The words for Build or Zero Build. */
    fun playTypeSpoken(mode: BattleRoyaleMode): String = "${mode.label}. Choose this play type."

    /** The words for the Back row of one step. */
    fun backSpoken(nav: ModeNav): String = when (nav.step) {
        ModeStep.ROOT -> ""
        ModeStep.GAMES -> "Back to the mode list."
        ModeStep.TYPES -> "Back to the games."
        ModeStep.TEAMS -> when (nav.game) {
            GAME_BLITZ -> "Back to Zero Build."
            else -> {
                val names = modesFor(nav.game).map { it.label }
                    .ifEmpty { listOf("Build", "Zero Build") }
                when (names.size) {
                    1 -> "Back to ${names[0]}."
                    else -> "Back to " + names.dropLast(1).joinToString(", ") + " and " + names.last() + "."
                }
            }
        }
    }

    /**
     * The heading a step shows, or empty at the top: the games, then the live
     * Reload map with its time, then the play types, then the team sizes.
     */
    fun heading(nav: ModeNav): String = when (nav.step) {
        ModeStep.ROOT -> ""
        ModeStep.GAMES -> "Battle Royale, Reload and Blitz Royale"
        // Reload has no map step: the live map is named in its heading, and
        // the play types come straight after the game.
        ModeStep.TYPES -> if (nav.game == GAME_RELOAD) reloadLine() else path(nav.game, null)
        ModeStep.TEAMS -> path(nav.game, nav.mode)
    }

    /** The game, then Reload's live map, then the play type when one is chosen. */
    private fun path(game: String, mode: BattleRoyaleMode?): String {
        val parts = mutableListOf(gameName(game))
        if (game == GAME_RELOAD) {
            val map = BattleRoyaleModes.liveReload()?.slot?.map.orEmpty()
            if (map.isNotBlank()) parts += map
        }
        if (mode != null) parts += mode.label
        return parts.filter { it.isNotBlank() }.joinToString(", ")
    }

    /**
     * Reload's heading: the live map and the time it has left, then the next map
     * and the time it starts, for example `Springfield. 8 minutes left. Next,
     * Squid Grounds at 9:00.`
     *
     * The live map is read from the clock every time, so a slot change moves the
     * heading and the rows by itself. When the last read sent no rotation, the
     * line is the one sentence that says so, and no Reload map row is drawn.
     */
    fun reloadLine(): String {
        val live = BattleRoyaleModes.liveReload()
            ?: return BattleRoyaleModes.reloadNote()
        // Epic sent no timed rotation: the map is live now, with no countdown
        // and no next map to name.
        if (!live.hasTiming) return "${live.slot.map}. No rotation time is known."
        val minutes = live.remainingSeconds / 60
        val left = when {
            minutes <= 0 -> "Less than a minute left"
            minutes == 1 -> "1 minute left"
            else -> "$minutes minutes left"
        }
        val next = live.next ?: return "${live.slot.map}. $left."
        return "${live.slot.map}. $left. Next, ${next.map} at ${timeOf(live.nextStartUnix)}."
    }

    /** The time of a slot start, in his own clock: `9:00`. */
    private fun timeOf(unixSeconds: Long): String =
        DateTimeFormatter.ofPattern("h:mm", Locale.US)
            .withZone(BattleRoyaleModes.zone)
            .format(Instant.ofEpochSecond(unixSeconds))
}

/** Which step of the Battle Royale entry is open. */
enum class ModeStep { ROOT, GAMES, TYPES, TEAMS }

/**
 * The step the Mode tab is on, and what has been chosen so far: the game, and
 * the play type once it is chosen. Reload's map is always the live one, so it is
 * not kept here and never asked for.
 *
 * The tab is four steps deep at most: the list, the games, Build and Zero
 * Build, then the team sizes. [back] goes one step up and never past the top,
 * so the Back row is never a dead end.
 */
data class RankedPick(val pair: BattleRoyalePair, val sentence: String? = null)

data class ModeNav(
    val step: ModeStep = ModeStep.ROOT,
    val game: String = "",
    val mode: BattleRoyaleMode? = null
) {

    /** A tap on the Battle Royale entry. */
    fun openBattleRoyale(): ModeNav =
        if (step == ModeStep.ROOT) ModeNav(ModeStep.GAMES) else this

    /**
     * A tap on one game: every game goes straight to its play types. Reload's
     * map picks itself, so there is nothing to choose.
     */
    fun openGame(chosen: String): ModeNav =
        if (step == ModeStep.GAMES) ModeNav(ModeStep.TYPES, chosen) else this

    /** A tap on Build or Zero Build. */
    fun openMode(chosen: BattleRoyaleMode): ModeNav =
        if (step == ModeStep.TYPES) ModeNav(ModeStep.TEAMS, game, chosen) else this

    /** A tap on Back: one step up, and no further. */
    fun back(): ModeNav = when (step) {
        ModeStep.ROOT -> this
        ModeStep.GAMES -> ModeNav(ModeStep.ROOT)
        ModeStep.TYPES -> ModeNav(ModeStep.GAMES)
        ModeStep.TEAMS -> ModeNav(ModeStep.TYPES, game)
    }

    /** True when there is a step to go back to. */
    val canGoBack: Boolean get() = step != ModeStep.ROOT

    /** The step as one saved word, so a rotation keeps the place he was in. */
    fun encode(): String = when (step) {
        ModeStep.ROOT -> "root"
        ModeStep.GAMES -> "games"
        ModeStep.TYPES -> "types:$game"
        ModeStep.TEAMS -> "teams:$game:" + mode?.name?.lowercase(Locale.US).orEmpty()
    }

    companion object {
        /** The step a saved word names, and the top of the tab for anything else. */
        fun decode(text: String?): ModeNav {
            val saved = text?.trim()?.lowercase(Locale.US).orEmpty()
            return when {
                saved == "games" -> ModeNav(ModeStep.GAMES)
                // A saved map step from before the map step was removed opens
                // Reload's play types now; any other game starts at the top.
                saved.startsWith("maps:") -> {
                    val game = saved.removePrefix("maps:")
                    if (game == BattleRoyale.GAME_RELOAD) ModeNav(ModeStep.TYPES, game) else ModeNav()
                }
                saved.startsWith("types:") -> {
                    val game = saved.removePrefix("types:")
                    if (BattleRoyale.gameName(game).isBlank()) ModeNav() else ModeNav(ModeStep.TYPES, game)
                }
                saved.startsWith("teams:") -> {
                    val rest = saved.removePrefix("teams:")
                    val game = rest.substringBefore(":")
                    val mode = BattleRoyaleMode.values().firstOrNull {
                        it.name.lowercase(Locale.US) == rest.substringAfter(":", "")
                    }
                    if (game.isBlank() || mode == null) ModeNav()
                    else ModeNav(ModeStep.TEAMS, game, mode)
                }
                else -> ModeNav()
            }
        }
    }
}

/** One row of the Mode tab, in the order it is drawn. */
sealed class ModeRow {

    /** The one merged Battle Royale entry. It is the first row of the tab. */
    data object BattleRoyaleEntry : ModeRow()

    /** The Creative entry: search fortnite.gg or enter an island code. */
    data object CreativeEntry : ModeRow()

    /** One game: Battle Royale, Reload or Blitz Royale. */
    data class GameRow(val game: String, val name: String) : ModeRow()

    /** `Build` or `Zero Build`. Ranked is a switch inside it, never a row. */
    data class PlayTypeRow(val mode: BattleRoyaleMode) : ModeRow()

    /** One team size of one mode. Ranked is the one switch above the team sizes. */
    data class TeamRow(val pair: BattleRoyalePair) : ModeRow()

    /** The one row that goes a step back. */
    data object Back : ModeRow()
}

/**
 * The rows of the Mode tab for one step.
 *
 * The top step is the Battle Royale entry and the Creative entry. The steps
 * under Battle Royale hold one level of the family each, in his order: the
 * games, then the play types, then the team sizes. Every one of them ends in
 * one Back row, so a screen reader can always go up one step. Reload names its
 * live map in the heading, and the map is never a row to choose.
 */
object ModeList {

    fun rows(nav: ModeNav): List<ModeRow> = when (nav.step) {
        ModeStep.ROOT -> listOf(ModeRow.BattleRoyaleEntry, ModeRow.CreativeEntry)

        ModeStep.GAMES -> buildList {
            BattleRoyale.games.forEach { (key, name) -> add(ModeRow.GameRow(key, name)) }
            add(ModeRow.Back)
        }

        ModeStep.TYPES -> buildList {
            BattleRoyale.modesFor(nav.game).forEach { add(ModeRow.PlayTypeRow(it)) }
            add(ModeRow.Back)
        }

        ModeStep.TEAMS -> buildList {
            BattleRoyale.rowsFor(nav.game, nav.mode).forEach { add(ModeRow.TeamRow(it)) }
            add(ModeRow.Back)
        }
    }
}
