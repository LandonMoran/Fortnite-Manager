package com.fortnitecloudsync.data

import java.util.Locale

/**
 * The mode names the live links read gave, used by the party line.
 *
 * The party record carries a playlist code and no name, so the only name the app
 * may say is one Epic's links reply named. Nothing is typed in here: a code that
 * no read named is unknown, and the party line says the mode is not known.
 */
object ModeNames {

    private val names = LinkedHashMap<String, String>()

    /** Keep every name of one links read, so the party line can name its code. */
    @Synchronized
    fun remember(pairs: List<BattleRoyalePair>) {
        // Keep earlier names too: a saved Reload code from an old map is still
        // recognised as Reload after a refresh omits its mapping.
        for (pair in pairs) {
            if (pair.code.isNotBlank()) names[pair.code] = modeName(pair)
        }
        for ((key, name) in BattleRoyale.games) {
            if (key.isNotBlank()) names[key] = name
        }
        ModeNameCache.save(names)
    }

    /**
     * Put back the names of the last live read kept on the phone. Nothing is
     * overwritten by an empty file, and a live read still replaces every name.
     */
    @Synchronized
    fun restoreSaved() {
        for ((code, name) in ModeNameCache.load()) {
            if (code.isNotBlank() && name.isNotBlank() && !names.containsKey(code)) names[code] = name
        }
    }

    /** The names held now, for a test. */
    @Synchronized
    fun held(): Map<String, String> = LinkedHashMap(names)

    /** The mode name for one pair: Battle Royale, Reload or Blitz Royale and its play type. */
    private fun modeName(pair: BattleRoyalePair): String = BattleRoyale.modeName(pair.game, pair.mode)

    /**
     * The name the live links read gave [code], or null when no read named it.
     *
     * A party record can spell a link code with different capital letters than
     * the links reply did, so the lookup ignores case.
     */
    @Synchronized
    fun title(code: String?): String? {
        val key = code?.trim().orEmpty()
        if (key.isEmpty()) return null
        names[key]?.takeIf { it.isNotBlank() }?.let { return it }
        val lower = key.lowercase(Locale.US)
        return names.entries
            .firstOrNull { it.key.lowercase(Locale.US) == lower }
            ?.value
            ?.takeIf { it.isNotBlank() }
    }

    /** Forget every name. Tests call this; the app never needs to. */
    @Synchronized
    fun reset() {
        names.clear()
    }
}
