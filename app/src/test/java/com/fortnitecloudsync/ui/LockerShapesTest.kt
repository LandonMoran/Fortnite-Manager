package com.fortnitecloudsync.ui

import com.fortnitecloudsync.data.LockerPresetLine
import com.fortnitecloudsync.locker.CosmeticItem
import com.fortnitecloudsync.locker.LockerPreset
import com.fortnitecloudsync.locker.LockerSlotKind
import com.fortnitecloudsync.locker.LockerSlots
import com.fortnitecloudsync.locker.ProfileItem
import com.fortnitecloudsync.locker.ProfileVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The item shapes the Locker tab draws, through the code that crashed.
 *
 * Every test here is one shape Epic sends that used to close the app or empty a
 * row: an item with no variants, no series, no styles and no added date, an item
 * that is only a template id, and an item with an empty display name.
 */
class LockerShapesTest {

    private val skin = LockerSlots.byKey("skin")!!

    private fun item(templateId: String) = CosmeticItem(templateId, emptyList())

    // An item with no variants, no series, no styles and no added date.
    private val plainRecord = ProfileItem(
        templateId = "AthenaCharacter:character_lethalpoison",
        itemId = "guid-one",
        archived = false,
        variants = emptyList()
    )

    @Test
    fun anItemWithNoVariantsOrStylesIsOneRowWithItsRealName() {
        val rows = lockerItemLines(
            skin,
            listOf(item("AthenaCharacter:character_lethalpoison")),
            mapOf(plainRecord.templateId to plainRecord),
            ""
        )

        val row = rows.single()
        assertEquals("Lethal Poison", row.name)
        assertFalse("a file name was read out", row.name.contains("character"))
        assertFalse(row.hasStyles)
        assertFalse(row.archived)
        assertEquals("Equip Lethal Poison now", equipSentence(row.name))
    }

    @Test
    fun anItemThatIsOnlyATemplateIdIsStillSaid() {
        val rows = lockerItemLines(skin, listOf(item("AthenaCharacter:")), null, "")

        val row = rows.single()
        assertEquals("an unnamed item", row.name)
        assertTrue("a row always has words", row.name.isNotBlank())
        assertFalse("no double space", equipSentence(row.name).contains("  "))
    }

    @Test
    fun anEmptyDisplayNameUsesTheCosmeticsRealNameNotItsFileName() {
        assertEquals("Lethal Poison", lockerSpokenName("AthenaCharacter:character_lethalpoison", ""))
        assertEquals("Golf Club", lockerSpokenName("AthenaPickaxe:pickaxe_id_190_golfclub", ""))
        assertFalse(
            "a file name was read out",
            lockerSpokenName("AthenaPickaxe:pickaxe_id_190_golfclub", "").contains("190")
        )
        assertEquals("a name Epic sent", lockerSpokenName("AthenaCharacter:character_lethalpoison", "a name Epic sent"))
        assertEquals("an unnamed item", lockerSpokenName("", ""))
        assertEquals("an unnamed item", lockerSpokenName("AthenaCharacter:", null))
    }

    @Test
    fun theSameItemTwiceIsOneRowSoNoKeyRepeats() {
        val rows = lockerItemLines(
            skin,
            listOf(
                item("AthenaCharacter:character_lethalpoison"),
                item("AthenaCharacter:character_lethalpoison")
            ),
            null,
            ""
        )

        assertEquals("one row, one key", 1, rows.size)
        assertEquals(1, rows.map { it.templateId }.distinct().size)
    }

    @Test
    fun twoPresetsWithTheSameNumberHaveDifferentKeys() {
        val presets = listOf(
            LockerPreset("CosmeticLoadout:LoadoutSchema_Character", 0, "Main", emptyList()),
            LockerPreset("CosmeticLoadout:LoadoutSchema_Emotes", 0, "Main", emptyList())
        )

        val lines = lockerPresetLines(presets)

        assertEquals(2, lines.size)
        assertEquals("the Equip button uses the list place", listOf(0, 1), lines.map { it.index })
        assertEquals(2, lines.map { it.key }.distinct().size)
        assertTrue(lines.all { it.name == "Main" })
    }

    @Test
    fun anUnnamedPresetSaysItsPlaceInTheListAndNotAlwaysPresetOne() {
        val lines = lockerPresetLines(
            listOf(
                LockerPreset("CosmeticLoadout:LoadoutSchema_Character", 2, "", emptyList()),
                LockerPreset("CosmeticLoadout:LoadoutSchema_Character", 3, "", emptyList()),
                LockerPreset("CosmeticLoadout:LoadoutSchema_Character", 4, "My Kit", emptyList())
            )
        )

        assertEquals(listOf("Preset 1", "Preset 2", "My Kit"), lines.map { it.name })
        // Two unnamed presets must never share one name.
        assertEquals(3, lines.map { it.name }.distinct().size)
        assertTrue(lines.all { it.key.isNotBlank() })
    }

    @Test
    fun aStyleListWithARepeatedTagStillReads() {
        val record = ProfileItem(
            templateId = "AthenaCharacter:character_lethalpoison",
            itemId = "guid-one",
            archived = false,
            variants = listOf(
                ProfileVariant("Material", "A", listOf("A", "A")),
                ProfileVariant("Clothing", "B", listOf("B"))
            )
        )

        val choices = lockerStyleChoices(record) { channel -> if (channel == "Material") "A" else null }

        assertEquals(3, choices.size)
        assertTrue(choices.first().selected)
        assertFalse(choices.last().selected)
        assertTrue(choices.all { styleSentence(it.channel, it.tag, it.selected).isNotBlank() })
    }

    @Test
    fun aSlotGroupWithNoRowsIsNotAChoice() {
        val ghost = LockerSlotKind("ghost", "Ghost", "CosmeticLoadout:LoadoutSchema_Ghost", emptyList(), "AthenaCharacter:")

        assertEquals(0, ghost.rows)
        assertTrue(lockerRowLabels(ghost).isEmpty())
        assertEquals("nothing equipped", lockerEquippedName(com.fortnitecloudsync.locker.LockerGroup.EMPTY, ghost, 0))
    }

    @Test
    fun aPresetLineFromTheOldShapeStillHasAKey() {
        val old = LockerPresetLine(0, "Main")

        assertTrue(old.key.isNotBlank())
        assertTrue(old.key.contains("0"))
    }
}
