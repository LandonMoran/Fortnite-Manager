package com.fortnitecloudsync.data

/**
 * The name of each playlist code, as Fortnite's own Discover reply last gave it.
 *
 * The party record carries a playlist code and no name, so the only name the app
 * may say is one Epic sent. Nothing is typed in here: a code that no reply named
 * is unknown, and the party line says the mode is not known instead of guessing.
 */
object DiscoverNames {

    private val names = LinkedHashMap<String, String>()

    /** Keep every named row of one read, so the party line can name its code. */
    @Synchronized
    fun remember(panels: List<DiscoverPanel>) {
        names.clear()
        for (panel in panels) {
            for (row in panel.rows) {
                val title = row.title.trim()
                if (row.code.isBlank()) continue
                if (title.isEmpty() || title == DiscoverList.UNNAMED_ROW) continue
                names[row.code] = title
            }
        }
    }

    /** The name Epic gave [code], or null when no reply named it. */
    @Synchronized
    fun title(code: String?): String? =
        names[code?.trim().orEmpty()]?.takeIf { it.isNotBlank() }

    /** Forget every name. Tests call this; the app never needs to. */
    @Synchronized
    fun reset() {
        names.clear()
    }
}
