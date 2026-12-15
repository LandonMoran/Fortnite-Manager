package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.BattleRoyaleLinks
import com.fortnitecloud.discovery.BrPlaylist
import com.fortnitecloud.discovery.ModeResult
import com.fortnitecloud.discovery.SurfaceEntry
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One row of Fortnite's own Discover page: the mode's name and how many people
 * play it right now.
 *
 * [spoken] is the one sentence TalkBack reads: the name first, then the player
 * count in plain words. A raw code such as `Playlist_BlitzRoyale` is never read.
 */
data class DiscoverRow(
    val code: String,
    val title: String,
    val playersNow: Int?,
    val teamSize: Int = 0
) {

    /** The team size this row can be launched with, when the record says one. */
    val teamKey: String?
        get() = when (teamSize) {
            1 -> "solo"
            2 -> "duo"
            3 -> "trio"
            4 -> "squad"
            else -> null
        }

    /**
     * The team sizes this row's own record offers: its maximum, and nothing above
     * it. A row with no team size offers none, and the app does not guess one.
     */
    val teams: List<TeamSize>
        get() = when {
            teamSize <= 0 -> emptyList()
            teamSize == 1 -> listOf(TeamSize.SOLO)
            teamSize == 2 -> listOf(TeamSize.SOLO, TeamSize.DUO)
            teamSize == 3 -> listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO)
            else -> listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO, TeamSize.SQUAD)
        }

    /** True for a Creative island code, for example `7865-8305-9184`. */
    val isIsland: Boolean
        get() = isIslandCode(code)

    /** One sentence, in the order a listener needs it: the name, then the players. */
    val spoken: String
        get() = when (val count = playersSpoken(playersNow)) {
            // No count in the reply is not the same as no one playing.
            null -> "$title. The player count is not known."
            else -> "$title, $count"
        }

    companion object {

        /** The four-four-four shape of a Creative island code. */
        private val ISLAND_CODE = Regex("^[0-9A-Za-z]{4}-[0-9A-Za-z]{4}-[0-9A-Za-z]{4}$")

        /** True when [code] is a Creative island code, not a playlist name. */
        fun isIslandCode(code: String): Boolean = ISLAND_CODE.matches(code.trim())

        /**
         * A player count in plain words, for example "12 thousand players playing now".
         *
         * Null means the reply carried no count, so the count is not known. A count
         * of zero is a real answer and is said as zero.
         */
        fun playersSpoken(count: Int?): String? = when {
            count == null -> null
            count == 0 -> "no one playing now"
            count == 1 -> "1 player playing now"
            count >= 1_000_000 -> short(count / 1_000_000.0) + " million players playing now"
            count >= 1_000 -> short(count / 1_000.0) + " thousand players playing now"
            else -> "$count players playing now"
        }

        /** One decimal place, without a trailing `.0`. 8720 becomes "8.7", 4000 becomes "4". */
        private fun short(value: Double): String {
            val rounded = Math.round(value * 10.0) / 10.0
            return if (rounded == Math.floor(rounded)) {
                rounded.toLong().toString()
            } else {
                rounded.toString()
            }
        }
    }
}

/**
 * The two Battle Royale modes Epic now shows under the one Battle Royale entry.
 *
 * Epic merged Battle Royale into one entry, and the game offers Build and Zero
 * Build inside it. The order is Build first, then Zero Build.
 */
enum class BattleRoyaleMode(val label: String) {
    BUILD("Build"),
    ZERO_BUILD("Zero Build"),
    RANKED("Ranked"),
    RANKED_ZERO_BUILD("Ranked Zero Build")
}

/**
 * One Battle Royale pair: a mode and a team size, with the playlist code that
 * starts exactly that pair.
 *
 * The mode and the team size are both in the code, so one code starts one pair.
 * [modeName] is the name the party record gives that code, and it is the name a
 * change speaks.
 */
data class BattleRoyalePair internal constructor(
    val mode: BattleRoyaleMode,
    val team: TeamSize,
    val code: String,
    /** The name the links reply gave this playlist, for example `Solo`. */
    val title: String = ""
) {

    /** The name the party record gives this code: `Battle Royale` or `Zero Build`. */
    val modeName: String get() = BattleRoyale.modeName(mode)

    /** The whole mode said in a row: `Battle Royale Build` or `Zero Build`. */
    val fullName: String get() = BattleRoyale.fullName(mode)

    /** The word on the row: Epic's own name for the playlist, then the team size. */
    val label: String get() = title.trim().ifEmpty { BattleRoyale.teamLabel(team) }

    /** One short line: the team size, the mode, and what a tap does. */
    val spoken: String get() = "$label. Choose this to start it."
}

/**
 * Battle Royale, as Epic shows it now: one entry, then Build and Zero Build, then
 * the team sizes that mode offers, each with its own playlist code.
 *
 * Every pair comes from the last live links read, so the app holds no playlist
 * list of its own. A playlist the reply stops sending leaves the list at once,
 * and a code that no reply named is never shown. A tap sends the playlist's own
 * mnemonic, which is the code Epic sent for that mode and that team size.
 */
object BattleRoyale {

    /** The one name Epic gives the merged entry. */
    const val NAME = "Battle Royale"

    /** The one sentence for the merged entry: what a tap opens. */
    const val ENTRY_SPOKEN = "Battle Royale. Opens Battle Royale, Reload and Blitz Royale."

    /** Said for a mode row: the mode, then the sizes its own codes cover. */
    fun modeSpoken(mode: BattleRoyaleMode): String =
        "${mode.label}. Opens ${sizesSpoken(teamsFor(mode))}."

    /** Build and Zero Build, in that order. */
    val modes: List<BattleRoyaleMode> = listOf(
        BattleRoyaleMode.BUILD,
        BattleRoyaleMode.ZERO_BUILD,
        BattleRoyaleMode.RANKED,
        BattleRoyaleMode.RANKED_ZERO_BUILD
    )

    /** The pairs of the last live read, in his order: Build first, then Zero Build. */
    val pairs: List<BattleRoyalePair>
        get() = BattleRoyaleLinks.place(
            // Reload's rows are the live map's own codes, read from the clock now,
            // so a slot change moves them without a new read.
            BattleRoyaleModes.playlists() + BattleRoyaleModes.liveReload()?.slot?.codes.orEmpty()
        ).mapNotNull { playlist ->
            val mode = when (playlist.variant) {
                BrPlaylist.BUILD -> BattleRoyaleMode.BUILD
                BrPlaylist.ZERO_BUILD -> BattleRoyaleMode.ZERO_BUILD
                BrPlaylist.RANKED -> BattleRoyaleMode.RANKED
                BrPlaylist.RANKED_ZERO_BUILD -> BattleRoyaleMode.RANKED_ZERO_BUILD
                else -> null
            } ?: return@mapNotNull null
            val team = when (playlist.teamKey) {
                "solo" -> TeamSize.SOLO
                "duo" -> TeamSize.DUO
                "trio" -> TeamSize.TRIO
                "squad" -> TeamSize.SQUAD
                "stack" -> TeamSize.SIX_STACK
                else -> null
            } ?: return@mapNotNull null
            BattleRoyalePair(mode, team, playlist.mnemonic, playlist.spokenName)
        }

    /** The pairs of one variant, in his order. */
    fun pairsFor(mode: BattleRoyaleMode?): List<BattleRoyalePair> =
        pairs.filter { it.mode == mode }

    /** The team sizes [mode] has a live playlist for, in Fortnite's order. */
    fun teamsFor(mode: BattleRoyaleMode?): List<TeamSize> =
        pairs.filter { it.mode == mode }.map { it.team }.distinct()

    /** The pair for one mode and one size, or null when no live playlist names it. */
    fun pair(mode: BattleRoyaleMode?, team: TeamSize): BattleRoyalePair? {
        val key = mode ?: return null
        return pairs.firstOrNull { it.mode == key && it.team == team }
    }

    /**
     * The pair a playlist code starts, or null when the last read did not send it.
     *
     * The party record carries the code in either case, so the lookup ignores
     * case: a code that Epic wrote with capital letters finds the same pair as
     * the lowercase one the links reply sent.
     */
    fun pairOf(code: String?): BattleRoyalePair? {
        val key = code?.trim() ?: return null
        if (key.isEmpty()) return null
        return pairs.firstOrNull { it.code.equals(key, ignoreCase = true) }
    }

    /** True when [code] is one of the live Battle Royale playlist codes. */
    fun isPairCode(code: String?): Boolean = pairOf(code) != null

    /** `Battle Royale` for Build, `Zero Build` for Zero Build. */
    fun modeName(mode: BattleRoyaleMode?): String = when (mode) {
        BattleRoyaleMode.BUILD -> NAME
        BattleRoyaleMode.ZERO_BUILD -> "Zero Build"
        BattleRoyaleMode.RANKED -> "Ranked"
        BattleRoyaleMode.RANKED_ZERO_BUILD -> "Ranked Zero Build"
        null -> NAME
    }

    /** The mode said with its own word: `Battle Royale Build`, `Zero Build`. */
    fun fullName(mode: BattleRoyaleMode?): String = when (mode) {
        BattleRoyaleMode.BUILD -> "$NAME Build"
        BattleRoyaleMode.ZERO_BUILD -> "Zero Build"
        BattleRoyaleMode.RANKED -> "Ranked"
        BattleRoyaleMode.RANKED_ZERO_BUILD -> "Ranked Zero Build"
        null -> NAME
    }

    /** The word on a team row: `Solo`, `Duos`, `Trios`, `Squads`. */
    fun teamLabel(team: TeamSize): String = when (team) {
        TeamSize.SOLO -> "Solo"
        TeamSize.DUO -> "Duos"
        TeamSize.TRIO -> "Trios"
        TeamSize.SQUAD -> "Squads"
        TeamSize.SIX_STACK -> "Six Stack"
    }

    /**
     * The one line said when the party record carries this pair's own code:
     * `Battle Royale Build, Squads. The party holds it now.`
     */
    fun confirmed(pair: BattleRoyalePair): String =
        "${pair.label}. The party holds it now."

    /**
     * Said when the party record carries a different code after the launch: what
     * happened, and what he can do.
     */
    fun notHeld(pair: BattleRoyalePair): String =
        "${pair.label} did not take. The party still holds another mode, so try again."

    /** Said when the party could not be read back, so nothing is claimed. */
    const val NOT_READ =
        "The change is not confirmed. The party could not be read back, so say Refresh the party."

    /** The one line the Back row reads: where it goes. */
    fun backSpoken(nav: ModeNav): String = when (nav.step) {
        ModeStep.TEAMS -> "Back to Build and Zero Build."
        ModeStep.MODES -> "Back to Battle Royale."
        ModeStep.ROOT -> ""
    }

    /** The heading a step shows, or empty at the top. */
    fun heading(nav: ModeNav): String = when (nav.step) {
        ModeStep.ROOT -> ""
        ModeStep.MODES -> "$NAME, Reload and Blitz Royale"
        ModeStep.TEAMS -> fullName(nav.mode) + ", " + sizesSpoken(teamsFor(nav.mode))
    }

    /**
     * The Reload heading: the map that is live now, the time it has left, and the
     * map after it, for example `Springfield. 8 minutes left. Next, Squid Grounds
     * at 9:00.`
     *
     * Reload picks the map, so this line is the only place the map is said. When
     * the read sent no rotation, the line is the one sentence that says so, and
     * no Reload row is drawn.
     */
    fun reloadLine(): String {
        val live = BattleRoyaleModes.liveReload()
            ?: return BattleRoyaleModes.reloadNote()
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

    private fun sizesSpoken(teams: List<TeamSize>): String = when (teams.size) {
        0 -> "no team size"
        1 -> teamLabel(teams[0])
        2 -> "${teamLabel(teams[0])} and ${teamLabel(teams[1])}"
        else -> teams.dropLast(1).joinToString(", ") { teamLabel(it) } +
            " and " + teamLabel(teams.last())
    }
}

/** Which step of the Battle Royale entry is open. */
enum class ModeStep { ROOT, MODES, TEAMS }

/**
 * The step the Mode tab is on, and the mode whose team sizes it lists.
 *
 * The tab is three steps deep at most: the list, then Build and Zero Build, then
 * the team sizes of one mode. [back] goes one step up and never past the top, so
 * the Back row is never a dead end.
 */
data class ModeNav(val step: ModeStep = ModeStep.ROOT, val mode: BattleRoyaleMode? = null) {

    /** A tap on the Battle Royale entry. */
    fun openBattleRoyale(): ModeNav =
        if (step == ModeStep.ROOT) ModeNav(ModeStep.MODES) else this

    /** A tap on Build or Zero Build. */
    fun openMode(chosen: BattleRoyaleMode): ModeNav =
        if (step == ModeStep.MODES) ModeNav(ModeStep.TEAMS, chosen) else this

    /** A tap on Back: one step up, and no further. */
    fun back(): ModeNav = when (step) {
        ModeStep.ROOT -> this
        ModeStep.MODES -> ModeNav(ModeStep.ROOT)
        ModeStep.TEAMS -> ModeNav(ModeStep.MODES)
    }

    /** True when there is a step to go back to. */
    val canGoBack: Boolean get() = step != ModeStep.ROOT

    /** The step as one saved word, so a rotation keeps the place he was in. */
    fun encode(): String = when (step) {
        ModeStep.ROOT -> "root"
        ModeStep.MODES -> "modes"
        ModeStep.TEAMS -> "teams:" + mode?.name?.lowercase(Locale.US).orEmpty()
    }

    companion object {
        /** The step a saved word names, and the top of the tab for anything else. */
        fun decode(text: String?): ModeNav {
            val saved = text?.trim()?.lowercase(Locale.US).orEmpty()
            return when {
                saved == "modes" -> ModeNav(ModeStep.MODES)
                saved.startsWith("teams:") -> {
                    val mode = BattleRoyaleMode.values().firstOrNull {
                        it.name.lowercase(Locale.US) == saved.removePrefix("teams:")
                    }
                    if (mode == null) ModeNav() else ModeNav(ModeStep.TEAMS, mode)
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

    /** `Build` or `Zero Build`, under the entry. */
    data class BattleRoyaleModeRow(val mode: BattleRoyaleMode) : ModeRow()

    /** One team size of one mode, with its own code. */
    data class TeamRow(val pair: BattleRoyalePair) : ModeRow()

    /** The Reload line: the live map, the time left, and the map after it. */
    data class ReloadHeading(val line: String) : ModeRow()

    /** The one row that goes a step back. */
    data object Back : ModeRow()

    /** A Creative panel heading, with the number of rows under it. */
    data class PanelHeading(val heading: String, val count: Int) : ModeRow()

    /** One Creative row, exactly as the list already shows it. */
    data class Creative(val row: DiscoverRow) : ModeRow()
}

/**
 * The rows of the Mode tab for one step.
 *
 * The top step is the Battle Royale entry first, then Fortnite's own panels, in
 * Epic's order, with every Creative row in its own place. The two steps under it
 * hold the Battle Royale choices alone, and every one of them ends in one Back
 * row, so a screen reader can always go up one step.
 */
object ModeList {

    fun rows(nav: ModeNav, panels: List<DiscoverPanel>): List<ModeRow> = when (nav.step) {
        ModeStep.ROOT -> buildList {
            add(ModeRow.BattleRoyaleEntry)
            for (panel in panels) {
                add(ModeRow.PanelHeading(panel.heading, panel.rows.size))
                panel.rows.forEach { add(ModeRow.Creative(it)) }
            }
        }

        ModeStep.MODES -> buildList {
            BattleRoyale.modes.forEach { add(ModeRow.BattleRoyaleModeRow(it)) }
            add(ModeRow.Back)
        }

        ModeStep.TEAMS -> buildList {
            // Reload's map is picked by Epic, so the step says which map is live
            // before the rows that start it.
            val reload = BattleRoyale.reloadLine()
            if (reload.isNotBlank()) add(ModeRow.ReloadHeading(reload))
            BattleRoyale.pairsFor(nav.mode).forEach { add(ModeRow.TeamRow(it)) }
            add(ModeRow.Back)
        }
    }
}

/** One panel of the Discover page: the heading Fortnite gives, and its rows in order. */
data class DiscoverPanel(
    val heading: String,
    val rows: List<DiscoverRow>
)

/** What a failed Discover refresh leaves on screen: the list, and one true sentence. */
data class DiscoverRefresh(val panels: List<DiscoverPanel>, val note: String)

/**
 * The result of a refresh that brought no panels.
 *
 * A good list from before stays: a failed refresh never throws it away. With no
 * list at all the screen draws no rows and says the read failed, and it offers
 * Try again. There is no list inside the app to fall back to.
 */
fun afterFailedRefresh(kept: List<DiscoverPanel>): DiscoverRefresh =
    if (kept.isEmpty()) {
        DiscoverRefresh(emptyList(), DiscoverList.FAILED_SENTENCE)
    } else {
        DiscoverRefresh(kept, DiscoverList.REFRESH_FAILED_SENTENCE)
    }

/** What a tap on one row does: start that link code. */
sealed class DiscoverTap {

    /**
     * Start this code through the proven launch link.
     *
     * [island] is true for a Creative island code. An island is started with one
     * POST of its code, the call proved live on 2026-12-12.
     */
    data class Launch(val code: String, val teamKey: String?, val island: Boolean = false) :
        DiscoverTap()
}

/**
 * Turns the discovery surface reply into the rows the Mode screen draws.
 *
 * The panel order and the row order are the ones Epic sent, so the screen reads
 * like the Discover page in the game. A code that appears twice on one panel is
 * shown once; the same code on two panels keeps both places, as the game does.
 *
 * A row that is not a mode is dropped: a blank code, a `reference_` category
 * link, and a row whose `globalCCU` is below zero. The Browse surface sends all
 * three, and none of them is a mode a player can start.
 */
object DiscoverList {

    /**
     * Said when the live list cannot be read and nothing is on screen. One
     * sentence, no code and no status, and no list of the app's own to show.
     */
    const val FAILED_SENTENCE =
        "Fortnite's live mode list could not be loaded. Tap Try again."

    /** Said when a call answered 200 but sent nothing to start. Names the call and the status. */
    const val EMPTY_SURFACE_SENTENCE =
        "Fortnite's Discover surface call answered 200 with no modes to show."

    /** Said when there is no saved sign-in, so nothing was sent. */
    const val NO_SIGN_IN_SENTENCE =
        "Not signed in to Epic. Sign in to Epic, then try again."

    /** The control that asks Fortnite for the list once more. */
    const val TRY_AGAIN = "Try again"

    /**
     * Said when a Refresh failed but the list from before is still on screen. The
     * old list is not thrown away, so the sentence must not promise the app's own
     * modes and must not claim the list is gone.
     */
    const val REFRESH_FAILED_SENTENCE =
        "Fortnite's live mode list could not be refreshed. The list from before stays."

    /** Said for a Creative island row: a tap starts it. */
    const val ISLAND_SENTENCE = "Choose this island to start it."

    /** The action a playlist row offers. */
    const val CHOOSE_SENTENCE = "Choose this mode to switch to it."

    /**
     * Said when the row names no team size and this app starts it with the size
     * he already plays. The row's own record did not give one, so the app says
     * whose number it is.
     */
    const val TEAM_FROM_SAVED = "The row does not name a team size, so this app " +
        "starts it with your saved size, %s."

    /** The same note when no size is saved at all. */
    const val TEAM_NOT_NAMED = "The row does not name a team size, and no size is saved."

    /** The panel heading the screen shows: Epic's display name first, then its panel name. */
    const val DEFAULT_HEADING = "Discover"

    /** The name an island row falls back to when the links record has no title. */
    const val ISLAND_NAME = "Creative island"

    /** Said for a row whose reply carried no title. A mnemonic is never spoken. */
    const val UNNAMED_ROW = "A mode with no name"

    /** Said when the reply carried no player count. Never said as "no one playing now". */
    const val COUNT_NOT_KNOWN = "The player count is not known."

    /**
     * The panels, in Epic's order. [records] holds the links record of each code,
     * when the lookup answered; a missing record falls back to a known mode name.
     */
    fun panels(
        entries: List<SurfaceEntry>,
        records: Map<String, ModeResult?> = emptyMap()
    ): List<DiscoverPanel> {
        val headings = LinkedHashMap<String, MutableList<DiscoverRow>>()
        for (entry in entries) {
            if (!isMode(entry)) continue
            val heading = headingOf(entry)
            val rows = headings.getOrPut(heading) { mutableListOf() }
            if (rows.any { it.code == entry.code }) continue
            val record = records[entry.code]
            rows += DiscoverRow(
                code = entry.code,
                title = titleOf(entry.code, record),
                playersNow = entry.playersNow ?: record?.playersNow,
                teamSize = record?.teamSize ?: 0
            )
        }
        return headings.map { (heading, rows) -> DiscoverPanel(heading, rows) }
    }

    /**
     * True when a surface row is a mode a player can start. A category link
     * (`reference_...`) and a row with a negative count are not modes.
     */
    fun isMode(entry: SurfaceEntry): Boolean {
        val code = entry.code.trim()
        if (code.isEmpty()) return false
        if (code.startsWith("reference_")) return false
        val players = entry.playersNow
        if (players != null && players < 0) return false
        return true
    }

    /**
     * The whole sentence one row reads: the mode, then what a tap does, then the
     * team size when the row names none.
     *
     * [savedTeam] is the size he plays now. It is used only when the row's record
     * gives no size, and then the row says so; a row that names its own size never
     * gets these words.
     */
    fun rowSpoken(row: DiscoverRow, savedTeam: String? = null): String {
        val base = if (row.isIsland) {
            row.spoken + ". " + ISLAND_SENTENCE
        } else {
            row.spoken + ". " + CHOOSE_SENTENCE
        }
        if (row.teamKey != null || savedTeam == null) return base
        val word = teamWord(savedTeam) ?: return base + " " + TEAM_NOT_NAMED
        return base + " " + String.format(Locale.US, TEAM_FROM_SAVED, word)
    }

    /** `duo` becomes `Duos`, the way the mode line says it. */
    fun teamWord(key: String?): String? = when (key.orEmpty().lowercase(Locale.US)) {
        "solo" -> "Solos"
        "duo" -> "Duos"
        "trio" -> "Trios"
        "squad" -> "Squads"
        else -> null
    }

    /** What a tap on [row] does: start its code, with the island flag for an island. */
    fun tap(row: DiscoverRow): DiscoverTap =
        DiscoverTap.Launch(row.code, row.teamKey, island = row.isIsland)

    private fun headingOf(entry: SurfaceEntry): String {
        entry.panelDisplayName.trim().takeIf { it.isNotEmpty() }?.let { return it }
        entry.panelName.trim().takeIf { it.isNotEmpty() }?.let { return spokenName(it) }
        return DEFAULT_HEADING
    }

    /**
     * The mode's name, from the reply alone: the record's own title, then the words
     * for an island that gave none.
     *
     * The app fills in no gap. A row the reply did not name says it has no name, so
     * no name he hears was made up by this app.
     */
    fun titleOf(code: String, record: ModeResult?): String {
        record?.title?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        if (DiscoverRow.isIslandCode(code)) return ISLAND_NAME
        // A mnemonic is a code, not a name. A row with no real title says so.
        return UNNAMED_ROW
    }

    /** A panel name as words: a panel code is only used when the reply gave no display name. */
    fun spokenName(code: String): String {
        val bare = code
            .removePrefix("playlist_")
            .removePrefix("experience_")
            .replace('_', ' ')
            .trim()
        if (bare.isEmpty()) return DEFAULT_HEADING
        return bare.split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { it.uppercase() }
        }
    }
}
