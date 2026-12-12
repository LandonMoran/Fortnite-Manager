package com.fortnitecloudsync.data

/**
 * The eight tabs, in the order he asked for. There are no other tabs.
 *
 * [label] is drawn. [spoken] is what TalkBack says for the tab itself, and it ends
 * in "tab" so the control is named as a tab.
 *
 * The quests are not a tab: they are one section inside the Battle Pass. The
 * Sprites tab is a reference list, because Epic keeps his Sprite collection, his
 * Sprite Dust and his Gizmos outside the profiles this app reads.
 */
enum class ShellTab(val label: String, val spoken: String) {
    SETTINGS("Settings", "Settings tab"),
    LOCKER("Locker", "Locker tab"),
    SHOP("Shop", "Shop tab"),
    PROGRESS("Progress", "Progress tab"),
    BATTLE_PASS("Battle Pass", "Battle Pass tab"),
    SPRITES("Sprites", "Sprites tab"),
    PARTY("Party", "Party tab"),
    PRESENCE("Presence", "Presence tab")
}

object ShellTabs {
    val all: List<ShellTab> = ShellTab.values().toList()
    val default: ShellTab = ShellTab.SETTINGS
}

/**
 * The pure part of the shell's state: which tab is open, and whether a mode is
 * asking for a team size. The screen draws this; the tests check it.
 */
data class ShellState(
    val tab: ShellTab = ShellTabs.default,
    val modeQuery: String = "",
    val choosingModeKey: String? = null
) {
    /** Open a tab. A team-size question belongs to the dialog, not to a tab. */
    fun open(newTab: ShellTab): ShellState = copy(tab = newTab, choosingModeKey = null)

    /** Ask for a team size after a mode was picked. */
    fun choose(modeKey: String): ShellState = copy(choosingModeKey = modeKey)

    /** The mode whose team size is being asked for, if any. */
    val choosingMode: GameMode?
        get() = choosingModeKey?.let { ModeCatalog.byKey(it) }

    /** Stop asking for a team size. */
    fun stopChoosing(): ShellState = copy(choosingModeKey = null)
}
