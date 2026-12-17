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

    /**
     * The tab that carries the selected state in the bar. The Shop is reached
     * from Home and is not in the bar, so Home stays selected while the Shop is open.
     */
    fun barSelection(tab: ShellTab): ShellTab = if (tab == ShellTab.SHOP) ShellTab.HOME else tab

    /** Every tab, for the tests and for the router. */
    val all: List<ShellTab> = ShellTab.values().toList()

    val default: ShellTab = ShellTab.HOME

    /**
     * The mode the live party names, from a playlist code or the words a status
     * line used. A code or a name that says Reload is Reload, one that says Battle
     * Royale or Zero Build is Battle Royale, and anything else is another mode.
     * No mode name is typed into this app: these are words read in a reply.
     */
    fun modeOf(code: String?, words: String? = null): PlayMode {
        val text = (code.orEmpty() + " " + words.orEmpty()).lowercase(Locale.US)
        return when {
            text.contains("reload") -> PlayMode.RELOAD
            text.contains("br") || text.contains("battle royale") ||
                text.contains("nobuild") || text.contains("blitz") ||
                text.contains("zero build") -> PlayMode.BATTLE_ROYALE
            else -> PlayMode.OTHER
        }
    }
}

/** The question a change is asking, in his order: fill first, then privacy. */
enum class ChangeStep { FILL, PRIVACY }

/**
 * What he is changing: a playlist row.
 *
 * A playlist asks the mode, the team size, fill (from a duo up) and privacy.
 *
 * [teams] is the list the target's own data offers. A search row whose record
 * names no team size offers none, and none is guessed.
 */
data class ChangeTarget(
    val name: String,
    val kind: TargetKind,
    val code: String? = null,
    val teams: List<TeamSize> = emptyList()
) {

    /** The sentence said before the controls: `Zero Build, a playlist.` */
    val kindSpoken: String get() = ChangeVoice.kind(name, kind)

    companion object {
        /** A search row. Its own record decides the team sizes it offers. */
        fun row(row: SearchRow): ChangeTarget = ChangeTarget(
            name = row.title,
            kind = TargetKind.PLAYLIST,
            code = row.code,
            teams = row.teams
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
    val step: ChangeStep = ChangeStep.FILL,
    /** True when Fill was reopened for a shortcut: after the answer the change sends at once. */
    val fillOnly: Boolean = false
) {
    /**
     * Fill only means something from a duo up. A solo match has no teammates, so
     * the fill step does not exist there.
     */
    val hasFillStep: Boolean
        get() = teamKey != null && teamKey != TeamSize.SOLO.key

    /** [target] and [teamKey] as one spoken phrase, for the question. */
    val spoken: String
        get() = listOfNotNull(
            target.name,
            teamKey?.let { key -> TeamSize.byKey(key)?.label ?: ChangeVoice.teamWord(key) }
        ).joinToString(", ")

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

    /** The link code of the mode being asked for, if any. */
    val choosingCode: String?
        get() = choosingTarget?.code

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

    /** A fill answer, and the privacy question next. */
    fun withFill(fill: Fill): ShellState = copy(pendingChange = pendingChange?.withFill(fill))

    /** Ask Fill for [pending] again, keeping the target and team so the change can finish. */
    fun askFill(pending: PendingChange): ShellState =
        copy(choosingTarget = null, pendingChange = pending.copy(step = ChangeStep.FILL, fillOnly = true))

    /** Stop the change, and send nothing. */
    fun stopChange(): ShellState = copy(pendingChange = null)
}
