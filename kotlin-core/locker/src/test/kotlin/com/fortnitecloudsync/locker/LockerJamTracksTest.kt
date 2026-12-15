package com.fortnitecloudsync.locker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Jam tracks and lobby music are two different lists, and both are worn.
 *
 * His own account (2026-12-15) holds 91 `SparksSong:` jam tracks in the Jam
 * schema's eight `LoadoutSlot_JamSong0..7` slots, and 50 `AthenaMusicPack:`
 * lobby music packs in `LoadoutSlot_LobbyMusic` of the Platform schema.
 */
class LockerJamTracksTest {

    @Test
    fun the_jam_track_slot_is_the_eight_jam_song_slots() {
        val jam = LockerSlots.jamTracks
        assertFalse(jam.readOnly)
        assertTrue(jam.canEquip)
        assertEquals("CosmeticLoadout:LoadoutSchema_Jam", jam.schema)
        assertEquals((0..7).map { "LoadoutSlot_JamSong$it" }, jam.slots)
        assertEquals("SparksSong:", jam.itemType)
        assertTrue(jam.fits("SparksSong:sid_placeholder_795"))
        assertFalse(jam.fits("AthenaMusicPack:musicpack_random"))
        assertEquals(LockerSlots.jamTracks, LockerSlots.byKey("jam"))
    }

    @Test
    fun the_lobby_music_slot_is_the_music_pack_slot_of_the_platform_schema() {
        val music = LockerSlots.lobbyMusic
        assertFalse(music.readOnly)
        assertTrue(music.canEquip)
        assertEquals("CosmeticLoadout:LoadoutSchema_Platform", music.schema)
        assertEquals(listOf("LoadoutSlot_LobbyMusic"), music.slots)
        assertEquals("AthenaMusicPack:", music.itemType)
        assertTrue(music.fits("AthenaMusicPack:musicpack_random"))
        // A jam track can also play as lobby music.
        assertTrue(music.fits("SparksSong:sid_placeholder_795"))
        assertFalse(music.fits("AthenaCharacter:character_skye"))
        assertEquals(LockerSlots.lobbyMusic, LockerSlots.byKey("music"))
    }

    @Test
    fun every_slot_group_can_equip_and_both_lists_are_there() {
        assertEquals(11, LockerSlots.all.size)
        LockerSlots.all.forEach { kind -> assertTrue(kind.key, kind.canEquip) }
        assertEquals(listOf("jam", "music"), LockerSlots.all.takeLast(2).map { it.key })
    }

    @Test
    fun the_list_holds_his_jam_tracks_once_each_in_name_order() {
        val owned = listOf(
            CosmeticItem("SparksSong:sid_placeholder_342", emptyList()),
            CosmeticItem("AthenaCharacter:character_skye", emptyList()),
            CosmeticItem("SparksSong:sid_placeholder_795", emptyList()),
            CosmeticItem("SparksSong:sid_placeholder_342", emptyList()),
            CosmeticItem("AthenaMusicPack:musicpack_random", emptyList())
        )
        val tracks = LockerSlots.jamTracksIn(owned)
        assertEquals(2, tracks.size)
        val names = tracks.map { it.name.lowercase() }
        assertEquals(names.sorted(), names)
        assertTrue(tracks.all { it.templateId.startsWith("SparksSong:") })
    }

    @Test
    fun both_slots_read_his_own_live_group() {
        val group = LockerGroup.parse(
            """{"loadouts":{
              "CosmeticLoadout:LoadoutSchema_Jam":{"loadoutSlots":[
               {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong0","equippedItemId":"SparksSong:sid_placeholder_35","itemCustomizations":[]},
               {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_JamSong1","equippedItemId":"SparksSong:sid_placeholder_152","itemCustomizations":[]}],
               "shuffleType":"DISABLED"},
              "CosmeticLoadout:LoadoutSchema_Platform":{"loadoutSlots":[
               {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_Banner_Icon","equippedItemId":"HomebaseBannerIcon:brs15_futuresamurai","itemCustomizations":[]},
               {"slotTemplate":"CosmeticLoadoutSlotTemplate:LoadoutSlot_LobbyMusic","equippedItemId":"AthenaMusicPack:musicpack_random","itemCustomizations":[]}],
               "shuffleType":"DISABLED"}}}"""
        )
        assertEquals("SparksSong:sid_placeholder_35", group.equipped(LockerSlots.jamTracks, 0))
        assertEquals("SparksSong:sid_placeholder_152", group.equipped(LockerSlots.jamTracks, 1))
        assertEquals("AthenaMusicPack:musicpack_random", group.equipped(LockerSlots.lobbyMusic, 0))
    }
}
