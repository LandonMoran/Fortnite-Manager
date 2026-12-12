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
 * A change he has started but not sent: the mode and team size are chosen, and
 * the app is asking fill, then privacy, one tap each.
 */
data class PendingChange(
    val modeKey: String,
    val teamKey: String,
    val fill: Fill? = null,
    val step: ChangeStep = ChangeStep.FILL,
    val island: Boolean = false
) {
    val mode: GameMode? get() = ModeCatalog.byKey(modeKey)

    /** [mode] and [teamKey] as one spoken phrase, for the question. */
    val spoken: String get() = "${mode?.name ?: modeKey}, $teamKey"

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
    val choosingModeKey: String? = null,
    val pendingChange: PendingChange? = null
) {
    /** Open a tab. A team-size question belongs to the dialog, not to a tab. */
    fun open(newTab: ShellTab): ShellState =
        copy(tab = newTab, choosingModeKey = null, pendingChange = null)

    /** Ask for a team size after a mode was picked. */
    fun choose(modeKey: String): ShellState = copy(choosingModeKey = modeKey)

    /** The mode whose team size is being asked for, if any. */
    val choosingMode: GameMode?
        get() = choosingModeKey?.let { ModeCatalog.byKey(it) }

    /** Stop asking for a team size. */
    fun stopChoosing(): ShellState = copy(choosingModeKey = null)

    /** The team size was chosen: ask fill next. */
    fun startChange(modeKey: String, teamKey: String, island: Boolean = false): ShellState =
        copy(
            choosingModeKey = null,
            pendingChange = PendingChange(modeKey, teamKey, island = island)
        )

    /** A fill answer, and the privacy question next. */
    fun withFill(fill: Fill): ShellState = copy(pendingChange = pendingChange?.withFill(fill))

    /** Stop the change, and send nothing. */
    fun stopChange(): ShellState = copy(pendingChange = null)
}
