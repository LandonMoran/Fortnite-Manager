package com.fortnitecloudsync.locker

import java.util.Locale

/**
 * The words for a cosmetic, from its template id.
 *
 * The ids are file names: `AthenaCharacter:Character_LethalPoison`,
 * `AthenaPickaxe:Pickaxe_ID_190_GolfClub`. Reading one as it stands said
 * `character lethalpoison`, which is not a name anyone knows.
 *
 * Where a name comes from, in order:
 *
 *  1. the name the caller holds (the profile or the item catalogue the app read);
 *  2. `locker/cosmetic-names.txt`, a real name map generated from the public
 *     catalogue at https://fortnite-api.com/v2/cosmetics/br and committed to the
 *     repo, one line per item: lower-case template id, one tab, the display name;
 *  3. a sentence that says the name is not known.
 *
 * A file name is never spoken. There is no splitting of the id into words, because
 * a split id is still the file name.
 */
object CosmeticNames {

    /** Said when no source knows the item's name. Never followed by the id. */
    const val NO_NAME = "The name of this item is not known."

    private const val RESOURCE = "/locker/cosmetic-names.txt"

    /** Read once, on the first name asked for. */
    private val names: Map<String, String> by lazy { load() }

    private fun load(): Map<String, String> {
        val out = HashMap<String, String>(20_000)
        val stream = CosmeticNames::class.java.getResourceAsStream(RESOURCE) ?: return out
        stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                if (line.isBlank() || line.startsWith("#")) continue
                val tab = line.indexOf('\t')
                if (tab <= 0) continue
                val id = line.substring(0, tab).trim().lowercase(Locale.US)
                val name = line.substring(tab + 1).trim()
                if (id.isEmpty() || name.isEmpty()) continue
                out[id] = name
            }
        }
        return out
    }

    /**
     * The spoken name of one template id.
     *
     * [catalogueName] is a name the caller already read for this item, which wins
     * because it is the newest thing Epic said about it.
     */
    fun spoken(templateId: String, catalogueName: String? = null): String {
        val known = catalogueName?.trim().orEmpty()
        if (known.isNotEmpty()) return known
        val key = key(templateId)
        if (key.isEmpty()) return NO_NAME
        return names[key] ?: NO_NAME
    }

    /** The map key of a template id: lower case, with the type prefix kept. */
    fun key(templateId: String): String = templateId.trim().lowercase(Locale.US)

    /** How many names the committed map holds, for the log and the tests. */
    val knownNames: Int get() = names.size
}
