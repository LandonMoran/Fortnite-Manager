package com.fortnitecloudsync.data

/**
 * The eight tabs, in the order he asked for. There are no other tabs.
 *
 * [label] is drawn. [spoken] is what TalkBack says for the tab itself: the plain
 * name, and nothing else. The tab control already carries the role "tab" and its
 * selected state, so a name that ended in "tab" was heard as "Settings tab, tab".
 *
 * The quests are not a tab: they are one section inside the Battle Pass.
 */
enum class ShellTab(val label: String, val spoken: String) {
    SETTINGS("Settings", "Settings"),
    LOCKER("Locker", "Locker"),
    SHOP("Shop", "Shop"),
    PROGRESS("Progress", "Progress"),
    BATTLE_PASS("Battle Pass", "Battle Pass"),
    SPRITES("Sprites", "Sprites"),
    PARTY("Party", "Party"),
    PRESENCE("Presence", "Presence")
}

object ShellTabs {
    val all: List<ShellTab> = ShellTab.values().toList()
    val default: ShellTab = ShellTab.SETTINGS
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
