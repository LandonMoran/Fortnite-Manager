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
import org.junit.Assert.assertNull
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
        templateId = "AthenaCharacter:Character_LethalPoison",
        itemId = "guid-one",
        archived = false,
        variants = emptyList()
    )

    @Test
    fun anItemWithNoVariantsOrStylesIsOneRowWithItsRealName() {
        val rows = lockerItemLines(
            skin,
            listOf(item("AthenaCharacter:Character_LethalPoison")),
            mapOf(plainRecord.templateId to plainRecord),
            ""
        )

        val row = rows.single()
        assertEquals("Charlotte-Sensei", row.name)
        assertFalse("a file name was read out", row.name.contains("character"))
        assertFalse(row.hasStyles)
        assertFalse(row.archived)
        assertEquals("Equip Charlotte-Sensei now", equipSentence(row.name))
    }

    @Test
    fun theUnarchiveFindsTheItemByItsTemplateId() {
        val items = mapOf("guid-one" to plainRecord)

        // The profile is keyed by guid, so a lookup by guid alone would miss it.
        assertEquals(
            "guid-one",
            lockerProfileItem(items, "AthenaCharacter:Character_LethalPoison")?.itemId
        )
        assertNull(lockerProfileItem(items, "AthenaBackpack:backpack_one"))
        assertNull(lockerProfileItem(null, "AthenaCharacter:Character_LethalPoison"))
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
        assertEquals("Charlotte-Sensei", lockerSpokenName("AthenaCharacter:Character_LethalPoison", ""))
        assertEquals("Driver", lockerSpokenName("AthenaPickaxe:Pickaxe_ID_190_GolfClub", ""))
        assertFalse(
            "a file name was read out",
            lockerSpokenName("AthenaPickaxe:Pickaxe_ID_190_GolfClub", "").contains("190")
        )
        assertEquals("a name Epic sent", lockerSpokenName("AthenaCharacter:Character_LethalPoison", "a name Epic sent"))
        assertEquals("an unnamed item", lockerSpokenName("", ""))
        assertEquals("an unnamed item", lockerSpokenName("AthenaCharacter:", null))
    }

    @Test
    fun theSameItemTwiceIsOneRowSoNoKeyRepeats() {
        val rows = lockerItemLines(
            skin,
            listOf(
                item("AthenaCharacter:Character_LethalPoison"),
                item("AthenaCharacter:Character_LethalPoison")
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
    fun anUnnamedPresetSaysTheNumberTheGameGaveIt() {
        val lines = lockerPresetLines(
            listOf(
                LockerPreset("CosmeticLoadout:LoadoutSchema_Character", 2, "", emptyList()),
                LockerPreset("CosmeticLoadout:LoadoutSchema_Character", 3, "", emptyList()),
                LockerPreset("CosmeticLoadout:LoadoutSchema_Character", 4, "My Kit", emptyList())
            )
        )

        // The game counts presets from zero, so its number two is `Preset 3`.
        assertEquals(listOf("Preset 3", "Preset 4", "My Kit"), lines.map { it.name })
        assertEquals(3, lines.map { it.name }.distinct().size)
        assertTrue(lines.all { it.key.isNotBlank() })
    }

    @Test
    fun anUnnamedPresetWithNoNumberFromTheGameSaysItsPlaceInTheList() {
        val lines = lockerPresetLines(
            listOf(
                LockerPreset("CosmeticLoadout:LoadoutSchema_Character", null, "", emptyList()),
                LockerPreset("CosmeticLoadout:LoadoutSchema_Emotes", null, "", emptyList())
            )
        )

        // No number from Epic: the place he hears is the honest name, not preset one.
        assertEquals(listOf("Preset 1", "Preset 2"), lines.map { it.name })
    }

    @Test
    fun aStyleListWithARepeatedTagStillReads() {
        val record = ProfileItem(
            templateId = "AthenaCharacter:Character_LethalPoison",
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
