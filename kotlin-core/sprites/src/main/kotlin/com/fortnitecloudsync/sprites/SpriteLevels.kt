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
 * level is the running sum.
 *
 * This curve is the app's own arithmetic on the XP the inventory sends. It is not
 * a ceiling and not a spoken number: no reply carries the top level or the XP a
 * level costs, so the screen says the ceiling is not known and says no XP number.
 * The level it names is the level of the XP he has, and that is all.
 */
object SpriteLevels {

    /** The XP one level costs, from level 1 up to level 5. */
    val XP_PER_LEVEL: List<Int> = listOf(450, 600, 1_100, 2_100)

    /** The XP a Sprite holds at the start of each level, index 0 being level 1. */
    val XP_TO_REACH: List<Int> = runningTotal(XP_PER_LEVEL)

    /**
     * The level of a Sprite at some XP.
     *
     * This is the app's own arithmetic on the typed table above, never a level
     * the reply named: the reply carries XP and no steps. The sprite line says so
     * in its own words, so the level is never heard as Epic's number.
     */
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
