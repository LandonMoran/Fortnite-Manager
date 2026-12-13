package com.fortnitecloudsync.locker

// The game's own preset list, from GET /api/locker/v4/{deployment}/account/{id}/items.
//
// Proven live (2026-12-13, his own account): 41 presets, each with a
// `loadoutType` such as `CosmeticLoadout:LoadoutSchema_Character`, a
// `presetIndex` that restarts at one for every type, and a `displayName` that
// carries the number the game itself shows ("PRESET 96"). Two presets carried
// no `displayName`, and only those fall back to a number built from
// `presetIndex`.
//
// The list place is never said as the game's number: it is the last resort, and
// only when the reply gave neither a name nor an index.

/** One type's presets, in the game's own order, with a label his ear can use. */
data class PresetGroup(
    val loadoutType: String,
    val label: String,
    val presets: List<LockerPreset>
)

/** The words the preset list says. Full sentences, no ids, no codes. */
object PresetWords {

    /** Said when the preset list did not answer. */
    const val READ_FAILED = "The preset list could not be read."

    /**
     * The schema's readable name: everything after `LoadoutSchema_`, with the
     * underscore joins turned into spaces. `CosmeticLoadout:LoadoutSchema_Character`
     * says `Character`.
     */
    fun schemaLabel(loadoutType: String): String {
        val tail = loadoutType.substringAfterLast("LoadoutSchema_", loadoutType)
        val words = tail.replace('_', ' ').trim()
        return words.ifBlank { "Loadout" }
    }

    /** One line for the whole list: how many, over how many types. */
    fun countLine(groups: List<PresetGroup>): String {
        val total = groups.sumOf { it.presets.size }
        return when {
            total == 0 -> "The game has no saved presets."
            groups.size == 1 -> if (total == 1) {
                "1 preset, under ${groups.first().label}."
            } else {
                "$total presets, under ${groups.first().label}."
            }
            total == 1 -> "1 preset, under ${groups.size} types."
            else -> "$total presets, under ${groups.size} types."
        }
    }

    /** One line per type: its label and how many presets it holds. */
    fun groupLine(group: PresetGroup): String {
        val count = group.presets.size
        return if (count == 1) {
            "${group.label}, 1 preset."
        } else {
            "${group.label}, $count presets."
        }
    }
}

/**
 * The presets folded into their types.
 *
 * The order the game sent the types in is kept, and so is the order of their
 * presets, so a row's place matches what the list shows.
 */
fun List<LockerPreset>.byType(): List<PresetGroup> {
    val order = LinkedHashMap<String, MutableList<LockerPreset>>()
    for (preset in this) {
        order.getOrPut(preset.loadoutType) { mutableListOf() }.add(preset)
    }
    return order.map { (type, presets) ->
        PresetGroup(
            loadoutType = type,
            label = PresetWords.schemaLabel(type),
            presets = presets.sortedWith(
                compareBy({ it.presetIndex ?: Int.MAX_VALUE }, { it.displayName })
            )
        )
    }
}
