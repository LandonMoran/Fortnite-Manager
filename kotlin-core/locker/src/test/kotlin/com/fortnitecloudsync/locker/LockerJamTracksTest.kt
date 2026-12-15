package com.fortnitecloudsync.locker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A jam track is lobby music. His own loadout group holds it in the Platform
 * schema, slot `LoadoutSlot_LobbyMusic`, as an `AthenaMusicPack`. These tests hold
 * the jam slot to that shape and to the owned list.
 */
class LockerJamTracksTest {

    @Test
    fun the_jam_slot_is_the_lobby_music_slot_of_the_platform_schema() {
        val jam = LockerSlots.jamTracks
        assertFalse(jam.readOnly)
        assertTrue(jam.canEquip)
        assertEquals("CosmeticLoadout:LoadoutSchema_Platform", jam.schema)
        assertEquals(listOf("LoadoutSlot_LobbyMusic"), jam.slots)
        assertEquals(LockerSlots.JAM_TRACK_ITEM, jam.itemType)
        assertEquals(10, LockerSlots.all.size)
        assertEquals(LockerSlots.jamTracks, LockerSlots.byKey("jam"))
    }

    @Test
    fun every_slot_group_can_equip() {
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

    @Test
    fun the_jam_slot_reads_his_own_live_group() {
        val group = LockerGroup.parse(
            """{"loadouts":{"CosmeticLoadout:LoadoutSchema_Platform":{"loadoutSlots":[
               {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_Banner_Icon","equippedItemId":"HomebaseBannerIcon:brs15_futuresamurai","itemCustomizations":[]},
               {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_Banner_Color","equippedItemId":"HomebaseBannerColor:defaultcolor14","itemCustomizations":[]},
               {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_LobbyMusic","equippedItemId":"AthenaMusicPack:musicpack_random","itemCustomizations":[]},
               {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_LoadingScreen","equippedItemId":"AthenaLoadingScreen:loadingscreen_quarterclasp","itemCustomizations":[]}],
               "shuffleType":"DISABLED"}}}"""
        )
        assertEquals("AthenaMusicPack:musicpack_random", group.equipped(LockerSlots.jamTracks, 0))
    }
}
