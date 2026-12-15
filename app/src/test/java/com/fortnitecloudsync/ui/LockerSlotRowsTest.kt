package com.fortnitecloudsync.ui

import com.fortnitecloudsync.locker.LockerGroup
import com.fortnitecloudsync.locker.LockerSlot
import com.fortnitecloudsync.locker.LockerSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every emote and jam row is read with its own item, and the emote group has
 * all eight rows the live account holds.
 */
class LockerSlotRowsTest {

    private fun group(vararg pairs: Pair<String, String>): LockerGroup {
        val schemas = mutableMapOf<String, List<LockerSlot>>()
        for ((schema, slot) in pairs) {
            val at = slot.substringAfterLast("_").toIntOrNull() ?: slot.substringAfterLast("JamSong").toIntOrNull() ?: 0
            val template = "CosmeticLoadoutSlotTemplate:$slot"
            val old = schemas[schema].orEmpty()
            val slotName = if (slot.contains("JamSong")) slot else "LoadoutSlot_Emote_$at"
            val next = LockerSlot(template, "AthenaDance:item$at", emptyList())
            schemas[schema] = old + next
            if (slotName.isEmpty()) Unit
        }
        return LockerGroup(schemas)
    }

    @Test
    fun emotes_have_eight_rows_like_the_account() {
        val emotes = LockerSlots.byKey("emotes")!!
        assertEquals(8, emotes.rows)
        assertEquals("LoadoutSlot_Emote_7", emotes.slotTemplate(7))
    }

    @Test
    fun jam_tracks_have_eight_rows() {
        val jam = LockerSlots.byKey("jam")!!
        assertEquals(8, jam.rows)
        assertEquals("Jam track one, nothing equipped", lockerRowLabels(jam, LockerGroup.EMPTY).first())
    }

    @Test
    fun an_emote_row_says_which_item_it_holds() {
        val emotes = LockerSlots.byKey("emotes")!!
        val slots = (0..7).map { i ->
            LockerSlot("CosmeticLoadoutSlotTemplate:LoadoutSlot_Emote_$i", if (i < 2) "AthenaDance:eid_x$i" else "", emptyList())
        }
        val rows = lockerRowLabels(emotes, LockerGroup(mapOf(LockerSlots.EMOTES_SCHEMA to slots)))
        assertEquals(8, rows.size)
        assertTrue(rows[0].startsWith("Emote one, "))
        assertFalse(rows[0].endsWith("nothing equipped"))
        assertTrue(rows[2].startsWith("Emote three, nothing equipped"))
    }

    @Test
    fun the_emotes_summary_says_how_many_rows_are_set() {
        val slots = (0..7).map { i ->
            LockerSlot("CosmeticLoadoutSlotTemplate:LoadoutSlot_Emote_$i", if (i < 7) "AthenaDance:eid_x$i" else "", emptyList())
        }
        val lines = lockerSlotLines(LockerGroup(mapOf(LockerSlots.EMOTES_SCHEMA to slots)))
        assertEquals("7 of 8 slots set", lines.first { it.key == "emotes" }.equipped)
    }
}
