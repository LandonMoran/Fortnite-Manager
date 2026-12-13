package com.fortnitecloudsync.sprites

/** One group of his Sprites under the heading he hears, in the all-seasons view. */
data class SpriteGroup(val heading: String, val sprites: List<SpriteFact>)

/**
 * The view that opens: this season's Sprites, or every Sprite when the season is
 * not known.
 *
 * [otherLine] is one sentence that keeps the Sprites of other seasons from being
 * invisible in this view, so `0 of the season's 10.` is never the whole answer.
 */
data class SeasonView(
    val heading: String,
    val countLine: String,
    val sprites: List<SpriteFact>,
    val otherLine: String
)

/**
 * The two views of one read.
 *
 * Both views read the same [SpriteReading]: the filter is a display choice, so a
 * second view never makes a second inventory call. A Sprite the catalogue does
 * not list keeps its place: this season it is not shown, and in the all-seasons
 * view it is the last group, [SpritesText.UNLISTED_GROUP], named in plain words
 * from its key.
 */
object SpriteViews {

    /** This season only. */
    fun season(reading: SpriteReading): SeasonView {
        val code = reading.currentSeasonCode
        if (code == null) {
            // The catalogue did not say which season is this one, so nothing he
            // owns may be filtered out and no season is claimed.
            return SeasonView(
                heading = SpritesText.plainHeading(),
                countLine = SpritesText.totalCount(reading.sprites.size),
                sprites = reading.sprites,
                otherLine = ""
            )
        }
        val mine = reading.sprites.filter { it.seasonCode.equals(code, ignoreCase = true) }
        val others = reading.sprites.size - mine.size
        return SeasonView(
            heading = SpritesText.heading(reading.currentSeasonName),
            countLine = SpritesText.seasonCount(mine.size, reading.seasonTotal),
            sprites = mine,
            otherLine = if (mine.isEmpty() && others > 0) SpritesText.others(others) else ""
        )
    }

    /**
     * Every season, newest first, and Epic's dropped Sprites in the last group.
     * A season's place comes from the catalogue's own dex numbers, so the newest
     * season is the one with the highest number and no order is typed in.
     */
    fun all(reading: SpriteReading): List<SpriteGroup> {
        val grouped = LinkedHashMap<String, MutableList<SpriteFact>>()
        val unlisted = ArrayList<SpriteFact>()
        for (sprite in reading.sprites) {
            val code = sprite.seasonCode
            if (code.isNullOrBlank()) {
                unlisted.add(sprite)
            } else {
                grouped.getOrPut(code.uppercase()) { ArrayList() }.add(sprite)
            }
        }
        val groups = ArrayList<SpriteGroup>()
        val order = grouped.entries.sortedByDescending { entry ->
            entry.value.mapNotNull { it.dexNumber }.maxOrNull() ?: Int.MIN_VALUE
        }
        for ((_, sprites) in order) {
            val label = sprites.firstOrNull()?.seasonLabel ?: SpriteSeasons.UNKNOWN_LABEL
            groups.add(SpriteGroup(SpritesText.groupHeading(label, sprites.size), sprites))
        }
        if (unlisted.isNotEmpty()) {
            // An unlisted Sprite is only "no longer listed" when the catalogue
            // answered. When it did not answer, the app knows nothing about it.
            val label = if (reading.catalogueRead) {
                SpritesText.UNLISTED_GROUP
            } else {
                SpritesText.CATALOGUE_UNKNOWN_GROUP
            }
            groups.add(SpriteGroup(SpritesText.groupHeading(label, unlisted.size), unlisted))
        }
        return groups
    }
}
