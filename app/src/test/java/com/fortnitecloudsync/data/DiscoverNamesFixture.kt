package com.fortnitecloudsync.data

/**
 * The names the app may say are the ones Fortnite's Discover reply gave.
 *
 * The party record carries a playlist code and no name, so a test that checks the
 * party line keeps the same names the read that lists the modes keeps.
 */
internal fun rememberDiscoverNamesFixture() {
    DiscoverNames.reset()
    DiscoverNames.remember(
        listOf(
            DiscoverPanel(
                "Playlists",
                listOf(
                    DiscoverRow("playlist_nobuildbr_solo", "Zero Build", 900, teamSize = 1),
                    DiscoverRow("playlist_nobuildbr_duo", "Zero Build", 900, teamSize = 2),
                    DiscoverRow("playlist_nobuildbr_squad", "Zero Build", 900, teamSize = 4),
                    DiscoverRow(
                        "playlist_forbiddenfruitnobuildbrduo",
                        "Blitz Royale",
                        12_000,
                        teamSize = 2
                    ),
                    DiscoverRow("experience_br", "Battle Royale", 20_000)
                )
            )
        )
    )
}
