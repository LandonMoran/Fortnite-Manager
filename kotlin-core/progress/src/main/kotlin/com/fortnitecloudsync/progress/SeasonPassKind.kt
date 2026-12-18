package com.fortnitecloudsync.progress

import java.util.Locale

/**
 * The three passes the Passes screen can open, each with its own catalogue and
 * its own `AthenaSeason:` item in the athena profile.
 *
 * The routes are the ones https://fnapi.osirion.gg/openapi.json lists, and each
 * one is proved live on 2026-12-12:
 *
 *   br     GET /v1/season-passes/battle-pass?lang=en   200, 188,560 bytes
 *   juno   GET /v1/season-passes/lego-pass?lang=en     200,  16,144 bytes
 *   music  GET /v1/season-passes/festival-pass?lang=en 200,  18,078 bytes
 *
 * `/v1/season-passes/lego`, `.../juno` and `.../music` are not routes: they
 * answer the 805-byte documentation page, so they are never used.
 */
enum class SeasonPassKind(
    /** The words TalkBack says for this pass. */
    val spokenName: String,
    /** The `modeId` the service and the passes list use. */
    val modeId: String,
    /** The part of the catalogue route that names this pass. */
    val route: String,
    /** The part of the season item's templateId that names this pass. */
    val itemMarker: String,
    /**
     * True only when a claim for this pass is proved live. The route is proved
     * for the Battle Pass; the LEGO Pass and the Music Pass have no live claim
     * yet, so they never send one.
     */
    val canClaim: Boolean,
    /**
     * The AccountResource item that holds this pass's spendable currency. The
     * season item's `currency_season_total` is not the balance after a spend.
     */
    val resourceTemplate: String
) {
    BATTLE("Battle Pass", "br", "battle-pass", "athenaseason", true,
        "accountresource:athenabattlestar"),
    LEGO("LEGO Pass", "juno", "lego-pass", "junoseason", false,
        "accountresource:junoseasonpasscurrency"),
    MUSIC("Music Pass", "music", "festival-pass", "musicpass", false,
        "accountresource:musicpassnote");

    /**
     * True when a season item template names this pass. Only the part after
     * `AthenaSeason:` is compared, because every pass item starts with that
     * prefix: `athenaseason44`, `junoseason08pass_seasonasset`,
     * `musicpasss16_seasonasset`.
     */
    fun names(templateId: String): Boolean {
        val name = templateId.substringAfter(':', templateId).lowercase(Locale.US)
        return name.contains(itemMarker)
    }

    companion object {
        /** The pass a mode id names, or null. */
        fun ofMode(modeId: String): SeasonPassKind? =
            values().firstOrNull { it.modeId.equals(modeId, ignoreCase = true) }
    }
}
