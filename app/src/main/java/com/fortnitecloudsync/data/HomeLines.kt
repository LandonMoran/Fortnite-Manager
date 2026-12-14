package com.fortnitecloudsync.data

/**
 * The five lines Home says, in the order he asked for: level, XP, the mode, the
 * connection, then the party at a glance.
 *
 * Every line is a full sentence, and every line says only what was read. A value
 * that did not arrive says so; it is never filled in from a remembered mode or a
 * guess. The level is a plain number with no cap: `Level 23.`, never `23 of 200`.
 *
 * This is plain Kotlin, so the order and the words are tested without a screen.
 */
object HomeLines {

    /** Said for a value that has not been read yet. */
    const val NOT_READ = "Not read yet."

    /**
     * `Level 23.` from the profile's own text, then how old the read is, in the
     * same words the Quests tab uses: `Level 23. Updated 4 minutes ago.` A cap in
     * the text (`23 of 200`) is removed: he asked for the plain number, because the
     * cap is not a fact he can act on.
     *
     * The age is said because the level and the XP come from one read, and that
     * read can be an hour old. A blank age adds nothing: the line then says only
     * what it knows.
     */
    fun level(text: String, age: String = ""): String {
        val digits = Regex("[0-9][0-9,]*").find(text)?.value
        if (digits.isNullOrBlank()) return "The level is not read yet."
        val line = "Level $digits."
        val said = age.trim()
        return if (said.isBlank()) line else "$line $said"
    }

    /** `XP, 39,398.` from the profile's own number. */
    fun xp(text: String): String {
        val digits = Regex("[0-9][0-9,]*").find(text)?.value ?: return "The XP is not read yet."
        return "XP, $digits."
    }

    /**
     * The mode line, from the live party and from nowhere else.
     *
     * The party's own line already holds the facts: the playlist, the team size
     * and fill, for example `Mode, Zero Build Solos, fill.` The first sentence
     * that begins with `Mode,` is the one said here. When the party names no mode
     * the line says so; when he is in no party at all it says `Mode, not in a party.`
     */
    fun mode(statusLine: String, inParty: Boolean, partyRead: Boolean): String {
        val said = sentences(statusLine).firstOrNull { it.startsWith("Mode,", ignoreCase = true) }
        if (said != null) return said
        if (!inParty && partyRead) return "Mode, not in a party."
        if (!partyRead) return "The mode is not read from the party yet."
        return "Mode, not known from the party."
    }

    /** The connection line, as the connection service holds it. */
    fun connection(text: String): String =
        text.trim().ifBlank { ConnectionLine.NOT_CONNECTED }

    /** `Party, 3 players. You are the leader.` A party of one has its own words. */
    fun party(count: Int?, leader: Boolean?, read: Boolean): String {
        if (!read || count == null) return "The party is not read yet."
        if (count <= 0) return "Party, no players in it."
        val size = if (count == 1) "1 player." else "$count players."
        val role = when (leader) {
            true -> " You are the leader."
            false -> " You are not the leader."
            null -> ""
        }
        return "Party, $size$role"
    }

    /**
     * The five lines, in this order. Nothing is dropped and nothing is added, so
     * TalkBack reads Home from the top in the order he asked for.
     */
    fun all(
        levelText: String,
        xpText: String,
        statusLine: String,
        connectionLine: String,
        partyRead: Boolean,
        inParty: Boolean,
        partyCount: Int?,
        leader: Boolean?,
        /** `Updated 4 minutes ago.` The age of the read, in the Quests tab's words. */
        ageText: String = ""
    ): List<String> = listOf(
        level(levelText, ageText),
        xp(xpText),
        mode(statusLine, inParty, partyRead),
        connection(connectionLine),
        party(partyCount, leader, partyRead)
    )

    /**
     * One row of the Change the mode picker.
     *
     * The team sizes in it are the app's own typed list, not Epic's live mode
     * list, so the row says whose list it is. A row that said `Team sizes: Solo,
     * Duo` alone read as a fact from Epic.
     */
    fun modePickerRow(name: String, teams: List<String>): String =
        "$name. This app's own list of team sizes: " +
            teams.joinToString(", ") +
            ". Choose it, then choose the team size."

    /** Every sentence in one text, each with its full stop kept. */
    private fun sentences(text: String): List<String> = text
        .split(Regex("(?<=[.!?])\\s+"))
        .map { it.trim() }
        .filter { it.isNotBlank() }
}
