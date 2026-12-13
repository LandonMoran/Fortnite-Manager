package com.fortnitecloudsync.locker

import java.util.Locale

/**
 * The words for a cosmetic, from its template id.
 *
 * The ids are file names: `AthenaCharacter:character_lethalpoison`,
 * `AthenaPickaxe:pickaxe_id_190_golfclub`, `AthenaDance:eid_floss`. Reading one
 * as it stands said `character lethalpoison` or `190 golfclub`, which is not a
 * name anyone knows.
 *
 * The lookup order is: the small table of real names the app carries, then the
 * id split into readable words with the type, the underscore and any leading
 * number dropped. When neither gives words, the answer says the app has no name
 * for it, rather than reading a file name out.
 *
 * A full table of every cosmetic is not in the app. What is here is honest: a
 * real name when the app holds one, plain words otherwise, and never a colon.
 */
object CosmeticNames {

    /** Said only when the id yields no words at all. */
    const val NO_NAME = "An item with no name in this app"

    /**
     * Real names for the cosmetics the app has met. Every key is the part after
     * the type prefix, in lower case, as the lockers send it.
     */
    private val KNOWN: Map<String, String> = mapOf(
        "character_lethalpoison" to "Lethal Poison",
        "pickaxe_id_190_golfclub" to "Golf Club",
        "eid_floss" to "Floss",
        "eid_breakboy" to "Break Boy",
        "backpack_banana" to "Banana Backpack"
    )

    /** The spoken name of one template id. Never a code, never a file name. */
    fun spoken(templateId: String): String {
        val trimmed = templateId.trim()
        if (trimmed.isEmpty()) return NO_NAME
        val bare = trimmed.substringAfter(':', trimmed).lowercase(Locale.US)
        KNOWN[bare]?.let { return it }

        val words = bare
            .replace('_', ' ')
            .replace('-', ' ')
            .split(' ')
            .filter { it.isNotBlank() }
            // `190 golfclub` starts with the game's own number, which is not a
            // word he can use, so it is dropped.
            .dropWhile { token -> token.all { it.isDigit() } }
        if (words.isEmpty()) return NO_NAME
        val spoken = words.joinToString(" ") { word ->
            word.replaceFirstChar { it.uppercase(Locale.US) }
        }
        // A single blob such as `lethalpoison` is still a file name, not a name.
        if (words.size == 1 && spoken.length > 12) return NO_NAME
        return spoken
    }
}
