package com.fortnitecloudsync.data

import com.fortnitecloud.discovery.ModeResult

/** The name a search row falls back to when the links record has no title. */
const val UNNAMED_ROW = "A mode with no name"

/**
 * One row from the name search: the mode's code, title and the team size its
 * own record names.
 */
data class SearchRow(
    val code: String,
    val title: String,
    val teamSize: Int = 0
) {

    /** The Battle Royale pair whose code this row is, when the live links name it. */
    private val pair: BattleRoyalePair?
        get() = BattleRoyale.pairOf(code)

    /** The team size this row can be launched with, when the record says one. */
    val teamKey: String?
        get() = pair?.team?.key ?: when (teamSize) {
            1 -> "solo"
            2 -> "duo"
            3 -> "trio"
            4 -> "squad"
            6 -> "stack"
            else -> null
        }

    /**
     * The team sizes this row offers. A fixed pair code starts only its own team
     * size; another row offers its maximum and nothing above it. A row with no
     * team size offers none, and the app does not guess one.
     */
    val teams: List<TeamSize>
        get() = pair?.let { listOf(it.team) } ?: when {
            teamSize <= 0 -> emptyList()
            teamSize == 1 -> listOf(TeamSize.SOLO)
            teamSize == 2 -> listOf(TeamSize.SOLO, TeamSize.DUO)
            teamSize == 3 -> listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO)
            teamSize in 4..5 -> listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO, TeamSize.SQUAD)
            else -> listOf(TeamSize.SOLO, TeamSize.DUO, TeamSize.TRIO, TeamSize.SQUAD, TeamSize.SIX_STACK)
        }
}

/** One search result, as the row a tap starts. A blank title is never filled from its code. */
fun searchRow(result: ModeResult): SearchRow = SearchRow(
    code = result.code,
    title = result.title.trim().ifBlank { UNNAMED_ROW },
    teamSize = result.teamSize
)

/**
 * The team size a search row is started with when its record carries none.
 *
 * One playlist code serves every team size, so the size he already plays is used.
 */
fun startTeam(row: SearchRow, usualTeamKey: String): String =
    row.teamKey ?: usualTeamKey
