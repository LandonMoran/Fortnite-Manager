package com.fortnitecloud.discovery

/**
 * The modes a blind player is most likely to want, with the link code that selects each one.
 *
 * These codes are the ones the live client accepts as a launch link. `teamSize` is the number of
 * players in one team; `0` means the code is a mode set (Battle Royale, Reload) whose team size
 * comes from the variant under it.
 *
 * The two Blitz Royale duo and squad codes follow the solo code's pattern:
 * `playlist_forbiddenfruitnobuildbr` + `duo` / `squad`.
 */
data class EpicMode(
    val name: String,
    val code: String,
    val teamSize: Int,
)

object EpicModes {
    const val BATTLE_ROYALE = "experience_br"
    const val ZERO_BUILD_SOLO = "playlist_nobuildbr_solo"
    const val ZERO_BUILD_DUO = "playlist_nobuildbr_duo"
    const val ZERO_BUILD_SQUAD = "playlist_nobuildbr_squad"
    const val RELOAD = "experience_reload"
    const val BLITZ_ROYALE_SOLO = "playlist_forbiddenfruitnobuildbrsolo"
    const val BLITZ_ROYALE_DUO = "playlist_forbiddenfruitnobuildbrduo"
    const val BLITZ_ROYALE_SQUAD = "playlist_forbiddenfruitnobuildbrsquad"

    /** Epic's main modes, in the order the lobby lists them. */
    val all: List<EpicMode> = listOf(
        EpicMode("Battle Royale", BATTLE_ROYALE, 0),
        EpicMode("Zero Build", ZERO_BUILD_SOLO, 1),
        EpicMode("Zero Build", ZERO_BUILD_DUO, 2),
        EpicMode("Zero Build", ZERO_BUILD_SQUAD, 4),
        EpicMode("Reload", RELOAD, 0),
        EpicMode("Blitz Royale", BLITZ_ROYALE_SOLO, 1),
        EpicMode("Blitz Royale", BLITZ_ROYALE_DUO, 2),
        EpicMode("Blitz Royale", BLITZ_ROYALE_SQUAD, 4),
    )

    /** Other names a player says for a mode. Keys are lower case. */
    private val synonyms: Map<String, List<String>> = mapOf(
        "br" to listOf("battle royale"),
        "battle" to listOf("battle royale"),
        "zb" to listOf("zero build"),
        "nobuild" to listOf("zero build"),
        "no build" to listOf("zero build"),
        "blitz" to listOf("blitz royale"),
        "reload" to listOf("reload"),
    )

    /**
     * The team size each spoken word names. No mode carries `solo`, `duo`, `trio`
     * or `squad` in its name, so a search on one of those words found nothing and
     * he heard an empty list for a mode he can name.
     */
    private val teamWords: Map<String, Int> = mapOf(
        "solo" to 1,
        "duo" to 2,
        "trio" to 3,
        "squad" to 4,
    )

    fun byCode(code: String): EpicMode? = all.firstOrNull { it.code == code }

    /** The modes whose name matches [query], for use with no network at all. */
    fun search(query: String): List<EpicMode> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return all
        // `solo`, `duo`, `trio` and `squad` name a team size, not a mode name, so
        // every mode of that size is found. `trio` finds nothing, because Epic
        // has no mode with three players per team.
        teamWords[needle]?.let { size -> return all.filter { it.teamSize == size } }
        val names = synonyms[needle].orEmpty() + needle
        return all.filter { mode ->
            val name = mode.name.lowercase()
            // Match the name, a synonym, or the whole code. A code part is too loose: "nobuild"
            // would then find Blitz Royale as well as Zero Build.
            names.any { name.contains(it) } || mode.code.equals(needle, ignoreCase = true)
        }
    }
}
