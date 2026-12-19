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

    /** The kind of target he picked, said before the controls: `Zero Build, a playlist.` */
    fun kind(name: String, kind: TargetKind): String = sentence("$name, ${kind.spoken}")

    /**
     * The state before anything is sent: `Now: Zero Build, Solo, no fill.`
     *
     * A target with no fill says none: `Now: Zero Build, Solo.` A party whose
     * record names no mode says so: no remembered mode stands in for it.
     */
    fun now(state: PartyNow): String {
        val mode = if (state.modeName.isBlank()) {
            "the party does not name a mode"
        } else {
            state.modeName + state.teamWord.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty()
        }
        return sentence("Now: $mode${fillPartFor(state)}")
    }

    /**
     * What the tap will change, said before anything is sent:
     * `Zero Build, Squads, No fill. Sending that now.`
     *
     * The mode, the team size and Fill or No Fill are all named here, so he hears
     * the whole change before it goes.
     */
    fun willChange(request: ChangeRequest): String {
        val team = teamWord(request.teamKey)
        // A solo target has no fill step, so it never says a fill value.
        val fill = if (isSolo(request.teamKey)) "" else fillPart(request.fill)
        return sentence("${request.modeName}, $team$fill. Sending that now")
    }

    /** A team key in the word he hears: `solo` -> `Solo`, `squad` -> `Squads`. */
    fun teamWord(teamKey: String?): String = when (teamKey?.trim()?.lowercase()) {
        "solo" -> "Solo"
        "duo" -> "Duo"
        "trio" -> "Trio"
        "squad" -> "Squads"
        "stack" -> "Six Stack"
        null, "" -> "a team size the party did not say"
        else -> teamKey.trim().replaceFirstChar { it.uppercase() }
    }

    /** `Fill on` or `No fill`; `Fill not known` when nothing was read. */
    fun fillWord(fill: Fill?): String = when (fill) {
        Fill.ON -> "Fill on"
        Fill.OFF -> "No fill"
        null -> "Fill not known"
    }

    /**
     * What the party holds after the change: `Zero Build, Squad, fill on.` A
     * target with no fill is written the same way, without the fill words.
     */
    fun after(state: PartyNow): String {
        val mode = if (state.modeName.isBlank()) {
            "the party does not name a mode"
        } else {
            state.modeName + state.teamWord.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty()
        }
        return sentence(mode.replaceFirstChar { it.uppercase() } + fillPartFor(state))
    }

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
            kept.isBlank() ->
                "Nothing held. ${lost.replaceFirstChar { it.uppercase() }} did not change."
            else -> "$kept held, but $lost did not."
        }
        val modeParts = listOf(state.modeName.trim(), state.teamWord.trim())
            .filter { it.isNotBlank() }
        val what = if (modeParts.isEmpty()) {
            "the party does not name a mode"
        } else {
            modeParts.joinToString(", ")
        }
        return sentence("$head The party says $what${fillPartFor(state)}")
    }

    /** The party record did not show the new mode in time, or could not be read back. */
    fun unconfirmed(): String =
        sentence("The change is not confirmed yet. Refresh the party to check")

    /**
     * `, fill on`, `, no fill`, or `, fill not known`. Nothing at all only when the
     * caller says fill has no meaning here: a null from a read is not "no fill”.
     */
    private fun fillPart(fill: Fill?): String = when (fill) {
        Fill.ON -> ", fill on"
        Fill.OFF -> ", no fill"
        null -> ", fill not known"
    }

    /** Fill is left out only where it has no meaning: no team size, or Solo. */
    private fun fillPartFor(state: PartyNow): String =
        if (state.teamWord.isBlank() || isSoloState(state)) "" else fillPart(state.fill)

    private fun isSolo(teamKey: String?): Boolean =
        teamKey?.trim()?.equals("solo", ignoreCase = true) == true

    private fun isSoloState(state: PartyNow): Boolean =
        isSolo(state.teamKey) || state.teamWord.trim().equals("Solo", ignoreCase = true)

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
