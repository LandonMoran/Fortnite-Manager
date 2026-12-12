package com.fortnitecloudsync.data

/**
 * The sentences for one change, in the order he hears them.
 *
 * Every sentence is short and says one thing: the state before the change, then
 * what the party holds after it. A part that did not hold is named with the part
 * that did, so a half change is never reported as a whole one.
 *
 * No sentence ever says an option name. "Fill" and "no fill" are the words.
 */
object ChangeVoice {

    /**
     * Which kind of target he picked, said before the controls:
     * `Zero Build, a playlist.` or `Star Wars Droid Tycoon, a Creative island.`
     */
    fun kind(name: String, kind: TargetKind): String = sentence("$name, ${kind.spoken}")

    /**
     * The state before anything is sent: `Now: Zero Build, Solo, no fill.`
     *
     * A target with no fill says none: `Now: Zero Build, Solo.`
     */
    fun now(state: PartyNow): String = sentence(
        "Now: ${state.modeName}, ${state.teamWord}" + fillPart(state.fill)
    )

    /**
     * What the party holds after the change: `Zero Build, Squad, fill on.` A
     * target with no fill is written the same way, without the fill words.
     */
    fun after(state: PartyNow): String = sentence(
        "${state.modeName}, ${state.teamWord}" + fillPart(state.fill)
    )

    /**
     * A change where some parts held and some did not.
     *
     * `Mode and team size held, but fill did not. The party says Zero Build,
     * Squad, fill on.`
     */
    fun partial(held: List<String>, missed: List<String>, state: PartyNow): String {
        val kept = joinParts(held)
        val lost = joinParts(missed)
        val head = when {
            kept.isBlank() -> "Nothing held; $lost did not."
            else -> "$kept held, but $lost did not."
        }
        return sentence(
            "$head The party says ${state.modeName}, ${state.teamWord}" + fillPart(state.fill)
        )
    }

    /** The party could not be read back after a change. */
    fun unconfirmed(): String =
        sentence("The change is not confirmed. The party could not be read back")

    /** An island made private. Only the party can join it. */
    fun islandPrivate(): String = "Island private: only your party can join."

    /** An island made public. */
    fun islandPublic(): String = "Island public: anyone can join your party."

    /** `, fill on` or `, no fill`; nothing at all when fill has no meaning here. */
    private fun fillPart(fill: Fill?): String = fill?.let { ", ${it.spoken}" } ?: ""

    /** One tidy sentence, with a capital letter and a full stop. */
    fun sentence(text: String): String {
        val tidy = text.split(" ").filter { it.isNotBlank() }.joinToString(" ")
        if (tidy.isBlank()) return ""
        val capital = tidy[0].uppercase() + tidy.substring(1)
        return if (capital.last() in ".!?") capital else "$capital."
    }

    private fun joinParts(parts: List<String>): String = when (parts.size) {
        0 -> ""
        1 -> parts[0]
        2 -> "${parts[0]} and ${parts[1]}"
        else -> parts.dropLast(1).joinToString(", ") + " and " + parts.last()
    }
}
