package com.fortnitecloudsync.data

import java.util.Locale

/**
 * The seven tabs, in the order he asked for: Home, Quests, Battle Pass, Locker,
 * Party, Settings, Sprites.
 *
 * [label] is drawn. [spoken] is what TalkBack says for the tab itself: the plain
 * name, and nothing else. The tab control already carries the role "tab" and its
 * selected state, so a name that ended in "tab" was heard as "Settings tab, tab".
 *
 * The Shop is not one of the seven. It keeps its own screen and is reached from
 * one labelled row at the end of Home, so a working screen is not left dead.
 *
 * Presence is not a tab either: what it read is on Home.
 */
enum class ShellTab(val label: String, val spoken: String) {
    HOME("Home", "Home"),
    QUESTS("Quests", "Quests"),
    BATTLE_PASS("Battle Pass", "Battle Pass"),
    LOCKER("Locker", "Locker"),
    PARTY("Party", "Party"),
    SETTINGS("Settings", "Settings"),
    SPRITES("Sprites", "Sprites"),

    /** Not in the bar. Home has one row that opens it. */
    SHOP("Shop", "Shop");

    /** True when this tab is one of the seven in the bar. */
    val inBar: Boolean get() = this != SHOP
}

/**
 * The game he is in, as the party's own playlist names it, reduced to the one
 * fact the bar needs: does this mode have Sprites?
 *
 * This is read from the reply, never from a name typed in here. A playlist that
 * is not recognised is [OTHER], so an unknown mode never claims to be one it is
 * not, and never hides or shows a tab by accident beyond the rule below.
 */
enum class PlayMode(val spoken: String) {
    BATTLE_ROYALE("Battle Royale"),
    RELOAD("Reload"),
    OTHER("another mode");

    /** Sprites only exist in Battle Royale and Reload. */
    val hasSprites: Boolean get() = this == BATTLE_ROYALE || this == RELOAD
}

object ShellTabs {

    /** The bar, in the fixed order. Sprites is present only where it exists. */
    fun bar(mode: PlayMode): List<ShellTab> =
        ShellTab.values().filter { it.inBar && (it != ShellTab.SPRITES || mode.hasSprites) }

    /** Every tab, for the tests and for the router. */
    val all: List<ShellTab> = ShellTab.values().toList()

    val default: ShellTab = ShellTab.HOME

    /**
     * The mode the live party names, from a playlist code or the words a status
     * line used. `playlist_nobuildbr_solo` is Battle Royale, `experience_reload`
     * is Reload, and anything else is another mode.
     */
    fun modeOf(code: String?, words: String? = null): PlayMode {
        val text = (code.orEmpty() + " " + words.orEmpty()).lowercase(Locale.US)
        return when {
            text.contains("reload") -> PlayMode.RELOAD
            text.contains("br") || text.contains("battle royale") ||
                text.contains("nobuild") || text.contains("blitz") -> PlayMode.BATTLE_ROYALE
            else -> PlayMode.OTHER
        }
    }
}

/** The question a change is asking, in his order: fill first, then privacy. */
enum class ChangeStep { FILL, PRIVACY }

/**
 * What he is changing: a playlist or a Creative island.
 *
 * The kind decides the steps. A playlist asks the mode, the team size, fill (from a
 * duo up) and privacy. A Creative island asks privacy only: public or private, and
 * never fill.
 *
 * [teams] is the list the target's own data offers. An island has none: its reply
 * carries no team size, so none is offered and none is guessed.
 */
data class ChangeTarget(
    val name: String,
    val kind: TargetKind,
    val modeKey: String? = null,
    val code: String? = null,
    val teams: List<TeamSize> = emptyList()
) {
    val isIsland: Boolean get() = kind == TargetKind.ISLAND

    /** The sentence said before the controls: `Zero Build, a playlist.` */
    val kindSpoken: String get() = ChangeVoice.kind(name, kind)

    companion object {
        /** A mode in the app's own table. */
        fun playlist(mode: GameMode): ChangeTarget = ChangeTarget(
            name = mode.name,
            kind = TargetKind.PLAYLIST,
            modeKey = mode.key,
            teams = mode.teams
        )

        /** A Discover row. Its own record decides the team sizes it offers. */
        fun row(row: DiscoverRow): ChangeTarget = ChangeTarget(
            name = row.title,
            kind = TargetKind.PLAYLIST,
            code = row.code,
            teams = row.teams
        )

        /** A Creative island: its code, its name, and no team size. */
        fun island(code: String, name: String): ChangeTarget = ChangeTarget(
            name = name,
            kind = TargetKind.ISLAND,
            code = code
        )
    }
}

/**
 * A change he has started but not sent: the target is chosen, and the app is asking
 * the questions that target needs, one tap each.
 */
data class PendingChange(
    val target: ChangeTarget,
    val teamKey: String? = null,
    val fill: Fill? = null,
    val step: ChangeStep = ChangeStep.FILL
) {
    val mode: GameMode? get() = target.modeKey?.let { ModeCatalog.byKey(it) }

    /**
     * Fill only means something from a duo up, and never on an island. A solo
     * match has no teammates, so the fill step does not exist there.
     */
    val hasFillStep: Boolean
        get() = !target.isIsland && teamKey != null && teamKey != TeamSize.SOLO.key

    /** [target] and [teamKey] as one spoken phrase, for the question. */
    val spoken: String get() = listOfNotNull(target.name, teamKey).joinToString(", ")

    /** Fill is chosen, so the next question is privacy. */
    fun withFill(choice: Fill): PendingChange = copy(fill = choice, step = ChangeStep.PRIVACY)
}

/**
 * The pure part of the shell's state: which tab is open, whether a mode is
 * asking for a team size, and the change waiting for its next answer.
 *
 * The screen draws this; the tests check it.
 */
data class ShellState(
    val tab: ShellTab = ShellTabs.default,
    val modeQuery: String = "",
    val choosingTarget: ChangeTarget? = null,
    val pendingChange: PendingChange? = null
) {
    /** Open a tab. A team-size question belongs to the dialog, not to a tab. */
    fun open(newTab: ShellTab): ShellState =
        copy(tab = newTab, choosingTarget = null, pendingChange = null)

    /** Ask for a team size after a target was picked. */
    fun choose(target: ChangeTarget): ShellState = copy(choosingTarget = target)

    /** Ask for a team size for one of the app's own modes, by key. */
    fun choose(modeKey: String): ShellState =
        ModeCatalog.byKey(modeKey)?.let { choose(ChangeTarget.playlist(it)) } ?: this

    /** The mode whose team size is being asked for, if any. */
    val choosingMode: GameMode?
        get() = choosingTarget?.modeKey?.let { ModeCatalog.byKey(it) }

    /** The key of the mode being asked for, if any. */
    val choosingModeKey: String?
        get() = choosingTarget?.modeKey

    /** Stop asking for a team size. */
    fun stopChoosing(): ShellState = copy(choosingTarget = null)

    /**
     * The team size was chosen. A solo target has no fill step, so it asks privacy
     * next; every other target asks fill first.
     */
    fun startChange(teamKey: String?): ShellState {
        val target = choosingTarget ?: return this
        val pending = PendingChange(target = target, teamKey = teamKey)
        return copy(
            choosingTarget = null,
            pendingChange = if (pending.hasFillStep) pending else pending.copy(step = ChangeStep.PRIVACY)
        )
    }

    /** An island was picked: privacy is its only step, and fill is never asked. */
    fun startIslandChange(target: ChangeTarget): ShellState = copy(
        choosingTarget = null,
        pendingChange = PendingChange(target = target, step = ChangeStep.PRIVACY)
    )

    /** A fill answer, and the privacy question next. */
    fun withFill(fill: Fill): ShellState = copy(pendingChange = pendingChange?.withFill(fill))

    /** Stop the change, and send nothing. */
    fun stopChange(): ShellState = copy(pendingChange = null)
}
