package com.fortnitecloudsync.data

/**
 * One Sprite he owns, as the Sprites tab speaks it: one sentence, and the key the
 * answer used. The key is never drawn and never said; it keeps the row stable.
 */
data class OwnedSpriteLine(
    val key: String,
    val sentence: String
)

/** One group of his Sprites under its heading: one Chapter and Season. */
data class OwnedSpriteGroupLine(
    val heading: String,
    val lines: List<OwnedSpriteLine>
)

/**
 * Everything the Sprites tab draws about his own Sprites.
 *
 * One read fills the screen: every Sprite he owns, in groups by Chapter and
 * Season, with no filter and no second view. A Sprite is never hidden because it
 * came from a past season, so nothing he has sits behind a control.
 *
 * The season's free catalogue is not here: it is the same every time and lives in
 * the progress module, so the screen can draw it under his Sprites on every
 * answer, including a refused one.
 */
data class OwnedSpritesUiState(
    val loaded: Boolean = false,
    val busy: Boolean = false,
    /** `Your Sprites, grouped by Chapter and Season.` */
    val heading: String = "",
    /** `2 Sprites in 1 group.` */
    val countLine: String = "",
    /** Every season's rows, one group per Chapter and Season. */
    val groups: List<OwnedSpriteGroupLine> = emptyList(),
    /** `210 Sprite Dust.`, or empty when the answer carried no count. */
    val dustLine: String = "",
    /** `Your starter Sprite is the Fire Sprite.`, or empty when none was named. */
    val starterLine: String = "",
    /** How many Sprites he owns, and how many groups they form. */
    val totalCount: Int = 0,
    val groupCount: Int = 0,
    /**
     * The level ceiling the read gave, or null when it gave none. Null means the
     * tab says the ceiling is not known.
     */
    val levelCap: Int? = null,
    /** One sentence said once, such as a failure. */
    val notice: String = "",
    val noticeId: Long = 0L
)

/** Every Sprites action the screen can take. The screen only draws and calls these. */
data class OwnedSpritesActions(
    val load: () -> Unit = {},
    val refresh: () -> Unit = {}
)
