package com.fortnitecloudsync.locker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The live loadout group names every slot "CosmeticLoadoutSlotTemplate:LoadoutSlot_…"
 * while the app writes the short name. Both name one slot: a read finds the item
 * that is worn, and a write keeps the live name instead of adding a second slot.
 */
class LockerPrefixedSlotsTest {

    private val live = """
    {"loadouts":{
     "CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
      {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_lethalpoison","itemCustomizations":[]},
      {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_Backpack","equippedItemId":"AthenaBackpack:backpack_banana","itemCustomizations":[]}],
      "shuffleType":"DISABLED"}}}
    """

    @Test
    fun the_equipped_item_is_found_under_the_live_slot_name() {
        val group = LockerGroup.parse(live)
        assertEquals("AthenaCharacter:character_lethalpoison", group.equipped(LockerSlots.byKey("skin")!!, 0))
        assertEquals("AthenaBackpack:backpack_banana", group.equipped(LockerSlots.byKey("backbling")!!, 0))
    }

    @Test
    fun a_write_keeps_the_live_slot_name_and_adds_no_duplicate() {
        val group = LockerGroup.parse(live)
        val slots = group.changing(LockerSlots.byKey("skin")!!, 0, "AthenaCharacter:character_skye", emptyList())
        assertEquals(2, slots.size)
        assertEquals("CosmeticLoadoutSlotTemplate:LoadoutSlot_Character", slots[0].slotTemplate)
        assertEquals("AthenaCharacter:character_skye", slots[0].equippedItemId)
        assertEquals("CosmeticLoadoutSlotTemplate:LoadoutSlot_Backpack", slots[1].slotTemplate)
        assertTrue(slots.none { it.slotTemplate == "LoadoutSlot_Character" })
    }

    @Test
    fun a_short_name_still_matches_itself() {
        val group = LockerGroup.parse(
            """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Character":{"loadoutSlots":[
               {"slotTemplate":"LoadoutSlot_Character","equippedItemId":"AthenaCharacter:character_skye","itemCustomizations":[]}],
               "shuffleType":"DISABLED"}}}"""
        )
        assertEquals("AthenaCharacter:character_skye", group.equipped(LockerSlots.byKey("skin")!!, 0))
    }

    @Test
    fun a_blank_slot_name_matches_nothing() {
        assertFalse(LockerGroup.sameSlot("", "LoadoutSlot_Character"))
        assertFalse(LockerGroup.sameSlot("LoadoutSlot_Character", ""))
        assertTrue(LockerGroup.sameSlot("CosmeticLoadoutSlotTemplate:LoadoutSlot_Character", "LoadoutSlot_Character"))
    }
}
