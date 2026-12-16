package com.fortnitecloudsync.data

/**
 * The names the app may say are the ones the live links read gave.
 *
 * The party record carries a playlist code and no name, so a test that checks the
 * party line keeps the same names the read that lists the modes keeps.
 */
internal fun rememberModeNamesFixture() {
    ModeNames.reset()
    ModeNames.remember(
        listOf(
            BattleRoyalePair(BattleRoyaleMode.ZERO_BUILD, TeamSize.SOLO, "playlist_nobuildbr_solo", game = BattleRoyale.GAME_BR),
            BattleRoyalePair(BattleRoyaleMode.ZERO_BUILD, TeamSize.DUO, "playlist_nobuildbr_duo", game = BattleRoyale.GAME_BR),
            BattleRoyalePair(BattleRoyaleMode.ZERO_BUILD, TeamSize.TRIO, "playlist_nobuildbr_trio", game = BattleRoyale.GAME_BR),
            BattleRoyalePair(BattleRoyaleMode.ZERO_BUILD, TeamSize.SQUAD, "playlist_nobuildbr_squad", game = BattleRoyale.GAME_BR),
            BattleRoyalePair(
                BattleRoyaleMode.ZERO_BUILD,
                TeamSize.DUO,
                "playlist_forbiddenfruitnobuildbrduo",
                game = BattleRoyale.GAME_BLITZ
            )
        )
    )
}
