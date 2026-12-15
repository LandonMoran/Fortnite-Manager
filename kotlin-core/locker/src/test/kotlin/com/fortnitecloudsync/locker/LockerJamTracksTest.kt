package com.fortnitecloudsync.locker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Jam tracks are a list he owns and cannot come from the loadout group, because the
 * group has no jam track slot. These tests hold the list to read-only: it names the
 * tracks he owns, and it never sends a write.
 */
class LockerJamTracksTest {

    @Test
    fun the_jam_track_group_is_read_only_and_holds_no_schema() {
        val jam = LockerSlots.jamTracks
        assertTrue(jam.readOnly)
        assertFalse(jam.canEquip)
        assertEquals("", jam.schema)
        assertTrue(jam.slots.isEmpty())
        assertEquals(LockerSlots.JAM_TRACK_ITEM, jam.itemType)
        // The nine writable groups are untouched, so no slot row, write or test moved.
        assertEquals(9, LockerSlots.all.size)
        assertFalse(LockerSlots.all.any { it.key == "jam" })
        assertEquals(LockerSlots.jamTracks, LockerSlots.byKey("jam"))
    }

    @Test
    fun every_writable_group_can_still_equip() {
        LockerSlots.all.forEach { kind ->
            assertTrue(kind.key, kind.canEquip)
        }
    }

    @Test
    fun the_list_holds_his_jam_tracks_once_each_in_name_order() {
        val owned = listOf(
            CosmeticItem("AthenaMusicPack:MusicPack_Future", emptyList()),
            CosmeticItem("AthenaCharacter:character_skye", emptyList()),
            CosmeticItem("athenamusicpack:MusicPack_Aria", emptyList()),
            CosmeticItem("AthenaMusicPack:MusicPack_Future", emptyList())
        )
        val tracks = LockerSlots.jamTracksIn(owned)
        assertEquals(2, tracks.size)
        val names = tracks.map { it.name.lowercase() }
        assertEquals(names.sorted(), names)
        assertTrue(tracks.none { it.templateId.startsWith("AthenaCharacter") })
    }
}
