package com.fortnitecloudsync.data

import com.fortnitecloudsync.sprites.SpritesText as SpriteWords

/**
 * One Sprite he owns, as the Sprites tab speaks it: one sentence, and the key the
 * answer used. The key is never drawn and never said; it keeps the row stable.
 */
data class OwnedSpriteLine(
    val key: String,
    val sentence: String
)

/** One group of his Sprites under its heading, in the all-seasons view. */
data class OwnedSpriteGroupLine(
    val heading: String,
    val lines: List<OwnedSpriteLine>
)

/**
 * Everything the Sprites tab draws about his own Sprites.
 *
 * One read fills both views. [lines] is this season's Sprites, [groups] is every
 * season, and [showAll] says which one is on screen. Switching between them reads
 * nothing: the pictures are the same read.
 *
 * The season's free catalogue is not here: it is the same every time and lives in
 * the progress module, so the screen can draw it under his Sprites on every
 * answer, including a refused one.
 */
data class OwnedSpritesUiState(
    val loaded: Boolean = false,
    val busy: Boolean = false,
    /** True when the all-seasons view is on screen. */
    val showAll: Boolean = false,
    /** `Your Sprites, Infinite Season 1.` */
    val heading: String = "",
    /** `0 of the season's 10.` */
    val countLine: String = "",
    /** This season's rows. */
    val lines: List<OwnedSpriteLine> = emptyList(),
    /** One line for his Sprites of other seasons, so none is invisible. */
    val otherLine: String = "",
    /** Every season's rows, one group per season and Epic's dropped ones last. */
    val groups: List<OwnedSpriteGroupLine> = emptyList(),
    /** The one control, named for what it does next. */
    val toggleLabel: String = SpriteWords.SHOW_ALL,
    /** `210 Sprite Dust.`, or empty when the answer carried no count. */
    val dustLine: String = "",
    /** `Your starter Sprite is the Fire Sprite.`, or empty when none was named. */
    val starterLine: String = "",
    /** How many Sprites he owns, and how many groups the all view holds. */
    val totalCount: Int = 0,
    val groupCount: Int = 0,
    /** One sentence said once, such as a failure. */
    val notice: String = "",
    val noticeId: Long = 0L
)

/** Every Sprites action the screen can take. The screen only draws and calls these. */
data class OwnedSpritesActions(
    val load: () -> Unit = {},
    val refresh: () -> Unit = {},
    /** Show every season, or this season only. No network call. */
    val toggleAll: () -> Unit = {}
)
