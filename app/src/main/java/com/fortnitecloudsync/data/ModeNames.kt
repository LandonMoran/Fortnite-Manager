package com.fortnitecloudsync.data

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
        names.clear()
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
    private fun modeName(pair: BattleRoyalePair): String = when (pair.game) {
        BattleRoyale.GAME_BLITZ -> "Blitz Royale"
        BattleRoyale.GAME_RELOAD -> "Reload"
        else -> if (pair.mode == BattleRoyaleMode.ZERO_BUILD) "Zero Build" else BattleRoyale.NAME
    }

    /** The name the live links read gave [code], or null when no read named it. */
    @Synchronized
    fun title(code: String?): String? =
        names[code?.trim().orEmpty()]?.takeIf { it.isNotBlank() }

    /** Forget every name. Tests call this; the app never needs to. */
    @Synchronized
    fun reset() {
        names.clear()
    }
}
