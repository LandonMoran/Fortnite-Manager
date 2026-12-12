package com.fortnitecloudsync.data

/**
 * One Sprite he owns, as the Sprites tab speaks it: one sentence, and the key the
 * answer used. The key is never drawn and never said; it keeps the row stable.
 */
data class OwnedSpriteLine(
    val key: String,
    val sentence: String
)

/**
 * Everything the Sprites tab draws about his own Sprites.
 *
 * The season's list is not here: it is the same every time and lives in the
 * progress module, so the screen can draw it under his Sprites on every answer,
 * including a refused one.
 */
data class OwnedSpritesUiState(
    val loaded: Boolean = false,
    val busy: Boolean = false,
    /** `Sprites you own, 2 Sprites`, or empty before the first answer. */
    val heading: String = "",
    val lines: List<OwnedSpriteLine> = emptyList(),
    /** `210 Sprite Dust.`, or empty when the answer carried no count. */
    val dustLine: String = "",
    /** `Your starter Sprite is the Fire Sprite.`, or empty when none was named. */
    val starterLine: String = "",
    /** One sentence said once, such as a failure. */
    val notice: String = "",
    val noticeId: Long = 0L
)

/** Every Sprites action the screen can take. The screen only draws and calls these. */
data class OwnedSpritesActions(
    val load: () -> Unit = {},
    val refresh: () -> Unit = {}
)
