package com.fortnitecloudsync.progress

import java.util.Locale

// One Sprite of Infinite: Season 1, as the Fortnite Wiki lists it.
//
// Source: the "List of Sprites", "Infinite" tab, of
// https://fortnite.fandom.com/wiki/Sprites (mirrored at
// https://fortnite.weirdgloop.org/w/Sprites). The wiki gives the name, the
// rarity, the ability text and the summon cost for this season. It gives no
// number for an ability at each level, so none is said.
data class SpriteRef(
    val name: String,
    val rarity: String,
    /** The ability, in the wiki's own words. */
    val ability: String,
    /** The Sprite Dust cost to summon it, in this season's chapter. */
    val summonCost: Int,
    /** Said after the ability, when the wiki adds a fact about this Sprite. */
    val note: String = ""
)

/**
 * The season's Sprites, and the words the Sprites screen says.
 *
 * This is a reference list, not his collection: Epic keeps Sprite ownership,
 * Sprite Dust and Gizmos in the Magpie inventory, which the profiles this app
 * reads (athena, common_core, collections) do not carry. So the screen says
 * what it cannot read, and shows only the season's facts.
 */
object SpriteReference {

    /** The ten Sprites of Infinite: Season 1, in the wiki's order. */
    fun seasonOne(): List<SpriteRef> = listOf(
        SpriteRef(
            name = "Nox",
            rarity = "Legendary",
            ability = "All cooldown and recharge times are reduced.",
            summonCost = 100,
            note = "You get Nox when you first log in."
        ),
        SpriteRef(
            name = "Specks",
            rarity = "Rare",
            ability = "Sprites in your inventory gain a percentage of the Sprite XP you gain.",
            summonCost = 1250
        ),
        SpriteRef(
            name = "Stitchup",
            rarity = "Rare",
            ability = "All healing effects heal for more.",
            summonCost = 1250
        ),
        SpriteRef(
            name = "Fixem",
            rarity = "Rare",
            ability = "Vehicles you ride have extra health and use fuel more slowly.",
            summonCost = 1250
        ),
        SpriteRef(
            name = "Burdie",
            rarity = "Epic",
            ability = "Allies near you get a portion of any healing item you use.",
            summonCost = 1500
        ),
        SpriteRef(
            name = "Maddival",
            rarity = "Epic",
            ability = "When your shield breaks, a Shield Bubble Jr. spawns on you.",
            summonCost = 1500
        ),
        SpriteRef(
            name = "Durrry",
            rarity = "Epic",
            ability = "You can find food in containers, and food heals you for more.",
            summonCost = 1500
        ),
        SpriteRef(
            name = "Cammo",
            rarity = "Legendary",
            ability = "You gain ammo at each level. At level 5, each elimination also grants ammo.",
            summonCost = 1750
        ),
        SpriteRef(
            name = "Dirk",
            rarity = "Legendary",
            ability = "Stay crouched for a few seconds and you get cloak for a while.",
            summonCost = 1750
        ),
        SpriteRef(
            name = "Fin",
            rarity = "Mythic",
            ability = "At level 5, you can equip 2 Infinite rarity items.",
            summonCost = 2000
        )
    )

    /** The extra Dust a Special variant costs, by rarity. The wiki gives no other value. */
    fun specialCost(rarity: String): Int? = when (rarity) {
        "Rare" -> 1500
        "Epic" -> 1800
        "Legendary" -> 2100
        "Mythic" -> 2400
        else -> null
    }
}

/** Every line the Sprites screen says. One place, so the tests can read them. */
object SpritesText {

    /** Said at the top. It names what the app cannot read, and why. */
    const val UNREADABLE =
        "Epic does not publish your Sprite collection, your Sprite Dust or your Gizmos " +
            "in the account profile this app reads, so this list is the season's Sprites, " +
            "not yours."

    /** The count of the season's Sprites, from the wiki. */
    fun countLine(count: Int): String =
        if (count == 1) "1 Sprite in Infinite Season 1." else "$count Sprites in Infinite Season 1."

    /** `Nox, Legendary. All cooldown and recharge times are reduced. Summon cost 100 Sprite Dust.` */
    fun row(sprite: SpriteRef): String {
        val parts = ArrayList<String>()
        parts.add("${sprite.name}, ${sprite.rarity}.")
        parts.add(sprite.ability)
        if (sprite.note.isNotBlank()) parts.add(sprite.note)
        parts.add("Summon cost ${cost(sprite.summonCost)}.")
        return parts.joinToString(" ")
    }

    /** `100 Sprite Dust`, or `1,250 Sprite Dust`. */
    fun cost(value: Int): String = "${grouped(value)} Sprite Dust"

    /** The levels, from the wiki's Chapter 7 table. Season 44 uses the same numbers. */
    const val LEVELS = "Every Sprite has 5 levels. Level 5 needs 2,100 Sprite XP, " +
        "and levels 1 to 5 need 4,250 Sprite XP in total. The wiki gives no number " +
        "for an ability at each level, so none is said."

    /** What Sprite Dust is, and how a mastery changes it. */
    const val DUST = "Sprite Dust is what you spend to summon a Sprite. " +
        "A mastered Sprite costs half as much to summon."

    /** What a Gizmo is, and when it ends. */
    const val GIZMOS = "A Gizmo is a one-use item. Hold the pickaxe button to open the " +
        "Gizmo wheel. A Gizmo expires at the end of the season."

    fun grouped(value: Int): String = String.format(Locale.US, "%,d", value)
}
