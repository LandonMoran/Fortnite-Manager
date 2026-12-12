package com.fortnitecloudsync.sprites

/**
 * The Sprite XP curve of Chapter 7, and the level a Sprite has at some XP.
 *
 * Where it comes from: the free catalogue `GET https://prod.fn-api.cc/v1/sprites`
 * carries no XP at all. Every one of its 79 entries has `infiniteLevels` null and
 * no `xp` field, and `perks[].scaling` holds the ability value at each level, not
 * the XP to reach it. So the curve comes from the Fortnite Wiki's Chapter 7
 * table "List of Points required to mastered" (mirrored at
 * https://fortnite.weirdgloop.org/w/Sprite):
 *
 *   Lvl 1  Default start at 0 Sprite XP
 *   Lvl 2  450 Sprite XP
 *   Lvl 3  600 Sprite XP
 *   Lvl 4  1,100 Sprite XP
 *   Lvl 5  2,100 Sprite XP
 *   Lvl 1-5  4,250 Sprite XP in total
 *
 * The four numbers are the XP for each step up, because they add up to the total
 * the same table gives: 450 + 600 + 1,100 + 2,100 = 4,250. So the XP to reach a
 * level is the running sum. A Sprite at 0 XP is at level 1, which the table says
 * in words, so his two Sprites are read as `level 1 of 5` and not guessed.
 */
object SpriteLevels {

    /** The XP one level costs, from level 1 up to level 5. */
    val XP_PER_LEVEL: List<Int> = listOf(450, 600, 1_100, 2_100)

    /** The XP a Sprite holds at the start of each level, index 0 being level 1. */
    val XP_TO_REACH: List<Int> = runningTotal(XP_PER_LEVEL)

    /** The total the wiki gives for levels 1 to 5. */
    const val TOTAL_XP = 4_250

    const val MAX_LEVEL = 5

    fun level(xp: Int): Int {
        val safe = if (xp < 0) 0 else xp
        var level = 1
        for (threshold in XP_TO_REACH.drop(1)) {
            if (safe >= threshold) level++ else break
        }
        return level
    }

    /** The next threshold, or null at the top level. */
    fun nextThreshold(level: Int): Int? = XP_TO_REACH.getOrNull(level)

    private fun runningTotal(steps: List<Int>): List<Int> {
        val out = ArrayList<Int>(steps.size + 1)
        var total = 0
        out.add(total)
        for (step in steps) {
            total += step
            out.add(total)
        }
        return out
    }
}
